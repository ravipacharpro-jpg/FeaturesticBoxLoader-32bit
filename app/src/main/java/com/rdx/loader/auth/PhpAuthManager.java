package com.rdx.loader.auth;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import com.rdx.loader.AppConfig;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Universal & Zoro/Box PHP Panel Authenticator:
 * Sends POST game=PUBG&user_key=<key>&serial=<uuid>
 * Parses JSON responses:
 *   - {"status": true, "data": {"token": "...", "rng": ..., "EXP": "2026-12-31"}}
 *   - {"status": false, "reason": "..."}
 */
public class PhpAuthManager {

    private static final String PREF_NAME = "featurestic_apple_auth";
    private static final String KEY_SAVED_LICENSE = "saved_license_key";
    private static final String KEY_SAVED_EXPIRY = "saved_expiry";
    private static final String KEY_SAVED_EXP_TIMESTAMP = "saved_exp_timestamp";
    private static final String KEY_REMEMBER = "remember_key";
    private static final String KEY_FALLBACK_HWID = "fallback_hwid";

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public interface AuthCallback {
        void onSuccess(String licenseKey, String expiryText, String serverMessage);
        void onError(String errorMessage);
    }

    private static String normalizeUrl(String rawUrl) {
        if (rawUrl == null) return "";
        String u = rawUrl.trim();
        if (u.regionMatches(true, 0, "https://", 0, 8)) {
            u = "https://" + u.substring(8);
        } else if (u.regionMatches(true, 0, "http://", 0, 7)) {
            u = "http://" + u.substring(7);
        } else if (!u.contains("://") && !u.isEmpty()) {
            u = "https://" + u;
        }
        if (u.startsWith("https://github.com/") && u.contains("/blob/")) {
            u = u.replace("https://github.com/", "https://raw.githubusercontent.com/")
                 .replaceFirst("/blob/", "/");
        }
        return u;
    }

