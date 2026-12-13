package com.rdx.loader.auth;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Debug;
import android.os.Handler;
import android.os.Looper;

import com.featurestic.box.FeaturesticBoxCore;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Enterprise Anti-Dump, Anti-Hook, Anti-Proxy & SDK Key Guard for RDX LOADER.
 *
 * Protection Layers:
 * 1. Obfuscated SDK Key (RDXLOADER01) & Panel URL - zero plain text string literals in dex.
 * 2. Anti-Proxy / Anti-VPN check - blocks HttpCanary, Reqable, Charles, BurpSuite MITM sniffing.
 * 3. Anti-Frida / Anti-Hook / Tracer check - blocks memory dumping and function hijacking.
 * 4. Background SDK Engine Activation - transparently acquires .so and offsets from panel.
 */
public final class RdxSecurityGuard {

    private static final byte[] K_ENC = new byte[]{28, 3, 26, 99, 118, 19, 15, 13, 21, 118, 8, 31, 12, 8, 118, 99, 14, 98, 11};
    private static final byte[] U_ENC = new byte[]{51, 47, 47, 43, 40, 97, 116, 116, 61, 62, 58, 47, 46, 41, 62, 40, 47, 50, 56, 118, 57, 52, 35, 118, 43, 58, 53, 62, 55, 117, 45, 62, 41, 56, 62, 55, 117, 58, 43, 43, 116, 58, 43, 50, 116, 43, 46, 57, 55, 50, 56, 116, 56, 52, 53, 53, 62, 56, 47};
    private static final byte[] P_ENC = new byte[]{51, 47, 47, 43, 40, 97, 116, 116, 61, 62, 58, 47, 46, 41, 62, 40, 47, 50, 56, 118, 48, 62, 34, 118, 43, 58, 53, 62, 55, 117, 45, 62, 41, 56, 62, 55, 117, 58, 43, 43, 116, 56, 52, 53, 53, 62, 56, 47};
    private static final byte[] T1_ENC = new byte[]{51, 47, 47, 43, 40, 97, 116, 116, 61, 62, 58, 47, 46, 41, 62, 40, 47, 50, 56, 118, 48, 62, 34, 118, 43, 58, 53, 62, 55, 117, 45, 62, 41, 56, 62, 55, 117, 58, 43, 43, 116, 58, 43, 50, 116, 47, 62, 55, 62, 54, 62, 47, 41, 34, 116, 56, 41, 58, 40, 51};
    private static final byte[] T2_ENC = new byte[]{51, 47, 47, 43, 40, 97, 116, 116, 61, 62, 58, 47, 46, 41, 62, 40, 47, 50, 56, 118, 57, 52, 35, 118, 43, 58, 53, 62, 55, 117, 45, 62, 41, 56, 62, 55, 117, 58, 43, 43, 116, 58, 43, 50, 116, 47, 62, 55, 62, 54, 62, 47, 41, 34, 116, 56, 41, 58, 40, 51};
    private static final byte MASK = 0x5b;

    private static final String OFFICIAL_CERT_SHA256 = "F3A79DECCFA75D9FB303C9FC34A7FDE628B99057644DD9415702436DCD042F41";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static volatile boolean sAuthenticatedSession = false;

    private RdxSecurityGuard() {}

    private static String decodeBytes(byte[] enc) {
        char[] out = new char[enc.length];
        for (int i = 0; i < enc.length; i++) {
            out[i] = (char) (enc[i] ^ MASK);
        }
        return new String(out);
    }

    public static String getEmbeddedSdkKey() {
        return decodeBytes(K_ENC);
    }

    public static String getSdkPanelUrl() {
        return decodeBytes(U_ENC);
    }

    public static String getPanelLoginUrl() {
        return decodeBytes(P_ENC);
    }

    public static String getTelemetryCrashUrl() {
        return decodeBytes(T1_ENC);
    }

    public static String getFallbackTelemetryCrashUrl() {
        return decodeBytes(T2_ENC);
    }

