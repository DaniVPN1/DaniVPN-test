package dev.cluvex.zedsecure

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Safety net: records any uncaught exception to filesDir/last_crash.txt. A crash during
 * startup (first [STARTUP_WINDOW_MS] of the process) also opens [CrashReportActivity] in its
 * own ":crash" process, and the next launch of MainActivity shows the saved report.
 */
object CrashGuard {
    private const val FILE = "last_crash.txt"
    private const val STARTUP_WINDOW_MS = 20_000L
    private val startedAt = SystemClock.uptimeMillis()
    @Volatile private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val startup = SystemClock.uptimeMillis() - startedAt < STARTUP_WINDOW_MS
            runCatching { save(context, thread, error, startup) }
            if (startup) {
                runCatching {
                    val app = context.applicationContext ?: context
                    app.startActivity(
                        Intent().setClassName(app.packageName, CrashReportActivity::class.java.name)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                    )
                }
                Process.killProcess(Process.myPid())
                System.exit(10)
            }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun save(context: Context, thread: Thread, error: Throwable, startup: Boolean) {
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull()
        val text = buildString {
            append("Dani VPN ").append(version ?: "?").append(if (startup) " (startup crash)" else "").append('\n')
            append("Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(") ")
            append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
            append("ABIs: ").append(Build.SUPPORTED_ABIS.joinToString()).append('\n')
            append("Thread: ").append(thread.name).append('\n')
            append("Time: ").append(java.util.Date().toString()).append("\n\n")
            append(sw.toString())
        }
        File(context.filesDir, FILE).writeText(text.take(60_000))
    }

    fun pending(context: Context): String? =
        runCatching { File(context.filesDir, FILE).takeIf { it.exists() }?.readText() }.getOrNull()

    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE).delete() }
    }

    /** True in the lightweight ":crash" process, where the app's heavy init must not run. */
    fun isCrashProcess(context: Context): Boolean {
        val name = if (Build.VERSION.SDK_INT >= 28) {
            android.app.Application.getProcessName()
        } else {
            runCatching { File("/proc/self/cmdline").readText().trim('\u0000', ' ', '\n') }.getOrNull()
        }
        return name?.endsWith(":crash") == true
    }
}
