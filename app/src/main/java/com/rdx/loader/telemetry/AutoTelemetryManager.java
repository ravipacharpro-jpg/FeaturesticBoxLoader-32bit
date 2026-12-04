package com.rdx.loader.telemetry;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import com.rdx.loader.AppConfig;
import com.rdx.loader.BuildConfig;
import com.rdx.loader.auth.PhpAuthManager;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Real-Time Automatic Telemetry, Native Crash & SO Offset Sentinel for RDX LOADER.
 * Captures:
 *   1. Native crashes (SIGSEGV, SIGABRT, SIGBUS, SIGILL, debuggerd dumps) via continuous Logcat Sentinel
 *   2. .so Library fault offsets (e.g. libanogs.so +0x21813C) for IDA Pro / Ghidra debugging
 *   3. In-Game Termination / Client side data conflict detection
 *   4. Uncaught Java exceptions
 *   5. UI stalls and ANR watchdogs (> 5.0 seconds)
 */
public final class AutoTelemetryManager {

    private static final String TELEMETRY_URL = com.rdx.loader.auth.RdxSecurityGuard.getTelemetryCrashUrl();
    private static final String FALLBACK_TELEMETRY_URL = com.rdx.loader.auth.RdxSecurityGuard.getFallbackTelemetryCrashUrl();
    private static final int MAX_BUFFER_LINES = 400;
    private static final ArrayDeque<String> sLogcatRingBuffer = new ArrayDeque<>(MAX_BUFFER_LINES);

    private static final AtomicBoolean sSessionReported = new AtomicBoolean(false);
    private static final AtomicBoolean sWatchdogStarted = new AtomicBoolean(false);
    private static final AtomicBoolean sSentinelStarted = new AtomicBoolean(false);
    private static final AtomicBoolean sGameWatcherActive = new AtomicBoolean(false);

    private static volatile long sLastReportTime = 0;
    private static volatile long sLastSentinelReportTime = 0;

    private AutoTelemetryManager() {}

    /**
     * Initializes background telemetry and starts the automatic ANR watchdog and logcat sentinel.
     */
    public static void init(final Context context) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();