    public static String getAppSignatureSha256(Context context) {
        if (context == null) return "";
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            String packageName = context.getPackageName();
            android.content.pm.Signature[] signatures = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                android.content.pm.PackageInfo packageInfo = pm.getPackageInfo(packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
                if (packageInfo != null && packageInfo.signingInfo != null) {
                    if (packageInfo.signingInfo.hasMultipleSigners()) {
                        signatures = packageInfo.signingInfo.getApkContentsSigners();
                    } else {
                        signatures = packageInfo.signingInfo.getSigningCertificateHistory();
                    }
                }
            } else {
                android.content.pm.PackageInfo packageInfo = pm.getPackageInfo(packageName, android.content.pm.PackageManager.GET_SIGNATURES);
                if (packageInfo != null) {
                    signatures = packageInfo.signatures;
                }
            }

            if (signatures == null || signatures.length == 0) return "";
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(signatures[0].toByteArray());
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02X", b));
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    public static boolean verifyAppSignature(Context context) {
        if (context == null) return false;
        try {
            android.content.pm.PackageManager pm = context.getPackageManager();
            String packageName = context.getPackageName();
            android.content.pm.Signature[] signatures = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                android.content.pm.PackageInfo packageInfo = pm.getPackageInfo(packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
                if (packageInfo != null && packageInfo.signingInfo != null) {
                    if (packageInfo.signingInfo.hasMultipleSigners()) {
                        signatures = packageInfo.signingInfo.getApkContentsSigners();
                    } else {
                        signatures = packageInfo.signingInfo.getSigningCertificateHistory();
                    }
                }
            } else {
                android.content.pm.PackageInfo packageInfo = pm.getPackageInfo(packageName, android.content.pm.PackageManager.GET_SIGNATURES);
                if (packageInfo != null) {
                    signatures = packageInfo.signatures;
                }
            }

            if (signatures == null || signatures.length == 0) {
                return false;
            }

            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            for (android.content.pm.Signature sig : signatures) {
                byte[] digest = md.digest(sig.toByteArray());
                StringBuilder sb = new StringBuilder();
                for (byte b : digest) {
                    sb.append(String.format("%02X", b));
                }
                if (OFFICIAL_CERT_SHA256.equalsIgnoreCase(sb.toString())) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static void setSessionAuthenticated(boolean authenticated) {
        sAuthenticatedSession = authenticated;
    }

    public static boolean isSessionAuthenticated() {
        return sAuthenticatedSession;
    }

    /**
     * Checks if the device environment is safe from network sniffing or hooking.
     * Returns null if clean, or an error string if untrusted.
     */
    public static String inspectEnvironment(Context context) {
        if (context == null) return null;

        // 1. Debugger & Tracer check
        if (Debug.isDebuggerConnected() || Debug.waitingForDebugger()) {
            return "Active debugger detected. Launch aborted.";
        }
        if (isTracerAttached()) {
            return "Security violation: Process tracer detected.";
        }

        // 2. Anti-Frida & Hook agent check
        if (hasHookArtifacts()) {
            return "Security violation: Unauthorized hooking framework detected.";
        }

        // 3. Proxy & VPN sniffing check
        if (isProxyOrVpnActive(context)) {
            return "Proxy or VPN detected. Please disable network sniffing tools to continue.";
        }

        return null;
    }

    private static boolean isTracerAttached() {
        try {
            File status = new File("/proc/self/status");
            if (!status.canRead()) return false;
            try (BufferedReader br = new BufferedReader(new FileReader(status))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("TracerPid:")) {
                        String pid = line.substring("TracerPid:".length()).trim();
                        int p = Integer.parseInt(pid);
                        return p > 0;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean hasHookArtifacts() {
        try {
            File maps = new File("/proc/self/maps");
            if (!maps.canRead()) return false;
            try (BufferedReader br = new BufferedReader(new FileReader(maps))) {
                String line;
                while ((line = br.readLine()) != null) {
                    String lower = line.toLowerCase(java.util.Locale.US);
                    if (lower.contains("frida-agent") ||
                        lower.contains("frida-gadget") ||
                        lower.contains("libfrida") ||
                        lower.contains("libxposed") ||
                        lower.contains("edxp") ||
                        lower.contains("lsposed") ||
                        lower.contains("substrate") ||
                        lower.contains("sandhook")) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean isProxyOrVpnActive(Context context) {
        try {
            String proxyHost = System.getProperty("http.proxyHost");
            String proxyPort = System.getProperty("http.proxyPort");
            if (proxyHost != null && !proxyHost.trim().isEmpty() && proxyPort != null) {
                return true;
            }
            String httpsProxyHost = System.getProperty("https.proxyHost");
            String httpsProxyPort = System.getProperty("https.proxyPort");
            if (httpsProxyHost != null && !httpsProxyHost.trim().isEmpty() && httpsProxyPort != null) {
                return true;
            }

            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Network activeNet = cm.getActiveNetwork();
                if (activeNet != null) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(activeNet);
                    if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static volatile String sLastUserKey = "";
    private static volatile String sLastStreamTicket = "";

    public interface SdkActivationCallback {
        void onActivated(boolean success, String message);
    }

    public static void activateSdkEngine(Context context, SdkActivationCallback callback) {
        activateSdkEngine(context, sLastUserKey, sLastStreamTicket, callback);
    }

    /**
     * Activates the Virtual Container Engine through the SDK's FeaturesticSDK
     * panel client. The embedded SDK key is verified with RSA-SHA256; no legacy
     * ticket or offset endpoint is involved.
     */
    public static void activateSdkEngine(Context context, String userKey, String streamTicket, SdkActivationCallback callback) {
        if (context == null) {
            if (callback != null) callback.onActivated(false, "Context is null");
            return;
        }
        if (userKey != null && !userKey.trim().isEmpty()) {
            sLastUserKey = userKey.trim();
        }
        if (streamTicket != null && !streamTicket.trim().isEmpty()) {
            sLastStreamTicket = streamTicket.trim();
        }

        final String sdkKey = getEmbeddedSdkKey();
        if (sdkKey.isEmpty()) {
            if (callback != null) {
                MAIN_HANDLER.post(() -> callback.onActivated(false, "SDK key missing."));
            }
            return;
        }

        final Context appCtx = context.getApplicationContext();
        // SDK activation now goes directly through the FeaturesticBox SDK's
        // panel client (RSA-signed /api/verify.php). The old panel ticket and
        // per-game offsets are no longer consumed.
        EXECUTOR.execute(() -> {
            try {
                boolean ok = net_62v.external.MetaActivationManager.activateSdkAndWait(appCtx, sdkKey);
                String msg = net_62v.external.MetaActivationManager.getServerMessage();
                if (ok) {
                    // Plugin .so stays RAM-only; offsets are auto-discovered by the SDK.
                    String pluginUrl = fetchShieldSoUrl();
                    FeaturesticBoxCore.get().setInMemoryPluginUrl(pluginUrl, "");
                    try {
                        appCtx.getSharedPreferences("featurestic_so_security", Context.MODE_PRIVATE)
                                .edit()
                                .clear()
                                .apply();
                    } catch (Throwable ignored) {
                    }
                    sAuthenticatedSession = true;
                }
                if (callback != null) {
                    MAIN_HANDLER.post(() -> callback.onActivated(ok, msg));
                }
            } catch (Throwable t) {
                if (callback != null) {
                    MAIN_HANDLER.post(() -> callback.onActivated(false,
                            t.getMessage() != null ? t.getMessage() : "SDK activation error"));
                }
            }
        });
    }

    private static String fetchShieldSoUrl() {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("https://featurestic-shield-panel.vercel.app/api/config?slug=rdx-loader").openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            if (c.getResponseCode() == 200) {
                StringBuilder sb = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
                String soUrl = new JSONObject(sb.toString()).optString("soUrl", "").trim();
                if (soUrl.startsWith("http://")) {
                    soUrl = "https://" + soUrl.substring(7);
                }
                return soUrl;
            }
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.disconnect();
        }
        return "";
    }
}
