package com.rdx.loader.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.featurestic.box.FeaturesticBoxCore;
import com.featurestic.box.FeaturesticCloudPluginLoader;
import com.featurestic.box.entity.pm.InstallResult;
import com.rdx.loader.R;
import com.rdx.loader.sdk.FeaturesticSdkHelper;
import com.rdx.loader.sdk.FileCopyTask;
import com.rdx.loader.sdk.LocalSoRamServer;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class TrialMainActivity extends Activity {

    private static final int REQ_PICK_SO = 4001;
    private static final int REQ_SAF_OBB_TREE = 4002;
    private static final int REQ_SAF_OBB_FILE = 4003;
    private static final int REQ_PICK_GAME_APK = 4004;
    private static final String TARGET_PKG = "com.pubg.imobile";
    private static final String SHIELD_CONFIG_URL = "https://featurestic-shield-panel.vercel.app/api/config?slug=featurestic-box-loader";

    private TextView tvApkStatus;
    private TextView btnImportApk;
    private TextView tvSoStatus;
    private TextView tvObbStatus;
    private TextView btnImportObb;
    private TextView btnClearSo;
    private TextView btnUploadSo;
    private TextView btnClearLogins;
    private TextView btnStartGame;
    private ProgressBar progressBar;

    private volatile String mRamSoUrl = "";
    private boolean pendingLaunchAfterSafObb = false;
    private boolean isCopyingObb = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        getWindow().setStatusBarColor(Color.TRANSPARENT);

        buildAppleUi();
        fetchShieldSdkConfig();
        restoreSavedSo();
        refreshApkStatus();
        refreshObbStatus();
    }

    private void buildAppleUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable rootBg = new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#0A1628"), Color.parseColor("#000000"), Color.parseColor("#000000")});
        root.setBackground(rootBg);
        root.setPadding(dp(20), dp(50), dp(20), dp(26));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout topCol = new LinearLayout(this);
        topCol.setOrientation(LinearLayout.VERTICAL);
        topCol.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.app_logo);
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        logo.setClipToOutline(true);
        logo.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(24));
            }
        });
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(86), dp(86));
        logoLp.bottomMargin = dp(14);
        logo.setLayoutParams(logoLp);
        topCol.addView(logo);

        TextView title = new TextView(this);
        title.setText("FeaturesticBoxLoader 32-Bit");
        title.setTextColor(Color.WHITE);
        title.setTextSize(25);
        title.setLetterSpacing(-0.02f);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setGravity(Gravity.CENTER);
        topCol.addView(title);

        TextView sub = new TextView(this);
        sub.setText("FeaturesticBox  |  32-Bit ARMv7 (Phone & PC)");
        sub.setTextColor(Color.parseColor("#38BDF8"));
        sub.setTextSize(13);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4);
        subLp.bottomMargin = dp(18);
        sub.setLayoutParams(subLp);
        topCol.addView(sub);

        // Prominent Join Channel Card
        LinearLayout channelCard = makeGlassCard("#0F233D", "#1D4ED8");
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chLp.bottomMargin = dp(14);
        channelCard.setLayoutParams(chLp);
        channelCard.setOnClickListener(v -> openUrl("https://t.me/FeaturesticLeaks"));

        TextView chTitle = new TextView(this);
        chTitle.setText("Join Channel  -  @FeaturesticLeaks");
        chTitle.setTextColor(Color.parseColor("#60A5FA"));
        chTitle.setTextSize(16);
        chTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        channelCard.addView(chTitle);

        TextView chDesc = new TextView(this);
        chDesc.setText("Open-source loaders, SDKs, mod-making resources, and latest updates are shared in our channel.");
        chDesc.setTextColor(Color.parseColor("#CBD5E1"));
        chDesc.setTextSize(12);
        chDesc.setPadding(0, dp(5), 0, dp(10));
        channelCard.addView(chDesc);

        TextView chBtn = makeAppleButton("Join Telegram Channel", "#0A84FF", "#FFFFFF",
                () -> openUrl("https://t.me/FeaturesticLeaks"));
        chBtn.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(42)));
        channelCard.addView(chBtn);
        topCol.addView(channelCard);

        // Colorful Status Card (32-bit Game APK + Game OBB + Plugin .so with Apple X button)
        LinearLayout statusCard = makeGlassCard("#141923", "#263142");

        LinearLayout apkRow = new LinearLayout(this);
        apkRow.setOrientation(LinearLayout.HORIZONTAL);
        apkRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView apkLabel = makeLabel("32-Bit Game", "#34D399");
        tvApkStatus = makeBadge("Checking...", "#0C2D48", "#38BDF8");
        btnImportApk = makeBadge("Import APK", "#143322", "#34D399");
        LinearLayout.LayoutParams apkImpLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        apkImpLp.leftMargin = dp(8);
        btnImportApk.setLayoutParams(apkImpLp);
        btnImportApk.setOnClickListener(v -> {
            if (!isCopyingObb) {
                pendingLaunchAfterSafObb = false;
                show32BitApkChooser();
            }
        });
        apkRow.addView(apkLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        apkRow.addView(tvApkStatus);
        apkRow.addView(btnImportApk);
        statusCard.addView(apkRow);

        statusCard.addView(makeDivider());

        LinearLayout obbRow = new LinearLayout(this);
        obbRow.setOrientation(LinearLayout.HORIZONTAL);
        obbRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView obbLabel = makeLabel("Game OBB", "#38BDF8");
        tvObbStatus = makeBadge("Checking...", "#0C2D48", "#38BDF8");
        btnImportObb = makeBadge("Import", "#1C2E4A", "#38BDF8");
        LinearLayout.LayoutParams impLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        impLp.leftMargin = dp(8);
        btnImportObb.setLayoutParams(impLp);
        btnImportObb.setOnClickListener(v -> {
            if (!isCopyingObb) {
                pendingLaunchAfterSafObb = false;
                showObbImportChooser();
            }
        });
        obbRow.addView(obbLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        obbRow.addView(tvObbStatus);
        obbRow.addView(btnImportObb);
        statusCard.addView(obbRow);

        statusCard.addView(makeDivider());

        LinearLayout soRow = new LinearLayout(this);
        soRow.setOrientation(LinearLayout.HORIZONTAL);
        soRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView soLabel = makeLabel("Plugin .so", "#A78BFA");
        tvSoStatus = makeBadge("None (Optional)", "#1E293B", "#94A3B8");
        btnClearSo = makeCrossButton();
        btnClearSo.setVisibility(View.GONE);
        soRow.addView(soLabel, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        soRow.addView(tvSoStatus);
        soRow.addView(btnClearSo);
        statusCard.addView(soRow);

        topCol.addView(statusCard);

        // About SDK & Buy SDK Card
        LinearLayout sdkCard = makeGlassCard("#111827", "#1F2937");
        LinearLayout.LayoutParams sdkLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sdkLp.topMargin = dp(14);
        sdkCard.setLayoutParams(sdkLp);

        TextView sdkTitle = new TextView(this);
        sdkTitle.setText("About FeaturesticBox SDK");
        sdkTitle.setTextColor(Color.WHITE);
        sdkTitle.setTextSize(15);
        sdkTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        sdkCard.addView(sdkTitle);

        TextView sdkDesc = new TextView(this);
        sdkDesc.setText("High-compatibility Android 10-16 virtual container with RAM-only .so loading, auto OBB sync, and CoreGuard anti-tamper protection.");
        sdkDesc.setTextColor(Color.parseColor("#9CA3AF"));
        sdkDesc.setTextSize(12);
        sdkDesc.setPadding(0, dp(6), 0, dp(12));
        sdkCard.addView(sdkDesc);

        TextView btnBuy = makeAppleButton("Buy SDK  -  @FeaturesticOwner", "#1C2E4A", "#38BDF8",
                () -> openUrl("https://t.me/FeaturesticOwner"));
        btnBuy.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));
        sdkCard.addView(btnBuy);
        topCol.addView(sdkCard);

        scroll.addView(topCol);
        root.addView(scroll);

        // Bottom Apple Frosted Action Dock
        LinearLayout bottomDock = makeGlassCard("#161618", "#2C2C2E");
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(12);
        bottomDock.setLayoutParams(bLp);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(4));
        pLp.bottomMargin = dp(10);
        progressBar.setLayoutParams(pLp);
        bottomDock.addView(progressBar);

        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        uLp.bottomMargin = dp(8);
        actionRow.setLayoutParams(uLp);

        btnUploadSo = makeAppleButton("Upload .so", "#2C2C2E", "#38BDF8", () -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*");
            startActivityForResult(pick, REQ_PICK_SO);
        });
        LinearLayout.LayoutParams upLp = new LinearLayout.LayoutParams(0, dp(50), 1f);
        upLp.rightMargin = dp(6);
        btnUploadSo.setLayoutParams(upLp);

        btnClearLogins = makeAppleButton("Clear Logins Only", "#3A1C1E", "#FF6B6B", this::onClearLoginsClicked);
        LinearLayout.LayoutParams clLp = new LinearLayout.LayoutParams(0, dp(50), 1f);
        clLp.leftMargin = dp(6);
        btnClearLogins.setLayoutParams(clLp);

        actionRow.addView(btnUploadSo);
        actionRow.addView(btnClearLogins);
        bottomDock.addView(actionRow);

        btnStartGame = makeAppleButton("Start Game", "#0A84FF", "#FFFFFF", this::onStartGameClicked);
        btnStartGame.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));
        bottomDock.addView(btnStartGame);

        root.addView(bottomDock);
        setContentView(root);
    }

    private void restoreSavedSo() {
        new Thread(() -> {
            String ramUrl = LocalSoRamServer.restoreSaved(this);
            if (!ramUrl.isEmpty()) {
                mRamSoUrl = ramUrl;
                String name = LocalSoRamServer.getLoadedName();
                float mb = LocalSoRamServer.getLoadedSize() / (1024f * 1024f);
                applyBoxPlugin(ramUrl);
                runOnUiThread(() -> showLoadedSoUi(name, mb));
            }
        }).start();
    }

    private void applyBoxPlugin(String ramUrl) {
        try {
            String clean = ramUrl != null ? ramUrl.trim() : "";
            FeaturesticBoxCore.get().setInMemoryPluginUrl(clean, "");
            FeaturesticBoxCore.get().setCloudPluginUrl(clean);
            if (clean.isEmpty()) {
                java.io.File stale = FeaturesticCloudPluginLoader.getInstalledPluginFile(this);
                if (stale != null && stale.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    stale.delete();
                }
            }
        } catch (Throwable ignored) {}
    }

    private void showLoadedSoUi(String name, float mb) {
        tvSoStatus.setText(String.format("%s (%.2f MB)", name, mb));
        styleBadge(tvSoStatus, "#143322", "#30D158");
        btnClearSo.setVisibility(View.VISIBLE);
        btnUploadSo.setText("Change .so");
    }

    private void clearSavedSo() {
        LocalSoRamServer.clearSaved(this);
        mRamSoUrl = "";
        applyBoxPlugin("");
        tvSoStatus.setText("None (Optional)");
        styleBadge(tvSoStatus, "#1E293B", "#94A3B8");
        btnClearSo.setVisibility(View.GONE);
        btnUploadSo.setText("Upload .so");
        Toast.makeText(this, "Plugin .so removed (no-plugin launch ready)", Toast.LENGTH_SHORT).show();
    }

    private void onClearLoginsClicked() {
        if (isCopyingObb) return;
        setObbLoadingUi(true, "Clearing Logins...", true, 0);
        new Thread(() -> {
            boolean ok = false;
            try {
                FeaturesticBoxCore.get().ensureInitialized(getApplicationContext());
                ok = FeaturesticBoxCore.get().resetGuestAccountKeepResources(TARGET_PKG, 0, false);
                FeaturesticBoxCore.get().clearWebLoginSessions(TARGET_PKG, 0);
            } catch (Throwable ignored) {}
            final boolean finalOk = ok;
            runOnUiThread(() -> {
                setObbLoadingUi(false, "Start Game", true, 0);
                Toast.makeText(this,
                        finalOk ? "Logins cleared (OBB & Paks kept)" : "Login cleanup attempted (restart if needed)",
                        Toast.LENGTH_SHORT).show();
            });
        }, "Featurestic-Clear-Logins").start();
    }

    private void fetchShieldSdkConfig() {
        new Thread(() -> {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(SHIELD_CONFIG_URL).openConnection();
                c.setConnectTimeout(6000);
                c.setReadTimeout(6000);
                if (c.getResponseCode() == 200) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                    }
                }
            } catch (Throwable ignored) {}
        }).start();
    }

    private void refreshApkStatus() {
        new Thread(() -> {
            boolean installed = false;
            try {
                FeaturesticBoxCore.get().ensureInitialized(getApplicationContext());
                installed = FeaturesticBoxCore.get().isInstalled(TARGET_PKG, 0);
            } catch (Throwable ignored) {}
            final boolean isInst = installed;
            runOnUiThread(() -> {
                if (isInst) {
                    tvApkStatus.setText("32-Bit Ready");
                    styleBadge(tvApkStatus, "#143322", "#30D158");
                } else {
                    tvApkStatus.setText("APK Needed");
                    styleBadge(tvApkStatus, "#2D2114", "#FBBF24");
                }
            });
        }, "Featurestic-CheckApk").start();
    }

    private void refreshObbStatus() {
        boolean hasPerm = FileCopyTask.hasAllFilesPermission(this);
        boolean obbReady = FileCopyTask.hasValidVirtualObb(TARGET_PKG);
        if (!hasPerm) {
            tvObbStatus.setText("Permission Needed");
            styleBadge(tvObbStatus, "#2D2114", "#FBBF24");
        } else if (obbReady) {
            tvObbStatus.setText("OBB Ready");
            styleBadge(tvObbStatus, "#143322", "#30D158");
        } else {
            tvObbStatus.setText("OBB Sync Needed");
            styleBadge(tvObbStatus, "#2D2114", "#FBBF24");
        }
    }

    private void onStartGameClicked() {
        if (isCopyingObb) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }

        boolean apkReady = false;
        try {
            FeaturesticBoxCore.get().ensureInitialized(getApplicationContext());
            apkReady = FeaturesticBoxCore.get().isInstalled(TARGET_PKG, 0);
        } catch (Throwable ignored) {}

        if (apkReady && FileCopyTask.hasValidVirtualObb(TARGET_PKG)) {
            launchPreparedGame();
            return;
        }

        setObbLoadingUi(true, "Preparing 32-Bit Game...", true, 0);
        FileCopyTask task = new FileCopyTask(this);
        task.installOrFixPkg(TARGET_PKG, (percent, copiedBytes, totalBytes, fileName) -> {
            long copiedMb = copiedBytes / (1024L * 1024L);
            long totalMb = Math.max(1L, totalBytes / (1024L * 1024L));
            runOnUiThread(() -> setObbLoadingUi(
                    true,
                    "Syncing OBB (" + percent + "%) - " + copiedMb + "/" + totalMb + " MB",
                    false,
                    percent));
        }, (success, message) -> {
            runOnUiThread(() -> {
                setObbLoadingUi(false, "Start Game", true, 0);
                refreshApkStatus();
                refreshObbStatus();
                if (success && FeaturesticBoxCore.get().isInstalled(TARGET_PKG, 0)
                        && FileCopyTask.hasValidVirtualObb(TARGET_PKG)) {
                    launchPreparedGame();
                } else if (!FeaturesticBoxCore.get().isInstalled(TARGET_PKG, 0)) {
                    Toast.makeText(this,
                            message != null && !message.isEmpty() ? message : "Install 32-bit BGMI APK / XAPK",
                            Toast.LENGTH_LONG).show();
                    pendingLaunchAfterSafObb = true;
                    show32BitApkChooser();
                } else {
                    pendingLaunchAfterSafObb = true;
                    showObbImportChooser();
                }
            });
        });
    }

    private void launchPreparedGame() {
        setObbLoadingUi(true, "Launching Game...", true, 0);
        new Thread(() -> {
            try {
                applyBoxPlugin(mRamSoUrl);
                runOnUiThread(() -> {
                    setObbLoadingUi(false, "Start Game", true, 0);
                    FeaturesticSdkHelper.launchVirtualGame(this, TARGET_PKG, null);
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    setObbLoadingUi(false, "Start Game", true, 0);
                    Toast.makeText(this, "Launch failed: " + t.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }, "Featurestic-Trial-Launch").start();
    }

    private void setObbLoadingUi(boolean loading, String buttonText, boolean indeterminate, int progressPct) {
        isCopyingObb = loading;
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        progressBar.setIndeterminate(indeterminate);
        if (!indeterminate) {
            progressBar.setMax(100);
            progressBar.setProgress(Math.max(0, Math.min(100, progressPct)));
        }
        btnStartGame.setEnabled(!loading);
        btnStartGame.setText(buttonText);
    }

    private void show32BitApkChooser() {
        if (isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle("Install 32-Bit BGMI (armeabi-v7a)")
                .setMessage("Select a 32-bit BGMI .apk / .xapk / .apks / .zip file from storage, or paste a direct GitHub Release / CDN URL to download & install inside the 32-bit container.")
                .setPositiveButton("Pick APK / XAPK", (d, w) -> {
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    pick.addCategory(Intent.CATEGORY_OPENABLE);
                    pick.setType("*/*");
                    startActivityForResult(pick, REQ_PICK_GAME_APK);
                })
                .setNeutralButton("GitHub / Direct URL", (d, w) -> showApkUrlDialog())
                .setNegativeButton("Cancel", (d, w) -> pendingLaunchAfterSafObb = false)
                .show();
    }

    private void showApkUrlDialog() {
        if (isFinishing()) return;
        final EditText input = new EditText(this);
        input.setHint("https://github.com/.../bgmi-32bit.apk");
        input.setSingleLine(true);
        new AlertDialog.Builder(this)
                .setTitle("Download 32-Bit Game APK")
                .setMessage("Paste direct .apk / .xapk / .apks URL (e.g. GitHub Releases):")
                .setView(input)
                .setPositiveButton("Download & Install", (d, w) -> {
                    String url = input.getText() != null ? input.getText().toString().trim() : "";
                    if (!url.startsWith("http://") && !url.startsWith("https://")) {
                        Toast.makeText(this, "Enter a valid http/https URL", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    downloadAndInstall32BitApk(url);
                })
                .setNegativeButton("Cancel", (d, w) -> pendingLaunchAfterSafObb = false)
                .show();
    }

    private void downloadAndInstall32BitApk(final String urlStr) {
        final boolean autoLaunch = pendingLaunchAfterSafObb;
        pendingLaunchAfterSafObb = false;
        setObbLoadingUi(true, "Downloading 32-bit APK...", false, 0);
        new Thread(() -> {
            java.io.File tmpFile = null;
            HttpURLConnection conn = null;
            try {
                String cleanName = "game32_download.apk";
                String lower = urlStr.toLowerCase(java.util.Locale.US);
                if (lower.contains(".xapk")) cleanName = "game32_download.xapk";
                else if (lower.contains(".apks")) cleanName = "game32_download.apks";
                else if (lower.contains(".zip")) cleanName = "game32_download.zip";
                tmpFile = new java.io.File(getCacheDir(), cleanName);
                if (tmpFile.exists()) //noinspection ResultOfMethodCallIgnored
                    tmpFile.delete();

                URL url = new URL(urlStr);
                conn = (HttpURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new RuntimeException("HTTP " + code);
                }
                long total = conn.getContentLengthLong();
                long downloaded = 0;
                byte[] buf = new byte[65536];
                try (java.io.InputStream in = conn.getInputStream();
                     java.io.FileOutputStream out = new java.io.FileOutputStream(tmpFile)) {
                    int n;
                    long lastUi = 0;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                        downloaded += n;
                        long now = System.currentTimeMillis();
                        if (now - lastUi > 200) {
                            lastUi = now;
                            final int pct = total > 0 ? (int) ((downloaded * 100L) / total) : 0;
                            final long mb = downloaded / (1024L * 1024L);
                            runOnUiThread(() -> setObbLoadingUi(
                                    true,
                                    total > 0 ? ("Downloading APK (" + pct + "%) - " + mb + " MB") : ("Downloading APK - " + mb + " MB"),
                                    total <= 0,
                                    pct));
                        }
                    }
                }
                installStaged32BitFile(tmpFile, autoLaunch);
            } catch (Throwable t) {
                if (tmpFile != null && tmpFile.exists()) //noinspection ResultOfMethodCallIgnored
                    tmpFile.delete();
                runOnUiThread(() -> {
                    setObbLoadingUi(false, "Start Game", true, 0);
                    Toast.makeText(this, "Download failed: " + t.getMessage(), Toast.LENGTH_LONG).show();
                });
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "Featurestic-Apk32-Download").start();
    }

    private void installStaged32BitFile(final java.io.File file, final boolean autoLaunch) {
        runOnUiThread(() -> setObbLoadingUi(true, "Installing 32-Bit APK...", true, 0));
        try {
            FeaturesticBoxCore.get().ensureInitialized(getApplicationContext());
            InstallResult res = FeaturesticBoxCore.get().installBundleAsUser(file, 0);
            boolean ok = res != null && res.success && FeaturesticBoxCore.get().isInstalled(TARGET_PKG, 0);
            String msg = ok ? "32-bit Game installed!" : (res != null && res.msg != null ? res.msg : "Install failed");
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            runOnUiThread(() -> {
                setObbLoadingUi(false, "Start Game", true, 0);
                refreshApkStatus();
                refreshObbStatus();
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
                if (ok && autoLaunch) {
                    onStartGameClicked();
                }
            });
        } catch (Throwable t) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            runOnUiThread(() -> {
                setObbLoadingUi(false, "Start Game", true, 0);
                refreshApkStatus();
                Toast.makeText(this, "Install error: " + t.getMessage(), Toast.LENGTH_LONG).show();
            });
        }
    }

    private void showObbImportChooser() {
        if (isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle("BGMI OBB Access (Android 16)")
                .setMessage("Android blocks direct access to Android/obb. Select Android/obb/"
                        + TARGET_PKG + " folder OR pick the .obb file directly (e.g. from Android/obb or Download).")
                .setPositiveButton("Select OBB Folder", (d, w) -> launchSafTreePicker())
                .setNeutralButton("Select .obb File", (d, w) -> launchSafFilePicker())
                .setNegativeButton("Cancel", (d, w) -> pendingLaunchAfterSafObb = false)
                .show();
    }

    private void launchSafTreePicker() {
        try {
            Toast.makeText(this, "Tap 'Use this folder' inside Android/obb/" + TARGET_PKG, Toast.LENGTH_LONG).show();
            startActivityForResult(FeaturesticSdkHelper.createObbSafPickerIntent(TARGET_PKG), REQ_SAF_OBB_TREE);
        } catch (Throwable t) {
            launchSafFilePicker();
        }
    }

    private void launchSafFilePicker() {
        try {
            Toast.makeText(this, "Pick main.*.com.pubg.imobile.obb", Toast.LENGTH_LONG).show();
            startActivityForResult(FeaturesticSdkHelper.createObbFilePickerIntent(), REQ_SAF_OBB_FILE);
        } catch (Throwable t) {
            pendingLaunchAfterSafObb = false;
            Toast.makeText(this, "File picker unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_SO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            String name = getFileName(uri);
            new Thread(() -> {
                try {
                    String ramUrl = LocalSoRamServer.loadFromUri(this, uri, name);
                    mRamSoUrl = ramUrl;
                    applyBoxPlugin(ramUrl);
                    float mb = LocalSoRamServer.getLoadedSize() / (1024f * 1024f);
                    runOnUiThread(() -> {
                        showLoadedSoUi(name, mb);
                        Toast.makeText(this, ".so saved & loaded into RAM", Toast.LENGTH_SHORT).show();
                    });
                } catch (Throwable t) {
                    runOnUiThread(() -> Toast.makeText(this, "Invalid .so: " + t.getMessage(), Toast.LENGTH_LONG).show());
                }
            }).start();
        } else if (requestCode == REQ_PICK_GAME_APK) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                pendingLaunchAfterSafObb = false;
                return;
            }
            final Uri uri = data.getData();
            final String name = getFileName(uri);
            final boolean autoLaunch = pendingLaunchAfterSafObb;
            pendingLaunchAfterSafObb = false;
            setObbLoadingUi(true, "Importing 32-Bit APK...", true, 0);
            new Thread(() -> {
                java.io.File tmpFile = new java.io.File(getCacheDir(),
                        (name != null && !name.isEmpty()) ? name.replaceAll("[^a-zA-Z0-9._-]", "_") : "import32.apk");
                try {
                    try (java.io.InputStream in = getContentResolver().openInputStream(uri);
                         java.io.FileOutputStream out = new java.io.FileOutputStream(tmpFile)) {
                        if (in == null) throw new RuntimeException("Cannot read selected file");
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            out.write(buf, 0, n);
                        }
                    }
                    installStaged32BitFile(tmpFile, autoLaunch);
                } catch (Throwable t) {
                    if (tmpFile.exists()) //noinspection ResultOfMethodCallIgnored
                        tmpFile.delete();
                    runOnUiThread(() -> {
                        setObbLoadingUi(false, "Start Game", true, 0);
                        Toast.makeText(this, "APK import failed: " + t.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            }, "Featurestic-Apk32-Import").start();
            return;
        } else if (requestCode == REQ_SAF_OBB_TREE || requestCode == REQ_SAF_OBB_FILE) {
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                if (requestCode == REQ_SAF_OBB_TREE && pendingLaunchAfterSafObb) {
                    Toast.makeText(this, "Folder blocked or canceled - pick the .obb file directly", Toast.LENGTH_LONG).show();
                    launchSafFilePicker();
                } else {
                    pendingLaunchAfterSafObb = false;
                }
                refreshObbStatus();
                return;
            }
            final Uri uri = data.getData();
            final boolean autoLaunch = pendingLaunchAfterSafObb;
            pendingLaunchAfterSafObb = false;
            setObbLoadingUi(true, "Copying OBB (0%)...", false, 0);
            new Thread(() -> {
                boolean ok = FeaturesticSdkHelper.copyObbFromUri(TrialMainActivity.this, uri, TARGET_PKG,
                        (percent, copiedBytes, totalBytes, fileName) -> {
                            long copiedMb = copiedBytes / (1024L * 1024L);
                            long totalMb = Math.max(1L, totalBytes / (1024L * 1024L));
                            runOnUiThread(() -> setObbLoadingUi(
                                    true,
                                    "Copying OBB (" + percent + "%) - " + copiedMb + "/" + totalMb + " MB",
                                    false,
                                    percent));
                        });
                runOnUiThread(() -> {
                    setObbLoadingUi(false, "Start Game", true, 0);
                    refreshObbStatus();
                    if (ok && FileCopyTask.hasValidVirtualObb(TARGET_PKG)) {
                        Toast.makeText(TrialMainActivity.this, "OBB Copied Successfully!", Toast.LENGTH_SHORT).show();
                        if (autoLaunch) {
                            launchPreparedGame();
                        }
                    } else {
                        Toast.makeText(TrialMainActivity.this,
                                "No valid .obb found. Select Android/obb/" + TARGET_PKG + " or the .obb file.",
                                Toast.LENGTH_LONG).show();
                    }
                });
            }, "Featurestic-Trial-SAFObb").start();
            return;
        }
        refreshObbStatus();
    }

    private String getFileName(Uri uri) {
        String res = "plugin.so";
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) res = c.getString(idx);
            }
        } catch (Throwable ignored) {}
        return res;
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Throwable ignored) {}
    }

    private LinearLayout makeGlassCard(String fillHex, String strokeHex) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(fillHex));
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), Color.parseColor(strokeHex));
        card.setBackground(bg);
        card.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private View makeDivider() {
        View v = new View(this);
        v.setBackgroundColor(Color.parseColor("#263142"));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1));
        lp.topMargin = dp(10);
        lp.bottomMargin = dp(10);
        v.setLayoutParams(lp);
        return v;
    }

    private TextView makeLabel(String text, String colorHex) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor(colorHex));
        tv.setTextSize(14);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return tv;
    }

    private TextView makeBadge(String text, String bgHex, String textHex) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(12);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setPadding(dp(10), dp(4), dp(10), dp(4));
        styleBadge(tv, bgHex, textHex);
        return tv;
    }

    private void styleBadge(TextView tv, String bgHex, String textHex) {
        tv.setTextColor(Color.parseColor(textHex));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(dp(12));
        tv.setBackground(bg);
    }

    private TextView makeCrossButton() {
        TextView tv = new TextView(this);
        tv.setText("X");
        tv.setTextColor(Color.parseColor("#FF453A"));
        tv.setTextSize(12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#3A1618"));
        bg.setCornerRadius(dp(13));
        bg.setStroke(dp(1), Color.parseColor("#7F1D1D"));
        tv.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(26), dp(26));
        lp.leftMargin = dp(8);
        tv.setLayoutParams(lp);
        tv.setOnClickListener(v -> clearSavedSo());
        return tv;
    }

    private TextView makeAppleButton(String text, String bgHex, String textHex, Runnable onClick) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor(textHex));
        tv.setTextSize(15);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(dp(16));
        tv.setBackground(bg);
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
