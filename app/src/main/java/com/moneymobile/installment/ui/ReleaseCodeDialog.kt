package com.moneymobile.installment.ui

import android.content.Intent
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.moneymobile.installment.util.OfflineRelease

/**
 * "Release with shop code" (app 1.11.4). Shop use only: the owner creates the 10-digit code on the
 * website (customer page or Device Mgmt → Offline release code). Works without internet.
 */
object ReleaseCodeDialog {

    fun show(activity: AppCompatActivity, onReleased: () -> Unit) {
        val input = EditText(activity).apply {
            hint = "10-digit release code"
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(10))
            textSize = 22f
            letterSpacing = 0.15f
        }
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val box = LinearLayout(activity).apply { setPadding(pad, pad / 2, pad, 0); addView(input, LinearLayout.LayoutParams(-1, -2)) }
        AlertDialog.Builder(activity)
            .setTitle("Release with shop code")
            .setMessage("For the shop only. This removes MoneyMobile's protection from this phone so it can be factory reset. Works without internet.")
            .setView(box)
            .setPositiveButton("Release") { _, _ -> check(activity, input.text.toString(), onReleased) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun check(activity: AppCompatActivity, code: String, onReleased: () -> Unit) {
        when (val r = OfflineRelease.verify(activity, code)) {
            is OfflineRelease.Result.Ok -> {
                val err = OfflineRelease.releaseNow(activity, r.step)
                if (err != null) {
                    AlertDialog.Builder(activity).setTitle("Not released").setMessage(err).setPositiveButton("OK", null).show()
                    return
                }
                AlertDialog.Builder(activity)
                    .setTitle("Phone released")
                    .setMessage("MoneyMobile no longer manages this phone. You can now factory reset it: Settings → About phone → Factory reset. The shop's website is told when the phone next has internet.")
                    .setCancelable(false)
                    .setPositiveButton("Open Settings") { _, _ ->
                        try { activity.startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (e: Exception) { }
                        onReleased()
                    }
                    .setNegativeButton("Done") { _, _ -> onReleased() }
                    .show()
            }
            is OfflineRelease.Result.Wrong -> Toast.makeText(activity,
                "Wrong or expired release code. ${OfflineRelease.triesLeft(activity)} tries left.", Toast.LENGTH_LONG).show()
            is OfflineRelease.Result.Used -> Toast.makeText(activity,
                "That release code was already used. Ask the shop for a new one.", Toast.LENGTH_LONG).show()
            is OfflineRelease.Result.Blocked -> Toast.makeText(activity,
                "Too many wrong codes. Try again in ${r.minutesLeft} min.", Toast.LENGTH_LONG).show()
            is OfflineRelease.Result.NotEnrolled -> Toast.makeText(activity,
                "This phone isn't registered with the shop, so there is nothing to release.", Toast.LENGTH_LONG).show()
        }
    }
}
