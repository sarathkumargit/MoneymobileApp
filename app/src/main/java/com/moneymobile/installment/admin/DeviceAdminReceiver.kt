package com.moneymobile.installment.admin

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.moneymobile.installment.provisioning.ProvisioningSetup
import com.moneymobile.installment.service.ManagementService
import com.moneymobile.installment.util.SetupLog

class DeviceAdminReceiver : DeviceAdminReceiver() {

    companion object {
        private const val TAG = "DeviceAdminReceiver"
    }

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Log.i(TAG, "Device Admin enabled")
        SetupLog.step(context, "admin enabled")
        // `adb shell dpm set-device-owner` triggers onEnabled (onProfileProvisioningComplete
        // only fires for QR/NFC provisioning), so apply the baseline protections here too.
        // Off the main thread: during QR setup a slow phone could otherwise time out here.
        val pending = goAsync()
        ProvisioningSetup.finishInBackground(context, "enabled") { pending.finish() }
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Log.w(TAG, "Device Admin disabled — reporting security event")
        // Report tamper to backend even if we lose control
        ManagementService.reportSecurityEvent(context, "ADMIN_DISABLED")
    }

    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        super.onProfileProvisioningComplete(context, intent)
        Log.i(TAG, "Device Owner provisioning complete")
        SetupLog.step(context, "qr: provisioning complete")
        // QR setup: save the shop details from the QR and register in the background.
        try {
            ProvisioningSetup.handle(context, ProvisioningSetup.extrasFrom(intent))
        } catch (e: Throwable) {
            SetupLog.step(context, "qr: save shop details (complete)", e)
        }
        // Restrictions + background service, off the main thread (see ProvisioningSetup).
        val pending = goAsync()
        ProvisioningSetup.finishInBackground(context, "complete", startService = true) { pending.finish() }
    }

    override fun onPasswordFailed(context: Context, intent: Intent) {
        super.onPasswordFailed(context, intent)
        Log.w(TAG, "Password attempt failed")
        ManagementService.reportSecurityEvent(context, "PASSWORD_FAILED")
    }
}
