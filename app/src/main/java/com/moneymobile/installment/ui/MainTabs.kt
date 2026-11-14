package com.moneymobile.installment.ui

import android.accounts.AccountManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.google.gson.Gson
import com.moneymobile.installment.BuildConfig
import com.moneymobile.installment.admin.DevicePolicyController
import com.moneymobile.installment.databinding.ActivityMainBinding
import com.moneymobile.installment.model.AgreementStatus
import com.moneymobile.installment.util.AppPreferences

/**
 * Bottom tab bar for the customer screen: Home (the dashboard), Google (add a Google account) and Help.
 *
 * Self-contained on purpose: MainActivity only creates this class, calls [install] once and [refresh]
 * from onResume. New tabs or features go here, so the dashboard code and the lock logic stay untouched.
 *
 * Google tab: opens Android's own "Add account" screen for Google. That screen lets the customer sign in
 * or tap "Create account". Once the account is on the phone, Play Store, Gmail, YouTube and the other
 * Google apps pick it up by themselves, because Android keeps ONE account list for all of them. This app
 * never sees the password, and it cannot create an account silently (Google does not allow that).
 */
class MainTabs(
    private val activity: AppCompatActivity,
    private val b: ActivityMainBinding
) {

    private enum class Tab { HOME, GOOGLE, HELP }

    private val backToHome = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = select(Tab.HOME)
    }

    fun install() {
        b.tabHome.setOnClickListener { select(Tab.HOME) }
        b.tabGoogle.setOnClickListener { select(Tab.GOOGLE) }
        b.tabHelp.setOnClickListener { select(Tab.HELP) }
        // Back from Google/Help returns to Home first, like a tab bar on iOS; Back on Home leaves as before.
        activity.onBackPressedDispatcher.addCallback(activity, backToHome)

        b.btnCreateGmail.setOnClickListener { openCreateAccount() }
        b.rowHelpCall.setOnClickListener { shopPhone()?.let { launch(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$it"))) } }
        b.rowHelpMessage.setOnClickListener { shopPhone()?.let { launch(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$it"))) } }
        b.tvHelpRelease.setOnClickListener { ReleaseCodeDialog.show(activity) { bindHelp(); activity.recreate() } }

        select(current)
    }

    /** Called from MainActivity.onResume: also runs when the customer comes back from Google's screen. */
    fun refresh() {
        bindHelp()
        bindGoogleStatus()
        bindGoogleLock()
    }

    /** While the phone is locked for payment, adding or creating a Google account is switched off. */
    private fun bindGoogleLock() {
        val locked = lockedNow()
        b.btnCreateGmail.isEnabled = !locked
        b.btnCreateGmail.alpha = if (locked) 0.4f else 1f
        b.tvGoogleLocked.visibility = if (locked) View.VISIBLE else View.GONE
    }

    private fun lockedNow(): Boolean = try {
        AppPreferences.isDeviceLocked(activity) && !AppPreferences.isReleased(activity)
    } catch (e: Exception) { false }

    // ───────────────────────── tabs ─────────────────────────

    private fun select(tab: Tab) {
        current = tab
        b.pageHome.visibility = if (tab == Tab.HOME) View.VISIBLE else View.GONE
        b.pageGoogle.visibility = if (tab == Tab.GOOGLE) View.VISIBLE else View.GONE
        b.pageHelp.visibility = if (tab == Tab.HELP) View.VISIBLE else View.GONE
        b.tabHome.isSelected = tab == Tab.HOME
        b.tabGoogle.isSelected = tab == Tab.GOOGLE
        b.tabHelp.isSelected = tab == Tab.HELP
        backToHome.isEnabled = tab != Tab.HOME
        refresh()
    }

    // ───────────────────────── Google account ─────────────────────────

    private fun openGoogleAccountScreen() {
        if (lockedNow()) { toast(LOCKED_MSG); return }
        if (accountChangesBlocked()) {
            toast("Adding accounts is turned off on this phone. Please ask the shop.")
            return
        }
        // 1) straight to Google's sign-in / Create account screen, 2) the general Add account list.
        val google = Intent(Settings.ACTION_ADD_ACCOUNT).putExtra(Settings.EXTRA_ACCOUNT_TYPES, arrayOf(GOOGLE_ACCOUNT_TYPE))
        val any = Intent(Settings.ACTION_ADD_ACCOUNT)
        for (intent in listOf(google, any)) {
            if (launch(intent)) return
        }
        toast("Couldn't open Google sign-in on this phone.")
    }

    /**
     * True when Android refuses account changes. If the restriction is ours (Device Owner), lift it first:
     * the customer is meant to be able to add a Google account (see DevicePolicyController.allowAccountModification).
     */
    private fun accountChangesBlocked(): Boolean {
        val um = activity.getSystemService(Context.USER_SERVICE) as UserManager
        if (!um.hasUserRestriction(UserManager.DISALLOW_MODIFY_ACCOUNTS)) return false
        try { DevicePolicyController(activity).allowAccountModification() } catch (e: Exception) { /* not ours to lift */ }
        return um.hasUserRestriction(UserManager.DISALLOW_MODIFY_ACCOUNTS)
    }

    /** Best effort: show the signed-in Google account when Android lets this app see it. Hidden otherwise. */
    private fun bindGoogleStatus() {
        val name = try {
            AccountManager.get(activity).getAccountsByType(GOOGLE_ACCOUNT_TYPE).firstOrNull()?.name
        } catch (e: Exception) { null }
        if (name.isNullOrBlank()) {
            b.tvGoogleStatus.visibility = View.GONE
        } else {
            b.tvGoogleStatus.text = "Google account added: $name"
            b.tvGoogleStatus.visibility = View.VISIBLE
        }
    }

    // ───────────────────────── Help ─────────────────────────

    private fun bindHelp() {
        val hasPhone = shopPhone() != null
        b.groupHelpContact.visibility = if (hasPhone) View.VISIBLE else View.GONE
        b.tvHelpNoPhone.visibility = if (hasPhone) View.GONE else View.VISIBLE
        b.tvHelpModel.text = "${Build.MANUFACTURER} ${Build.MODEL}"
        b.tvHelpVersion.text = BuildConfig.VERSION_NAME
        val managed = try { DevicePolicyController(activity).isDeviceOwner } catch (e: Exception) { false }
        b.tvHelpManaged.text = when {
            AppPreferences.isReleased(activity) -> "Released to you"
            managed -> "Active"
            else -> "Not active"
        }
        // Shop-only "Release with shop code" link: only while MoneyMobile still manages the phone.
        b.tvHelpRelease.visibility = if (managed && AppPreferences.isEnrolled(activity) && !AppPreferences.isReleased(activity)) View.VISIBLE else View.GONE
    }

    /** The shop's phone number from the saved agreement (works offline); null until the phone has synced once. */
    private fun shopPhone(): String? {
        val json = AppPreferences.getAgreementStatusJson(activity)
        if (json.isNullOrBlank()) return null
        return try {
            Gson().fromJson(json, AgreementStatus::class.java)?.shopPhone?.takeIf { it.isNotBlank() }
        } catch (e: Exception) { null }
    }

    // ───────────────────────── helpers ─────────────────────────

    /**
     * New Gmail — the way that works on a phone managed by MoneyMobile (Device Owner):
     *  - Android's "Add account" screen shows Google's business sign-in (no "Create account");
     *  - Play Store's sign-in only takes an existing account;
     *  - opening Google's sign-up page directly stops half-way and hands over to Play Store.
     * A normal Google search for "create new Gmail account" in Chrome, then Google's own "Create a Google Account"
     * result, completes the whole account in Chrome. So the button opens exactly that search.
     */
    private fun openCreateAccount() {
        if (lockedNow()) { toast(LOCKED_MSG); return }
        val uri = Uri.parse(GOOGLE_SEARCH_URL)
        val chrome = Intent(Intent.ACTION_VIEW, uri).setPackage("com.android.chrome").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val anyBrowser = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        for (intent in listOf(chrome, anyBrowser)) {
            if (launch(intent)) {
                toast("Tap Google's \"Create a Google Account\" result and finish every step in Chrome.")
                return
            }
        }
        toast("No web browser on this phone. Open Chrome and search: create new Gmail account")
    }

    private fun launch(intent: Intent): Boolean = try {
        activity.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }

    private fun toast(message: String) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()

    private companion object {
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
        const val GOOGLE_SEARCH_URL = "https://www.google.com/search?q=create+new+gmail+account"
        const val LOCKED_MSG = "Gmail creation is turned off while this phone is locked. Please make your payment to unlock it."
        // Survives the activity being recreated (e.g. rotation), so the customer stays on the same tab.
        private var current = Tab.HOME
    }
}
