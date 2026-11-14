package com.moneymobile.installment.provisioning

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import com.moneymobile.installment.admin.DevicePolicyController
import com.moneymobile.installment.service.ManagementService
import com.moneymobile.installment.util.AppPreferences
import com.moneymobile.installment.util.SetupLog

/**
 * QR-code provisioning: the website's QR contains an "admin extras bundle" with the shop id,
 * shop secret and server address. Android hands that bundle to the app during setup; we save it
 * exactly like the USB setup file does and let [AutoEnrollWorker] register the phone as soon as
 * it has network — no typing, no computer.
 */
object ProvisioningSetup {
    private const val TAG = "MMProvision"

    /** Seconds after setup starts before the "how did setup go" report is sent (lets setup finish first). */
    private const val REPORT_DELAY_S = 120L

    private val finishLock = Any()

    fun extrasFrom(intent: Intent?): PersistableBundle? {
        intent ?: return null
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, PersistableBundle::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra<PersistableBundle>(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE)
            }
        } catch (e: Throwable) {
            Log.w(TAG, "extras: ${e.message}")
            null
        }
    }

    /** Saves the shop details from the QR (if present) and schedules registration. Safe to call repeatedly. */
    fun handle(context: Context, extras: PersistableBundle?) {
        val shopId = extras?.getString("shop_id")?.trim()
        val secret = extras?.getString("enroll_secret")?.trim()
        val server = extras?.getString("server_url")?.trim()
        if (shopId.isNullOrBlank() || secret.isNullOrBlank()) {
            Log.w(TAG, "No shop details in provisioning extras")
            return
        }
        val alreadySame = AppPreferences.getSetupShopId(context) == shopId && AppPreferences.isEnrolled(context)
        if (!server.isNullOrBlank() && server.startsWith("http")) AppPreferences.setServerUrl(context, server)
        if (!alreadySame) {
            AppPreferences.setSetupConfig(context, shopId, secret)
            AppPreferences.resetRegistrationForSetup(context)
        }
        Log.i(TAG, "Provisioned for shop=$shopId server=$server")
        SetupLog.step(context, "shop details saved")
        AutoEnrollWorker.enqueue(context)
        // Whatever happens next (success, or Android's "Something went wrong"), tell the shop.
        SetupReportWorker.enqueue(context, SetupReportWorker.STAGE_PROVISIONING, REPORT_DELAY_S)
    }

    /**
     * The heavy part of setup — device restrictions, permissions, starting the background
     * service — on a background thread. Setup screens and broadcast receivers must return within
     * a few seconds; on slower phones doing this inline could make Android abandon setup.
     * Every step is guarded and logged. Safe to call from several places at once (serialised).
     * [startService]: also start the background service (as the provisioning-complete step always did).
     * [onDone] runs when finished (used to release a receiver's goAsync()).
     */
    fun finishInBackground(context: Context, source: String, startService: Boolean = false, onDone: (() -> Unit)? = null) {
        val app = context.applicationContext
        Thread({
            try {
                synchronized(finishLock) {
                    val dpc = DevicePolicyController(app)
                    if (dpc.isDeviceOwner) {
                        try {
                            dpc.applyAllRestrictions()
                            SetupLog.step(app, "$source: protections applied")
                        } catch (e: Throwable) {
                            SetupLog.step(app, "$source: protections", e)
                        }
                    } else {
                        SetupLog.step(app, "$source: not device owner yet")
                    }
                    if (startService) try {
                        app.startForegroundService(Intent(app, ManagementService::class.java))
                    } catch (e: Throwable) {
                        // Not fatal: AutoEnrollWorker, the boot receiver and the app screens start it too.
                        SetupLog.step(app, "$source: start service", e)
                    }
                }
            } finally {
                try { onDone?.invoke() } catch (e: Throwable) { }
            }
        }, "mm-setup-$source").start()
    }
}
