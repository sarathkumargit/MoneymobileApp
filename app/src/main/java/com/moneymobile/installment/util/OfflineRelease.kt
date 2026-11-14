package com.moneymobile.installment.util

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.moneymobile.installment.admin.DevicePolicyController
import com.moneymobile.installment.service.HeartbeatWorker
import com.moneymobile.installment.service.ManagementService
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * "Offline release code" (app 1.11.4): the shop owner makes a 10-digit code on the website; typed on
 * this phone it removes ALL of MoneyMobile's protection with no internet — reset protection, every
 * restriction, the kiosk and Device Owner — so the phone can be factory reset and set up again.
 *
 * Same shared secret as the 30-min unlock code (sha256 of this phone's device token) but a different
 * label ("mm-release"), so an unlock code can never release the phone. 10-minute time steps; codes
 * made in the last 2 hours are accepted (+10 min clock slack); each step once; 5 wrong tries block
 * code entry for 30 minutes.
 *
 * Keep in sync with src/lib/devices/offline-release.ts in the web app.
 */
object OfflineRelease {
    private const val TAG = "OfflineRelease"
    private const val STEP_SECONDS = 600L
    private const val PAST_STEPS = 12    // 2 hours back
    private const val FUTURE_STEPS = 1   // 10 minutes forward (clock slack)
    private const val MAX_FAILS = 5
    private const val BLOCK_MS = 30 * 60 * 1000L
    private const val PREFS = "mm_release"

    sealed class Result {
        data class Ok(val step: Long) : Result()
        object Wrong : Result()
        object Used : Result()
        data class Blocked(val minutesLeft: Long) : Result()
        object NotEnrolled : Result()
    }

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Checks the code. Does NOT use it up — call [releaseNow] with the returned step. */
    fun verify(context: Context, input: String): Result {
        val deviceId = AppPreferences.getDeviceId(context) ?: return Result.NotEnrolled
        val token = AppPreferences.getDeviceToken(context) ?: return Result.NotEnrolled
        val p = prefs(context)
        val now = OfflineLockGuard.trustedNow(context)
        val blockedUntil = p.getLong("blocked_until", 0L)
        if (blockedUntil > now) return Result.Blocked((blockedUntil - now + 59_999) / 60_000)

        val code = input.filter { it.isDigit() }
        val key = sha256Hex(token)
        // Use trustedNow for step calculation so moving the system clock can't reuse expired codes.
        val nowStep = OfflineLockGuard.trustedNow(context) / 1000 / STEP_SECONDS
        val usedStep = p.getLong("used_step", -1L)
        var matchedUsed = false
        if (code.length == 10) {
            for (step in (nowStep - PAST_STEPS)..(nowStep + FUTURE_STEPS)) {
                if (codeFor(key, deviceId, step) == code) {
                    if (step <= usedStep) { matchedUsed = true; continue }
                    p.edit().putInt("fails", 0).putLong("blocked_until", 0L).apply()
                    return Result.Ok(step)
                }
            }
        }
        if (matchedUsed) return Result.Used
        val fails = p.getInt("fails", 0) + 1
        if (fails >= MAX_FAILS) {
            p.edit().putInt("fails", 0).putLong("blocked_until", OfflineLockGuard.trustedNow(context) + BLOCK_MS).apply()
            return Result.Blocked(BLOCK_MS / 60_000)
        }
        p.edit().putInt("fails", fails).apply()
        return Result.Wrong
    }

    fun triesLeft(context: Context): Int = MAX_FAILS - prefs(context).getInt("fails", 0)

    /**
     * Removes everything (same tear-down as the shop's Release button). Returns null when the phone is
     * free, or a message when Android refused — then nothing is used up and the code can be tried again.
     */
    fun releaseNow(context: Context, step: Long): String? {
        val app = context.applicationContext
        val deviceId = AppPreferences.getDeviceId(app)
        val token = AppPreferences.getDeviceToken(app)
        val dpc = DevicePolicyController(app)
        AppPreferences.setDeviceLocked(app, false)
        dpc.releaseFully()
        if (dpc.isDeviceOwner) {
            Log.e(TAG, "release incomplete - app is still device owner")
            return if (dpc.frpStatus().first == "on")
                "Reset protection could not be removed. Restart the phone and enter the code again."
            else "Android did not let MoneyMobile go. Restart the phone and enter the code again."
        }
        prefs(app).edit().putLong("used_step", step).apply()
        AppPreferences.setReleased(app, true)
        // Stop all background management.
        try { HeartbeatWorker.cancelAll(app) } catch (e: Exception) { }
        try { OfflineLockGuard.cancel(app) } catch (e: Exception) { }
        try { LockWarnings.cancel(app) } catch (e: Exception) { }
        try { app.stopService(Intent(app, ManagementService::class.java)) } catch (e: Exception) { }
        // Tell the shop as soon as there is internet (works even if the app is never opened again).
        if (deviceId != null && token != null) {
            prefs(app).edit().putLong("report_at", System.currentTimeMillis())
                .putString("report_dev", deviceId).putString("report_tok", token).apply()
            ReleaseReportWorker.enqueue(app)
        }
        Log.i(TAG, "Phone released with an offline release code")
        return null
    }

    internal fun pendingReport(c: Context): Triple<String, String, Long>? {
        val p = prefs(c)
        val dev = p.getString("report_dev", null) ?: return null
        val tok = p.getString("report_tok", null) ?: return null
        return Triple(dev, tok, p.getLong("report_at", System.currentTimeMillis()))
    }

    internal fun clearReport(c: Context) {
        prefs(c).edit().remove("report_dev").remove("report_tok").remove("report_at").apply()
    }

    internal fun codeFor(keyHex: String, deviceId: String, step: Long): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(keyHex.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val h = mac.doFinal("mm-release:$deviceId:$step".toByteArray(Charsets.UTF_8))
        val off = h[h.size - 1].toInt() and 0x0f
        var n = (h[off].toLong() and 0x7f)
        for (i in 1 until 8) n = (n shl 8) or (h[off + i].toLong() and 0xff)
        return (n % 10_000_000_000L).toString().padStart(10, '0')
    }

    private fun sha256Hex(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

/** Reports an offline release to the shop once the phone has internet; retries until it gets through. */
class ReleaseReportWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val (dev, tok, at) = OfflineRelease.pendingReport(applicationContext) ?: return Result.success()
        val ok = ManagementService.sendSecurityEvent(applicationContext, dev, tok, "OFFLINE_RELEASE_CODE",
            "Released on the phone with a shop release code", at)
        return if (ok) { OfflineRelease.clearReport(applicationContext); Result.success() } else Result.retry()
    }

    companion object {
        private const val WORK_NAME = "mm_release_report"
        fun enqueue(context: Context) {
            val req = OneTimeWorkRequestBuilder<ReleaseReportWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