        // 1. Install UncaughtExceptionHandler to auto-report crashes synchronously before exit
        final Thread.UncaughtExceptionHandler defaultHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                reportCrashSync(appCtx, throwable, "Uncaught Exception on " + (thread != null ? thread.getName() : "unknown"));
            } catch (Throwable ignored) {
            } finally {
                if (defaultHandler != null) {
                    defaultHandler.uncaughtException(thread, throwable);
                }
            }
        });

        // 2. Send automatic session startup telemetry
        sendSessionStart(appCtx);

        // 3. Start automated ANR Watchdog
        startAnrWatchdog(appCtx);

        // 4. Start real-time background Logcat Crash & SO Sentinel
        startContinuousLogcatSentinel(appCtx);
    }

    public static String getAppVersion(Context ctx) {
        try {
            if (ctx != null) {
                return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
            }
        } catch (Throwable ignored) {}
        return BuildConfig.VERSION_NAME;
    }

    public static String collectLogcat(int maxLines) {
        synchronized (sLogcatRingBuffer) {
            if (!sLogcatRingBuffer.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                int total = sLogcatRingBuffer.size();
                int target = Math.min(total, Math.max(30, maxLines));
                int skip = total - target;
                int idx = 0;
                for (String l : sLogcatRingBuffer) {
                    if (idx++ >= skip) {
                        sb.append(l).append('\n');
                    }
                }
                return sb.toString();
            }
        }
        try {
            int lines = Math.max(30, Math.min(maxLines, 300));
            Process p = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-t", String.valueOf(lines), "-v", "time"});
            BufferedReader reader = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            long start = System.currentTimeMillis();
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
                if (System.currentTimeMillis() - start > 2000) {
                    break;
                }
            }
            reader.close();
            p.destroy();
            return sb.toString();
        } catch (Throwable t) {
            return "[Logcat access unavailable: " + t.getMessage() + "]";
        }
    }

    public static void startContinuousLogcatSentinel(final Context context) {
        if (!sSentinelStarted.compareAndSet(false, true)) return;

        Thread sentinelThread = new Thread(() -> {
            while (true) {
                Process process = null;
                BufferedReader reader = null;
                try {
                    process = Runtime.getRuntime().exec(new String[]{"logcat", "-v", "time", "-T", "1"});
                    reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
                    String line;
                    while ((line = reader.readLine()) != null) {
                        synchronized (sLogcatRingBuffer) {
                            if (sLogcatRingBuffer.size() >= MAX_BUFFER_LINES) {
                                sLogcatRingBuffer.pollFirst();
                            }
                            sLogcatRingBuffer.addLast(line);
                        }
                        if (isCriticalErrorLine(line)) {
                            handleAutoDetectedCrash(context, line);
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (reader != null) {
                        try { reader.close(); } catch (Throwable ignored) {}
                    }
                    if (process != null) {
                        try { process.destroy(); } catch (Throwable ignored) {}
                    }
                }
                try {
                    Thread.sleep(3000);
                } catch (InterruptedException e) {
                    break;
                }
            }
        }, "AutoTelemetry-Sentinel");
        sentinelThread.setDaemon(true);
        sentinelThread.start();
    }

    private static boolean isCriticalErrorLine(String line) {
        if (line == null) return false;
        return line.contains("Fatal signal 11")
                || line.contains("Fatal signal 6")
                || line.contains("Fatal signal 7")
                || line.contains("Fatal signal 4")
                || line.contains("SEGV_ACCERR")
                || line.contains("SEGV_MAPERR")
                || line.contains("*** *** *** *** *** *** *** ***")
                || line.contains("FATAL EXCEPTION")
                || (line.contains("Process com.pubg.imobile") && line.contains("has died"))
                || line.contains("App Died: com.pubg.imobile")
                || (line.contains("Killing") && line.contains("com.pubg.imobile"))
                || line.contains("client side data conflict")
                || line.contains("ClientSideDataConflict")
                || line.contains("DATA_CONFLICT")
                || line.contains("ANR in com.pubg.imobile")
                || line.contains("ANR in com.rdx.loader");
    }

    private static void handleAutoDetectedCrash(final Context context, final String triggerLine) {
        long now = System.currentTimeMillis();
        if (now - sLastSentinelReportTime < 10000) {
            return; // Throttle to 1 report every 10 seconds
        }
        sLastSentinelReportTime = now;

        new Thread(() -> {
            try {
                String savedKey = PhpAuthManager.getSavedKey(context);
                String crashSignature = "AUTO_CRASH_DETECTED";
                String category = "auto_sentinel";

                if (triggerLine.contains("Fatal signal 11") || triggerLine.contains("SEGV_")) {
                    crashSignature = "AUTO_NATIVE_SIGSEGV";
                    category = "native_so";
                } else if (triggerLine.contains("Fatal signal 6") || triggerLine.contains("SIGABRT")) {
                    crashSignature = "AUTO_NATIVE_SIGABRT";
                    category = "native_so";
                } else if (triggerLine.contains("Fatal signal 7") || triggerLine.contains("SIGBUS")) {
                    crashSignature = "AUTO_NATIVE_SIGBUS";
                    category = "native_so";
                } else if (triggerLine.contains("data conflict") || triggerLine.contains("DATA_CONFLICT")) {
                    crashSignature = "GAME_CLIENT_DATA_CONFLICT_TERMINATION";
                    category = "termination";
                } else if (triggerLine.contains("has died") || triggerLine.contains("App Died") || triggerLine.contains("Killing")) {
                    crashSignature = "AUTO_GAME_PROCESS_TERMINATED";
                    category = "termination";
                } else if (triggerLine.contains("ANR in")) {
                    crashSignature = "AUTO_ANR_DETECTED";
                    category = "anr";
                } else if (triggerLine.contains("FATAL EXCEPTION")) {
                    crashSignature = "AUTO_JAVA_FATAL_EXCEPTION";
                    category = "java";
                }

                StringBuilder sb = new StringBuilder();
                sb.append("=== AUTOMATIC SENTINEL ERROR DETECTION ===\n");
                sb.append("Signature: ").append(crashSignature).append("\n");
                sb.append("Trigger Line: ").append(triggerLine.trim()).append("\n");
                sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
                sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n");
                sb.append("Fingerprint: ").append(Build.FINGERPRINT).append("\n");
                sb.append("User Key: ").append(savedKey != null && !savedKey.isEmpty() ? savedKey : "N/A").append("\n\n");
                sb.append("=== RECENT LOGCAT BUFFER (150 Lines) ===\n");
                String logcatData = collectLogcat(150);
                sb.append(logcatData);

                postPayload(crashSignature, category, savedKey, sb.toString());
            } catch (Throwable ignored) {
            }
        }, "AutoTelemetry-SentinelReporter").start();
    }

    public static void startGameLifecycleWatcher(final Context context, final String pkg) {
        if (!sGameWatcherActive.compareAndSet(false, true)) return;

        Thread watcher = new Thread(() -> {
            try {
                Thread.sleep(10000);
                boolean runningAt10s = isGameProcessRunning(context, pkg);
                if (!runningAt10s) {
                    reportEvent(context, "AUTO_GAME_FAILED_TO_START_10S", "termination",
                            "Game process (" + pkg + ") not found in running processes 10s after launch");
                    sGameWatcherActive.set(false);
                    return;
                }

                Thread.sleep(15000);
                boolean runningAt25s = isGameProcessRunning(context, pkg);
                if (!runningAt25s) {
                    reportEvent(context, "AUTO_GAME_INIT_TERMINATION_25S", "termination",
                            "Game process (" + pkg + ") died during early boot (10s-25s window)");
                    sGameWatcherActive.set(false);
                    return;
                }

                while (true) {
                    Thread.sleep(5000);
                    if (!isGameProcessRunning(context, pkg)) {
                        reportEvent(context, "AUTO_GAME_TERMINATED", "termination",
                                "Game process (" + pkg + ") exited or terminated after active run");
                        break;
                    }
                }
            } catch (InterruptedException ignored) {
            } finally {
                sGameWatcherActive.set(false);
            }
        }, "AutoTelemetry-GameWatcher");
        watcher.setDaemon(true);
        watcher.start();
    }

    private static boolean isGameProcessRunning(Context ctx, String pkg) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                List<ActivityManager.RunningAppProcessInfo> list = am.getRunningAppProcesses();
                if (list != null) {
                    for (ActivityManager.RunningAppProcessInfo pi : list) {
                        if (pi.processName != null && (pi.processName.equals(pkg) || pi.processName.contains(pkg) || pi.processName.endsWith(":p0"))) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static void reportEvent(final Context context, final String eventType, final String category, final String details) {
        new Thread(() -> {
            try {
                String savedKey = PhpAuthManager.getSavedKey(context);
                StringBuilder sb = new StringBuilder();
                sb.append("=== AUTOMATIC TELEMETRY EVENT ===\n");
                sb.append("Event: ").append(eventType).append("\n");
                sb.append("Details: ").append(details != null ? details : "").append("\n");
                sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
                sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n\n");
                sb.append("=== RECENT LOGCAT (150 Lines) ===\n");
                sb.append(collectLogcat(150));

                postPayload(eventType, category != null ? category : "auto_telemetry", savedKey, sb.toString());
            } catch (Throwable ignored) {
            }
        }, "AutoTelemetry-Event").start();
    }

    public static void reportCrashSync(final Context context, final Throwable throwable, final String details) {
        try {
            java.io.StringWriter sw = new java.io.StringWriter();
            java.io.PrintWriter pw = new java.io.PrintWriter(sw);
            if (throwable != null) {
                throwable.printStackTrace(pw);
            }
            String stacktrace = sw.toString();

            String savedKey = PhpAuthManager.getSavedKey(context);
            StringBuilder sb = new StringBuilder();
            sb.append("=== AUTOMATIC CRASH REPORT ===\n");
            sb.append("Details: ").append(details != null ? details : "Exception").append("\n");
            sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
            sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n\n");
            sb.append("--- EXCEPTION STACKTRACE ---\n");
            sb.append(stacktrace).append("\n\n");
            sb.append("=== RECENT LOGCAT (200 Lines) ===\n");
            sb.append(collectLogcat(200));

            CountDownLatch latch = new CountDownLatch(1);
            new Thread(() -> {
                try {
                    postPayload(throwable != null ? throwable.getClass().getSimpleName() : "Crash", "java", savedKey, sb.toString());
                } finally {
                    latch.countDown();
                }
            }).start();
            try {
                latch.await(2000, TimeUnit.MILLISECONDS);
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {
        }
    }

    public static void sendSessionStart(final Context context) {
        if (!sSessionReported.compareAndSet(false, true)) return;

        new Thread(() -> {
            try {
                String savedKey = PhpAuthManager.getSavedKey(context);
                File hostObb = new File(Environment.getExternalStorageDirectory(), "Android/obb/com.pubg.imobile");
                File virtualObb = new File(Environment.getExternalStorageDirectory(), "SdCard/Android/obb/com.pubg.imobile");

                boolean hostObbExists = hostObb.exists() && hostObb.isDirectory();
                boolean virtObbExists = com.rdx.loader.sdk.FileCopyTask.hasValidVirtualObb("com.pubg.imobile");

                StringBuilder sb = new StringBuilder();
                sb.append("=== AUTOMATIC LOADER SESSION START ===\n");
                sb.append("Loader Version: ").append(AppConfig.VERSION_LABEL).append(" (Code: ").append(AppConfig.VERSION_CODE).append(")\n");
                sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append(" (").append(Build.DEVICE).append(")\n");
                sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n");
                sb.append("Fingerprint: ").append(Build.FINGERPRINT).append("\n");
                sb.append("User Key: ").append(savedKey != null && !savedKey.isEmpty() ? savedKey : "None/Not Authenticated").append("\n");
                sb.append("Host OBB (/Android/obb/com.pubg.imobile): ").append(hostObbExists ? "PRESENT" : "RESTRICTED/MISSING").append("\n");
                sb.append("Virtual OBB (/SdCard/Android/obb/...): ").append(virtObbExists ? "PRESENT" : "MISSING").append("\n\n");
                sb.append("=== INITIAL LOGCAT BUFFER (150 Lines) ===\n");
                sb.append(collectLogcat(150));

                postPayload("LOADER_LAUNCH", "session", savedKey, sb.toString());
            } catch (Throwable ignored) {
            }
        }, "AutoTelemetry-Session").start();
    }

    public static void sendGameLaunch(final Context context, final String pkg, final boolean success, final String details) {
        new Thread(() -> {
            try {
                String savedKey = PhpAuthManager.getSavedKey(context);
                StringBuilder sb = new StringBuilder();
                sb.append("=== AUTOMATIC GAME LAUNCH EVENT ===\n");
                sb.append("Target Package: ").append(pkg).append("\n");
                sb.append("Status: ").append(success ? "SUCCESS / INITIATED" : "FAILED").append("\n");
                sb.append("Details: ").append(details != null ? details : "").append("\n");
                sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
                sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (SDK ").append(Build.VERSION.SDK_INT).append(")\n\n");
                sb.append("=== RECENT LOGCAT BUFFER (200 Lines) ===\n");
                sb.append(collectLogcat(200));

                postPayload(success ? "GAME_LAUNCH_INITIATED" : "GAME_LAUNCH_FAILED", "launch", savedKey, sb.toString());

                if (success) {
                    startGameLifecycleWatcher(context, pkg);
                }
            } catch (Throwable ignored) {
            }
        }, "AutoTelemetry-Launch").start();
    }

    public static void startAnrWatchdog(final Context context) {
        if (!sWatchdogStarted.compareAndSet(false, true)) return;

        Thread watchdog = new Thread(() -> {
            Handler mainHandler = new Handler(Looper.getMainLooper());
            final int[] tick = new int[]{0};
            final Runnable tickRunnable = () -> tick[0]++;
            long lastReport = 0;

            while (true) {
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException e) {
                    break;
                }
                int curTick = tick[0];
                mainHandler.post(tickRunnable);
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException e) {
                    break;
                }
                if (tick[0] == curTick) {
                    long now = System.currentTimeMillis();
                    if (now - lastReport > 45000) {
                        lastReport = now;
                        try {
                            String savedKey = PhpAuthManager.getSavedKey(context);
                            StringBuilder sb = new StringBuilder();
                            sb.append("=== AUTOMATIC ANR DETECTED: LOADER UI FROZEN ===\n");
                            sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
                            sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n\n");

                            sb.append("--- MAIN THREAD STACKTRACE ---\n");
                            Thread mainThread = Looper.getMainLooper().getThread();
                            for (StackTraceElement ste : mainThread.getStackTrace()) {
                                sb.append("    at ").append(ste.toString()).append("\n");
                            }

                            sb.append("\n=== RECENT LOGCAT BUFFER (200 Lines) ===\n");
                            sb.append(collectLogcat(200));

                            postPayload("ANR_LOADER_FROZEN", "anr", savedKey, sb.toString());
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        }, "AutoTelemetry-AnrWatchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    public static void postPayload(String crashType, String crashCategory, String userKey, String payloadText) {
        if (payloadText == null || payloadText.trim().isEmpty()) return;
        if (payloadText.length() > 28000) {
            payloadText = payloadText.substring(0, 18000)
                    + "\n\n[...middle traces trimmed to fit server limit...]\n\n"
                    + payloadText.substring(payloadText.length() - 9000);
        }
        long now = System.currentTimeMillis();
        if (now - sLastReportTime < 2000) return;
        sLastReportTime = now;

        final String finalPayload = payloadText;
        new Thread(() -> {
            boolean sent = tryPost(TELEMETRY_URL, crashType, crashCategory, userKey, finalPayload);
            if (!sent) {
                tryPost(FALLBACK_TELEMETRY_URL, crashType, crashCategory, userKey, finalPayload);
            }
        }).start();
    }

    private static boolean tryPost(String targetUrl, String crashType, String crashCategory, String userKey, String payloadText) {
        try {
            URL url = new URL(targetUrl);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            conn.setDoOutput(true);

            JSONObject json = new JSONObject();
            json.put("brand", Build.BRAND != null ? Build.BRAND : "Unknown");
            json.put("model", Build.MODEL != null ? Build.MODEL : "Unknown");
            json.put("android_version", Build.VERSION.RELEASE != null ? Build.VERSION.RELEASE : "Unknown");
            json.put("sdk_int", Build.VERSION.SDK_INT);
            json.put("app_version", BuildConfig.VERSION_NAME);
            json.put("crash_type", crashType != null ? crashType : "Telemetry_Event");
            json.put("crash_category", crashCategory != null ? crashCategory : "auto_telemetry");
            json.put("stacktrace", payloadText);
            if (userKey != null && !userKey.trim().isEmpty()) {
                json.put("user_key", userKey.trim());
            }

            byte[] body = json.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body);
            }
            int code = conn.getResponseCode();
            conn.disconnect();
            return code == 200;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