    public static void verifyKey(final Context context, final String rawKey, final AuthCallback callback) {
        final String key = rawKey != null ? rawKey.trim() : "";
        if (key.isEmpty()) {
            postError(callback, "Please enter a valid license key");
            return;
        }

        String envError = RdxSecurityGuard.inspectEnvironment(context);
        if (envError != null) {
            postError(callback, envError);
            return;
        }

        EXECUTOR.execute(() -> {
            HttpURLConnection conn = null;
            try {
                String panelBase = normalizeUrl(AppConfig.PHP_LOGIN_URL);
                if (panelBase.isEmpty()) {
                    panelBase = com.rdx.loader.auth.RdxSecurityGuard.getPanelLoginUrl();
                }
                while (panelBase.endsWith("/")) {
                    panelBase = panelBase.substring(0, panelBase.length() - 1);
                }

                String serial = getDeviceHwid(context);
                String appSig = com.rdx.loader.auth.RdxSecurityGuard.getAppSignatureSha256(context);
                boolean hasFiles = com.rdx.loader.sdk.FeaturesticSdkHelper.hasAllFilesPermission(context);
                boolean hasOverlay = com.rdx.loader.sdk.FeaturesticSdkHelper.hasOverlayPermission(context);

                // Runtime integrity proof (nonce + DEX/.so hashes + hook flags)
                String nonce = fetchIntegrityNonce(panelBase);
                com.rdx.loader.security.IntegrityAttestation.Proof proof =
                        com.rdx.loader.security.IntegrityAttestation.build(context, nonce, AppConfig.VERSION_LABEL);

                String body = "game=PUBG"
                        + "&user_key=" + URLEncoder.encode(key, "UTF-8")
                        + "&serial=" + URLEncoder.encode(serial, "UTF-8")
                        + "&app_sig=" + URLEncoder.encode(appSig, "UTF-8")
                        + "&perm_files=" + (hasFiles ? "1" : "0")
                        + "&perm_overlay=" + (hasOverlay ? "1" : "0")
                        + "&slug=" + URLEncoder.encode(AppConfig.LOADER_WORKSPACE_SLUG, "UTF-8")
                        + "&integrity_nonce=" + URLEncoder.encode(nonce, "UTF-8")
                        + "&dex_sha256=" + URLEncoder.encode(proof.dexSha256, "UTF-8")
                        + "&native_sha256=" + URLEncoder.encode(proof.nativeSha256, "UTF-8")
                        + "&hook_flags=" + URLEncoder.encode(proof.hookFlags, "UTF-8")
                        + "&app_version=" + URLEncoder.encode(proof.version, "UTF-8");

                URL url = new URL(panelBase);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                conn.setRequestProperty("Accept", "application/json");
                conn.setRequestProperty("X-App-Signature", appSig);
                conn.setRequestProperty("X-Perm-Files", hasFiles ? "1" : "0");
                conn.setRequestProperty("X-Perm-Overlay", hasOverlay ? "1" : "0");
                conn.setRequestProperty("X-Integrity-Nonce", nonce);
                conn.setRequestProperty("X-Dex-Sha256", proof.dexSha256);
                conn.setRequestProperty("X-Native-Sha256", proof.nativeSha256);
                conn.setRequestProperty("X-Hook-Flags", proof.hookFlags);
                conn.setRequestProperty("X-App-Version", proof.version);

                byte[] payload = body.getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload);
                }

                int code = conn.getResponseCode();
                InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
                StringBuilder sb = new StringBuilder();
                if (is != null) {
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                }

                JSONObject json = new JSONObject(sb.toString());
                boolean ok = json.optBoolean("status", false);
                if (!ok) {
                    boolean isBanned = json.optBoolean("is_banned", false);
                    int alertTimer = json.optInt("alert_timer_minutes", 60);
                    String customAudio = json.optString("custom_audio_url", "");
                    String reason = json.optString("reason", "");
                    String msg = json.optString("message", "");
                    String err = !msg.isEmpty() ? msg : (!reason.isEmpty() ? reason : "Key rejected by server");
                    if (isBanned || "DEVICE_BANNED".equalsIgnoreCase(reason) || err.toLowerCase().contains("banned")) {
                        com.rdx.loader.ui.EmergencyLockoutActivity.startLockout(context, err, alertTimer, customAudio);
                    }
                    postError(callback, err);
                    return;
                }

                JSONObject data = json.optJSONObject("data");
                final String expiry = data != null ? data.optString("exp", "Active") : "Active";
                final String msg = data != null ? data.optString("message", "Authenticated") : "Authenticated";
                final long expTimestamp = data != null ? data.optLong("exp_timestamp", 0L) : 0L;

                // Save dynamic broadcast from panel
                if (data != null) {
                    JSONObject bcast = data.optJSONObject("broadcast");
                    if (bcast != null) {
                        saveBroadcast(context, bcast.optInt("id", 0), bcast.optString("title", ""), bcast.optString("message", ""));
                    } else {
                        String ann = data.optString("announcement", "");
                        if (!ann.isEmpty()) {
                            saveBroadcast(context, 0, "System Broadcast", ann);
                        }
                    }

                    // Save dynamic auto-update info from panel
                    JSONObject updateObj = data.optJSONObject("update");
                    if (updateObj != null) {
                        saveUpdateInfo(context, updateObj.optString("version", ""), updateObj.optString("download_url", ""), updateObj.optBoolean("force_update", false));
                    }
                }

                final String streamTicket = data != null ? data.optString("stream_ticket", "") : "";
                saveSession(context, key, expiry, expTimestamp, true);
                syncLicenseFileForPlugin(key);
                RdxSecurityGuard.setSessionAuthenticated(true);

                // Background activation of Virtual Container SDK engine bound strictly to Key Panel session ticket
                RdxSecurityGuard.activateSdkEngine(context, key, streamTicket, (sdkOk, sdkMsg) -> {
                });

                MAIN_HANDLER.post(() -> callback.onSuccess(key, expiry, msg));
            } catch (Throwable t) {
                postError(callback, "Server verification failed: " + (t.getMessage() != null ? t.getMessage() : "Network error"));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private static String fetchIntegrityNonce(String panelBase) {
        HttpURLConnection c = null;
        try {
            URL u = new URL(panelBase + "/api/public/integrity-challenge");
            c = (HttpURLConnection) u.openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(6000);
            c.setReadTimeout(6000);
            if (c.getResponseCode() == 200) {
                java.io.InputStream is = c.getInputStream();
                java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(is, StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
                br.close();
                org.json.JSONObject o = new org.json.JSONObject(sb.toString());
                return o.optString("nonce", "");
            }
        } catch (Throwable ignored) {}
        finally { if (c != null) c.disconnect(); }
        return "";
    }

    private static void postError(final AuthCallback callback, final String msg) {
        MAIN_HANDLER.post(new Runnable() {
            @Override
            public void run() {
                callback.onError(msg);
            }
        });
    }

    /**
     * Computes the exact UUID serial expected by Zoro / Box PHP Panels (Login.h):
     * UUID.nameUUIDFromBytes((userKey + androidId + Build.MODEL + Build.BRAND).getBytes())
     */
    public static String computePanelSerialUuid(Context context, String userKey) {
        return getDeviceHwid(context);
    }

    public static String getDeviceHwid(Context context) {
        if (context == null) return "UNKNOWN_DEVICE";
        StringBuilder seed = new StringBuilder();
        // 1. Widevine DRM Hardware Device ID (Hardware-fused, survives resets & blocks VMOS)
        try {
            java.util.UUID widevineUuid = new java.util.UUID(-0x1210745686295333L, 0x0236487f46da1a34L);
            android.media.MediaDrm mediaDrm = new android.media.MediaDrm(widevineUuid);
            byte[] drmBytes = mediaDrm.getPropertyByteArray(android.media.MediaDrm.PROPERTY_DEVICE_UNIQUE_ID);
            mediaDrm.close();
            if (drmBytes != null && drmBytes.length > 0) {
                for (byte b : drmBytes) {
                    seed.append(String.format("%02x", b));
                }
            }
        } catch (Throwable ignored) {}

        // 2. Hardware attributes & Android ID
        try {
            String androidId = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ANDROID_ID);
            if (androidId != null) seed.append(androidId);
        } catch (Throwable ignored) {}

        seed.append(Build.BOARD).append(Build.HARDWARE).append(Build.MODEL).append(Build.BRAND);
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(seed.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hwidHex = new StringBuilder();
            for (byte b : hash) {
                hwidHex.append(String.format("%02X", b));
            }
            return hwidHex.substring(0, 32);
        } catch (Throwable t) {
            SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            String id = sp.getString(KEY_FALLBACK_HWID, null);
            if (id == null) {
                id = UUID.randomUUID().toString().toUpperCase();
                sp.edit().putString(KEY_FALLBACK_HWID, id).apply();
            }
            return id;
        }
    }

    public static void saveSession(Context context, String key, String expiry, boolean remember) {
        saveSession(context, key, expiry, 0L, remember);
    }

    public static void saveSession(Context context, String key, String expiry, long expTimestamp, boolean remember) {
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        sp.edit()
                .putString(KEY_SAVED_LICENSE, key)
                .putString(KEY_SAVED_EXPIRY, expiry)
                .putLong(KEY_SAVED_EXP_TIMESTAMP, expTimestamp)
                .putBoolean(KEY_REMEMBER, remember)
                .apply();
        syncLicenseFileForPlugin(key);
    }

    public static long getSavedExpiryTimestamp(Context context) {
        if (context == null) return 0L;
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return sp.getLong(KEY_SAVED_EXP_TIMESTAMP, 0L);
    }

    public static void syncLicenseFileForPlugin(String key) {
        if (key == null || key.trim().isEmpty()) return;
        String cleanKey = key.trim();
        String[] pkgs = new String[]{
                AppConfig.PKG_BGMI,
                AppConfig.PKG_GLOBAL,
                AppConfig.PKG_KR,
                AppConfig.PKG_VN,
                AppConfig.PKG_TW
        };
        String[] bases = new String[]{
                "/storage/emulated/0/SdCard/Android/obb",
                "/storage/emulated/0/Android/obb"
        };
        for (String base : bases) {
            for (String pkg : pkgs) {
                try {
                    java.io.File dir = new java.io.File(base, pkg);
                    if (!dir.exists()) dir.mkdirs();
                    if (dir.isDirectory()) {
                        String[] licNames = new String[]{"key.lic", "teamdark.lic", "license.lic", "user.lic"};
                        for (String licName : licNames) {
                            java.io.File lic = new java.io.File(dir, licName);
                            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(lic)) {
                                fos.write(cleanKey.getBytes(StandardCharsets.UTF_8));
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static String getSavedKey(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return sp.getString(KEY_SAVED_LICENSE, "");
    }

    public static String getSavedExpiry(Context context) {
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return sp.getString(KEY_SAVED_EXPIRY, "Active Session");
    }

    public static void clearSession(Context context) {
        if (context != null) {
            SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            sp.edit().remove(KEY_SAVED_LICENSE).remove(KEY_SAVED_EXPIRY).apply();
        }
        wipeLicenseFilesForPlugin();
    }

    public static void wipeLicenseFilesForPlugin() {
        String[] pkgs = new String[]{
                AppConfig.PKG_BGMI,
                AppConfig.PKG_GLOBAL,
                AppConfig.PKG_KR,
                AppConfig.PKG_VN,
                AppConfig.PKG_TW
        };
        String[] bases = new String[]{
                "/storage/emulated/0/SdCard/Android/obb",
                "/storage/emulated/0/Sdcard/Android/obb",
                "/storage/emulated/0/Android/obb"
        };
        for (String base : bases) {
            for (String pkg : pkgs) {
                try {
                    java.io.File dir = new java.io.File(base, pkg);
                    if (dir.isDirectory()) {
                        String[] licNames = new String[]{"key.lic", "teamdark.lic", "license.lic", "user.lic"};
                        for (String licName : licNames) {
                            java.io.File lic = new java.io.File(dir, licName);
                            if (lic.exists()) lic.delete();
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static void saveBroadcast(Context context, int id, String title, String message) {
        if (context == null) return;
        if ((title == null || title.trim().isEmpty()) && (message == null || message.trim().isEmpty())) return;
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        int readId = sp.getInt("broadcast_read_id", -1);
        boolean isUnread = (id != 0 && id != readId);
        if (id == 0 && !title.equals(sp.getString("broadcast_title", ""))) {
            isUnread = true;
        }
        sp.edit()
                .putInt("broadcast_id", id)
                .putString("broadcast_title", title != null ? title : "")
                .putString("broadcast_message", message != null ? message : "")
                .putBoolean("broadcast_has_unread", isUnread)
                .apply();
    }

    public static String getBroadcastTitle(Context context) {
        if (context == null) return "";
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return sp.getString("broadcast_title", "");
    }

    public static String getBroadcastMessage(Context context) {
        if (context == null) return "";
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return sp.getString("broadcast_message", "");
    }

    public static boolean hasUnreadBroadcast(Context context) {
        if (context == null) return false;
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return sp.getBoolean("broadcast_has_unread", false);
    }

    public static void markBroadcastRead(Context context) {
        if (context == null) return;
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        int id = sp.getInt("broadcast_id", 0);
        sp.edit()
                .putInt("broadcast_read_id", id)
                .putBoolean("broadcast_has_unread", false)
                .apply();
    }

    public static void saveUpdateInfo(Context context, String version, String downloadUrl, boolean force) {
        if (context == null) return;
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        sp.edit()
                .putString("update_version", version != null ? version : "")
                .putString("update_url", downloadUrl != null ? downloadUrl : "")
                .putBoolean("update_force", force)
                .apply();
    }

    public static String getUpdateUrl(Context context) {
        if (context == null) return "";
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return sp.getString("update_url", "");
    }

    public static String getUpdateVersion(Context context) {
        if (context == null) return "";
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return sp.getString("update_version", "");
    }

    public static boolean isForceUpdate(Context context) {
        if (context == null) return false;
        SharedPreferences sp = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return sp.getBoolean("update_force", false);
    }
}
