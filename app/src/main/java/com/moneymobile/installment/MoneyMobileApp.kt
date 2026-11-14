package com.moneymobile.installment

import android.app.Application
import com.moneymobile.installment.api.ApiClient
import com.moneymobile.installment.provisioning.SetupReportWorker
import com.moneymobile.installment.util.SetupLog

/** Runs before any activity, service or receiver in the app process. */
class MoneyMobileApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ApiClient.init(this)
        installCrashRecorder()
    }

    /**
     * Any crash is written down and a setup report is queued, so the shop sees on the website what
     * went wrong on this phone (setup failures on some brands were otherwise invisible). Android's
     * normal crash handling still runs afterwards — this only observes.
     */
    private fun installCrashRecorder() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            SetupLog.crash(this, thread, error)
            SetupReportWorker.enqueue(this, SetupReportWorker.STAGE_CRASH)
            if (previous != null) previous.uncaughtException(thread, error)
            else { android.os.Process.killProcess(android.os.Process.myPid()); kotlin.system.exitProcess(10) }
        }
    }
}
