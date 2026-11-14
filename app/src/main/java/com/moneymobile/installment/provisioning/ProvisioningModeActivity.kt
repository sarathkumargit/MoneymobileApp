package com.moneymobile.installment.provisioning

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import com.moneymobile.installment.util.SetupLog

/**
 * Android 10+ asks the app which mode to provision (QR setup). We always answer "fully managed
 * device" (Device Owner) and save the shop details from the QR.
 *
 * Must answer quickly and must never crash: if this screen fails, the phone shows
 * "Something went wrong" and has to be reset. So everything except the answer is best effort.
 */
class ProvisioningModeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SetupLog.step(this, "qr: provisioning mode requested${allowedModes()}")
        try {
            ProvisioningSetup.handle(this, ProvisioningSetup.extrasFrom(intent))
        } catch (e: Throwable) {
            SetupLog.step(this, "qr: save shop details", e)
        }
        val result = Intent()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            result.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE, DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE)
        }
        setResult(RESULT_OK, result)
        finish()
    }

    /** Which modes this phone offers (Android 12+), for the setup report — e.g. " (allowed: [1])". */
    private fun allowedModes(): String = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            intent?.getIntegerArrayListExtra(DevicePolicyManager.EXTRA_PROVISIONING_ALLOWED_PROVISIONING_MODES)
                ?.let { " (allowed: $it, 1=fully managed)" } ?: ""
        } else ""
    } catch (e: Throwable) { "" }
}
