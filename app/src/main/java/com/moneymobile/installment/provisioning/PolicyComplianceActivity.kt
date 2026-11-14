package com.moneymobile.installment.provisioning

import android.app.Activity
import android.os.Bundle
import com.moneymobile.installment.util.SetupLog

/**
 * Last step of QR setup (Android 10+): the app is now Device Owner. Save the shop details
 * (again, in case the earlier step didn't get them), answer at once, and do the heavy work
 * (restrictions, background service) off the main thread so a slow phone can't fail setup.
 */
class PolicyComplianceActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SetupLog.step(this, "qr: policy compliance")
        try {
            ProvisioningSetup.handle(this, ProvisioningSetup.extrasFrom(intent))
        } catch (e: Throwable) {
            SetupLog.step(this, "qr: save shop details (compliance)", e)
        }
        ProvisioningSetup.finishInBackground(applicationContext, "compliance")
        setResult(RESULT_OK)
        finish()
    }
}
