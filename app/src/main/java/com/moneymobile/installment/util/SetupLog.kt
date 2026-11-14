package com.moneymobile.installment.util

import android.content.Context
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A short, plain-text record of how setup went on this phone, so the shop can see on the website
 * WHY a phone failed to set up (any brand, any Android version) instead of guessing.
 *
 * Deliberately simple and crash-safe:
 *  - plain SharedPreferences (not the encrypted store): it must still work while the app is
 *    crashing or the phone's keystore is not ready during the welcome screens. It holds no secrets
 *    — only step names, the phone model and error text.
 *  - every call is wrapped; logging must never be the thing that breaks setup.
 */
object SetupLog {
    private const val TAG = "MMSetupLog"
    private const val FILE = "mm_setup_log"
    private const val KEY_STEPS = "steps"
    private const val KEY_CRASH = "crash"
    private const val MAX_STEPS = 40
    private const val MAX_CRASH_CHARS = 3000

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Records that a setup step happened (or failed, when [error] is given). */
    fun step(context: Context, name: String, error: Throwable? = null) {
        try {
            val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
            val line = if (error == null) "$time $name" else "$time $name FAILED: ${error.javaClass.simpleName}: ${error.message}".take(300)
            val p = prefs(context)
            val lines = (p.getString(KEY_STEPS, "") ?: "").lines().filter { it.isNotBlank() } + line
            p.edit().putString(KEY_STEPS, lines.takeLast(MAX_STEPS).joinToString("\n")).commit()
            if (error == null) Log.i(TAG, line) else Log.w(TAG, line, error)
        } catch (e: Throwable) { }
    }

    /** Saves an app crash. Uses commit() because the process is about to die. */
    fun crash(context: Context, thread: Thread, error: Throwable) {
        try {
            val trace = Log.getStackTraceString(error).take(MAX_CRASH_CHARS)
            prefs(context).edit().putString(KEY_CRASH, "thread=${thread.name}\n$trace").commit()
        } catch (e: Throwable) { }
    }

    fun steps(context: Context): String = try { prefs(context).getString(KEY_STEPS, "") ?: "" } catch (e: Throwable) { "" }
    fun lastCrash(context: Context): String? = try { prefs(context).getString(KEY_CRASH, null) } catch (e: Throwable) { null }

    /** After a crash report reached the server, so the same crash is not sent again. */
    fun clearCrash(context: Context) {
        try { prefs(context).edit().remove(KEY_CRASH).commit() } catch (e: Throwable) { }
    }
}
