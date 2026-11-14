package com.moneymobile.installment.provisioning

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.telephony.TelephonyManager
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.moneymobile.installment.BuildConfig
import com.moneymobile.installment.admin.DevicePolicyController
import com.moneymobile.installment.api.ApiClient
import com.moneymobile.installment.model.SetupReportRequest
import com.moneymobile.installment.util.AppPreferences
import com.moneymobile.installment.util.SetupLog
import java.util.concurrent.TimeUnit

/**
 * Sends a short setup report to the shop's website: phone model, Android version, whether the app
 * became Device Owner / registered / can read the IMEI, the setup steps and any crash.
 * Shown on Device Mgmt → "Setup reports", so a phone that fails to set up on any brand tells the
 * shop why. Authenticates with the shop id + secret saved from the QR / USB setup; does nothing if
 * this phone has no shop details yet. Best effort: a few retries, then gives up quietly.
 */
class SetupReportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val stage = inputData.getString(KEY_STAGE) ?: STAGE_PROVISIONING
        val shopId = AppPreferences.getSetupShopId(ctx) ?: return Result.success()
        val secret = AppPreferences.getSetupSecret(ctx) ?: return Result.success()
        val crash = SetupLog.lastCrash(ctx)

        val body = SetupReportRequest(
            shopId = shopId,
            enrollSecret = secret,
            stage = if (crash != null) STAGE_CRASH else stage,
            brand = Build.MANUFACTURER,
            model = Build.MODEL,
            androidVersion = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            appVersion = BuildConfig.VERSION_NAME,
            deviceOwner = runCatching { DevicePolicyController(ctx).isDeviceOwner }.getOrDefault(false),
            enrolled = AppPreferences.isEnrolled(ctx),
            imeiReadable = imeiReadable(ctx),
            steps = SetupLog.steps(ctx).takeLast(4000).ifBlank { null },
            crash = crash,
        )
        return try {
            val res = ApiClient.service.reportSetup(body)
            if (res.isSuccessful) {
                if (crash != null) SetupLog.clearCrash(ctx)
                Result.success()
            } else if (res.code() in 400..499) {
                Log.w(TAG, "setup report rejected: ${res.code()}") // wrong secret / old server: retrying won't help
                Result.success()
            } else retryOrGiveUp()
        } catch (e: Exception) {
            Log.w(TAG, "setup report: ${e.message}")
            retryOrGiveUp()
        }
    }

    private fun retryOrGiveUp(): Result = if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.success()

    @SuppressLint("MissingPermission", "HardwareIds")
    private fun imeiReadable(ctx: Context): Boolean = try {
        val tm: TelephonyManager? = ctx.getSystemService(TelephonyManager::class.java)
        val imei: String? = tm?.imei
        imei != null && imei.isNotBlank()
    } catch (e: Throwable) { false }

    companion object {
        private const val TAG = "MMSetupReport"
        private const val WORK = "mm_setup_report"
        private const val KEY_STAGE = "stage"
        private const val MAX_ATTEMPTS = 6
        const val STAGE_PROVISIONING = "provisioning"
        const val STAGE_CRASH = "crash"
        const val STAGE_ENROLLED = "enrolled"

        /** Queues a report. Safe from anywhere (even a crash handler); never throws. */
        fun enqueue(context: Context, stage: String, delaySeconds: Long = 0) {
            try {
                val req = OneTimeWorkRequestBuilder<SetupReportWorker>()
                    .setInputData(workDataOf(KEY_STAGE to stage))
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, req)
            } catch (e: Throwable) {
                Log.w(TAG, "enqueue: ${e.message}")
            }
        }
    }
}
