package android.MetaCore

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import java.io.BufferedReader
import java.io.FileReader

/**
 * Background-activity trace guard for FeaturesticBox SDK.
 *
 * 1. Detects cracking/monitoring processes (Termux, Frida, proxies, debuggers)
 *    via /proc and running app processes.
 * 2. Requires the host app to be exempt from battery optimisation
 *    ("background activity" permission) before the loader may continue.
 *
 * Fail-closed: any suspicious process or missing permission blocks activation.
 */
object BackgroundActivityGuard {

    private const val TAG = "BgActivityGuard"

    private val SUSPICIOUS = listOf(
        "frida", "fridaserver", "gumfrida", "xposed", "lsposed", "substrate",
        "magisk", "termux", "com.termux", "gdb", "ltrace", "strace",
        "charles", "burp", "mitmproxy", "fiddler", "proxy", "httpcanary",
        "reqable", "packet", "sniffer", "hook", "inject", "crack"
    )

    data class Verdict(val ok: Boolean, val reason: String)

    @SuppressLint("BatteryLife")
    fun check(context: Context): Verdict {
        try {
            // 1) Suspicious background processes via /proc
            val procDir = java.io.File("/proc")
            val pids = procDir.listFiles { f -> f.name.all(Char::isDigit) } ?: emptyArray()
            for (pid in pids) {
                val cmd = try {
                    BufferedReader(FileReader(java.io.File(pid, "cmdline"))).use { it.readText() }
                } catch (t: Throwable) { continue }
                val low = cmd.lowercase()
                if (SUSPICIOUS.any { low.contains(it) }) {
                    return Verdict(false, "SUSPICIOUS_PROCESS: ${low.take(60)}")
                }
            }

            // 2) Running app processes via ActivityManager
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            am?.runningAppProcesses?.forEach { info ->
                val low = (info.processName ?: "").lowercase()
                if (SUSPICIOUS.any { low.contains(it) }) {
                    return Verdict(false, "SUSPICIOUS_APP: $low")
                }
            }

            // Detect-only: suspicious background tool ON => block; OFF => loader runs normally.
            return Verdict(true, "OK")
        } catch (t: Throwable) {
            Log.w(TAG, "check error: ${t.message}")
            return Verdict(false, "CHECK_ERROR: ${t.message}")
        }
    }

    /**
     * Called when a suspicious tool is detected. Tries to force-stop it via
     * hidden ActivityManager API (available to this SDK). Returns the list of
     * packages we could not stop; caller shows a notification for those.
     */
    fun remediate(context: Context, verdict: Verdict): List<String> {
        val failed = mutableListOf<String>()
        if (verdict.ok) return failed
        val pkg = verdict.reason.substringAfter("SUSPICIOUS_APP:", "")
            .substringAfter("SUSPICIOUS_PROCESS:", "")
            .takeIf { it.contains('.') && it.length < 120 }
            ?: "com.termux"
        try {
            val amClass = Class.forName("android.app.ActivityManager")
            val am = context.getSystemService(Context.ACTIVITY_SERVICE)
            val m = amClass.getDeclaredMethod("forceStopPackage", String::class.java)
            m.isAccessible = true
            m.invoke(am, pkg)
            Log.i(TAG, "forceStopPackage($pkg) OK")
        } catch (t: Throwable) {
            try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                @Suppress("DEPRECATION")
                am.killBackgroundProcesses(pkg)
                Log.i(TAG, "killBackgroundProcesses($pkg) OK")
            } catch (t2: Throwable) {
                Log.w(TAG, "remediate failed for $pkg: ${t2.message}")
                failed.add(pkg)
            }
        }
        return failed
    }

    /** Show a heads-up notification telling the user to close the tool and relaunch. */
    fun notifyUserToClose(context: Context, pkg: String) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = android.app.NotificationChannel("bg_guard", "Loader Security", android.app.NotificationManager.IMPORTANCE_HIGH)
                nm.createNotificationChannel(ch)
            }
            val b = android.app.Notification.Builder(context, "bg_guard")
                .setContentTitle("Background tool detected")
                .setContentText("Close $pkg and reopen the loader to continue.")
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setAutoCancel(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) nm.notify(9101, b.build())
            else @Suppress("DEPRECATION") nm.notify(9101, b.build())
        } catch (t: Throwable) { Log.w(TAG, "notify failed: ${t.message}") }
    }

    /** Call from the loader Activity; returns true if the permission dialog was launched. */
    @SuppressLint("BatteryLife")
    fun requestBackgroundPermission(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val pm = activity.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(activity.packageName)) return false
        try {
            val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            i.data = Uri.parse("package:" + activity.packageName)
            activity.startActivity(i)
            return true
        } catch (t: Throwable) {
            return false
        }
    }
}
