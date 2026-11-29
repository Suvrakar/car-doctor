package com.garidoctor.app.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import java.io.File

/**
 * Crash safety, without any crash-reporting SDK (nothing leaves the phone unless the user sends it):
 *
 * - [handler] for coroutine scopes: a failed background task (database, network, file) is logged and
 *   shown as a short message instead of closing the app.
 * - [install] records an uncaught crash to a private file, then lets Android end the process as
 *   usual (continuing after an unknown error could corrupt data). On the next launch the app offers
 *   to email the report ([pending] / [sendReport]).
 */
object CrashGuard {
    private const val TAG = "CrashGuard"
    private const val FILE = "last_crash.txt"
    private const val CONTACT = "kar.suvra6682@gmail.com"

    fun install(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { File(app.filesDir, FILE).writeText(report(app, thread, e)) }
            previous?.uncaughtException(thread, e)
        }
    }

    /** For CoroutineScope(... + CrashGuard.handler(ctx)) and launch(handler). */
    fun handler(context: Context, quiet: Boolean = false) = CoroutineExceptionHandler { _, e ->
        if (e is CancellationException) return@CoroutineExceptionHandler
        Log.e(TAG, "background task failed", e)
        if (!quiet) Handler(Looper.getMainLooper()).post {
            runCatching { Toast.makeText(context.applicationContext, message(context), Toast.LENGTH_SHORT).show() }
        }
    }

    /** The saved report from a previous crash, if any. */
    fun pending(context: Context): String? = runCatching { File(context.filesDir, FILE).takeIf { it.exists() }?.readText() }.getOrNull()

    fun dismiss(context: Context) { runCatching { File(context.filesDir, FILE).delete() } }

    fun sendReport(context: Context, report: String) {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
            putExtra(Intent.EXTRA_EMAIL, arrayOf(CONTACT))
            putExtra(Intent.EXTRA_SUBJECT, "Car Doctor AI crash report")
            putExtra(Intent.EXTRA_TEXT, report.take(60_000))
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
        dismiss(context)
    }

    private fun message(context: Context): String {
        val bn = context.getSharedPreferences("garidoctor", Context.MODE_PRIVATE).getString("lang", null) == "bn"
        return if (bn) "কিছু একটা ভুল হয়েছে। আবার চেষ্টা করুন।" else "Something went wrong. Please try again."
    }

    private fun report(context: Context, thread: Thread, e: Throwable): String {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).let { "${it.versionName} (${if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else @Suppress("DEPRECATION") it.versionCode.toLong()})" } }.getOrDefault("?")
        // Device and app details plus the stack trace only: no vehicles, locations or other user data.
        return buildString {
            appendLine("App: $version")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Thread: ${thread.name}")
            appendLine()
            append(Log.getStackTraceString(e))
        }
    }
}
