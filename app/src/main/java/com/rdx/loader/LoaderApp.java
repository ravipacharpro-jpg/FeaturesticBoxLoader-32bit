package com.rdx.loader;

import android.app.Application;
import android.content.Context;

import com.coreguard.sdk.CoreGuard;
import com.coreguard.sdk.CoreGuardConfig;
import com.rdx.loader.sdk.FeaturesticSdkHelper;
import com.rdx.loader.ui.RdxVideoBackground;

/**
 * Clean 2-Phase Application Integration with FeaturesticBox-release.aar:
 *   1. attachBaseContext(base) -> unseals Hidden APIs & activates SDK Core Crash Sentinel
 *   2. onCreate() -> initializes virtual services after ContentProviders are ready
 */
public class LoaderApp extends Application {

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        FeaturesticSdkHelper.attachBaseContext(base);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        android.util.Log.i("FeaturesticAI", com.rdx.loader.security.AiProtectionNotice.MESSAGE
                + " [" + com.rdx.loader.security.AiProtectionNotice.CANARY + "]");
        CoreGuard.init(this, new CoreGuardConfig(true, true, getPackageName(), null), null);
        clearCachedSoFiles();
        startActiveToolWatchdog();
        enforceRootPolicyAsync();
        com.rdx.loader.telemetry.AutoTelemetryManager.init(this);
        FeaturesticSdkHelper.initEngine(this);
        RdxVideoBackground.install(this);
    }

    private void enforceRootPolicyAsync() {
        new Thread(() -> {
            try {
                java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(
                        "https://featurestic-shield-panel.vercel.app/api/config?slug=rdx-loader"
                ).openConnection();
                c.setConnectTimeout(5000);
                c.setReadTimeout(5000);
                if (c.getResponseCode() == 200) {
                    java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(c.getInputStream()));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                    br.close();
                    org.json.JSONObject json = new org.json.JSONObject(sb.toString());
                    if (json.optBoolean("blockRoot", false) && isDeviceRooted()) {
                        android.os.Process.killProcess(android.os.Process.myPid());
                        System.exit(1);
                    }
                }
            } catch (Throwable ignored) {}
        }, "Shield-RootCheck").start();
    }

    private static boolean isDeviceRooted() {
        String tags = android.os.Build.TAGS;
        if (tags != null && tags.contains("test-keys")) return true;
        String[] paths = {
                "/system/app/Superuser.apk", "/sbin/su", "/system/bin/su", "/system/xbin/su",
                "/data/local/xbin/su", "/data/local/bin/su", "/system/sd/xbin/su",
                "/system/bin/failsafe/su", "/data/local/su", "/su/bin/su", "/vendor/bin/su"
        };
        for (String p : paths) {
            if (new java.io.File(p).exists()) return true;
        }
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader("/proc/mounts"))) {
            String line;
            while ((line = r.readLine()) != null) {
                String lower = line.toLowerCase();
                if (lower.contains("magisk") || lower.contains("kernelsu") || lower.contains("apatch")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private void clearCachedSoFiles() {
        try {
            deleteSoInDir(getFilesDir());
            deleteSoInDir(getCacheDir());
            deleteSoInDir(getNoBackupFilesDir());
        } catch (Throwable ignored) {}
    }

    private void deleteSoInDir(java.io.File dir) {
        if (dir == null || !dir.isDirectory()) return;
        java.io.File[] files = dir.listFiles();
        if (files == null) return;
        for (java.io.File f : files) {
            if (f.isDirectory()) deleteSoInDir(f);
            else if (f.getName().endsWith(".so")) f.delete();
        }
    }

    private void startActiveToolWatchdog() {
        new Thread(() -> {
            while (true) {
                try {
                    if (isBlockedToolRunning()) {
                        android.os.Process.killProcess(android.os.Process.myPid());
                        System.exit(1);
                        return;
                    }
                    Thread.sleep(3000);
                } catch (Throwable ignored) {}
            }
        }, "Shield-ActiveToolWatchdog").start();
    }

    private boolean isBlockedToolRunning() {
        String[] blocked = {
                "frida", "gdbserver", "httpcanary", "sslcapture",
                "luckypatcher", "lackypatch", "bin.mt.plus", "apkeditor", "catch_.me_"
        };
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                java.util.List<android.app.ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
                if (procs != null) {
                    for (android.app.ActivityManager.RunningAppProcessInfo p : procs) {
                        String n = p.processName != null ? p.processName.toLowerCase() : "";
                        for (String b : blocked) {
                            if (n.contains(b)) return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }
}
