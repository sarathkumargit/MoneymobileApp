package com.moneymobile.installment.security

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.moneymobile.installment.R
import com.moneymobile.installment.model.TamperNotice
import com.moneymobile.installment.ui.SplashActivity

/**
 * The notice a customer sees after the shop's system detects a high-risk change to the phone (a reset, a flash
 * attempt, USB debugging...). Shown once per alert. The server signs it (CommandSig.noticeOk), so a fake reply
 * can't put messages on the phone.
 */
object SecurityNotice {
    private const val CHANNEL_ID = "mm_security"
    private const val NOTIFICATION_ID = 7302
    private const val PREFS = "mm_security"
    private const val K_LAST_NOTICE = "last_notice_id"

    fun show(context: Context, n: TamperNotice) {
        val app = context.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (n.id.isBlank() || p.getString(K_LAST_NOTICE, null) == n.id) return
        try {
            val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Security notices", NotificationManager.IMPORTANCE_HIGH))
            }
            val open = PendingIntent.getActivity(
                app, 0, Intent(app, SplashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(app, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(n.title ?: "Security check")
                .setContentText(n.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(n.text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIFICATION_ID, notification)
            p.edit().putString(K_LAST_NOTICE, n.id).apply()
        } catch (e: Exception) {
            Log.w("SecurityNotice", "not shown: ${e.message}")
        }
    }
}
