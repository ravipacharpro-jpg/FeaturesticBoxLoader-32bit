package com.rdx.loader.ui;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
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
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.featurestic.box.FeaturesticBoxCore;
import com.rdx.loader.R;
import com.rdx.loader.core.env.FeaturesticStorageManager;
import com.rdx.loader.sdk.FeaturesticSdkHelper;
import com.rdx.loader.sdk.LocalSoRamServer;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class TrialMainActivity extends Activity {

    private static final int REQ_PICK_SO = 4001;
    private static final String TARGET_PKG = "com.pubg.imobile";
    private static final String SHIELD_CONFIG_URL = "https://featurestic-shield-panel.vercel.app/api/config?slug=featurestic-box-loader";

    private TextView tvSdkStatus;
    private TextView tvSoStatus;
    private TextView tvObbStatus;
    private TextView btnUploadSo;
    private TextView btnStartGame;
    private ProgressBar progressBar;

    private volatile String mRamSoUrl = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        getWindow().setStatusBarColor(Color.TRANSPARENT);

        buildUi();
        fetchShieldSdkConfig();
        refreshObbStatus();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#080B12"));
        root.setPadding(dp(20), dp(48), dp(20), dp(24));

        ScrollView scroll = new ScrollView(this);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        scroll.setLayoutParams(scrollLp);

        LinearLayout topCol = new LinearLayout(this);
        topCol.setOrientation(LinearLayout.VERTICAL);
        topCol.setGravity(Gravity.CENTER_HORIZONTAL);

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.app_logo);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(96), dp(96));
        logoLp.bottomMargin = dp(12);
        logo.setLayoutParams(logoLp);
        topCol.addView(logo);

        TextView title = new TextView(this);
        title.setText("FeaturesticBoxLoader");
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.CENTER);
        topCol.addView(title);

        TextView sub = new TextView(this);
        sub.setText("FeaturesticBox + Shield | RAM-Only Trial");
        sub.setTextColor(Color.parseColor("#38BDF8"));
        sub.setTextSize(13);
        sub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(4);
        subLp.bottomMargin = dp(16);
        sub.setLayoutParams(subLp);
        topCol.addView(sub);

        // Telegram Row
        LinearLayout tgRow = new LinearLayout(this);
        tgRow.setOrientation(LinearLayout.HORIZONTAL);
        tgRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tgLp.bottomMargin = dp(18);
        tgRow.setLayoutParams(tgLp);

        tgRow.addView(makeChip("Telegram Channel", "#0EA5E9", () -> openUrl("https://t.me/FeaturesticLeaks")));
        View spacer = new View(this);
        spacer.setLayoutParams(new LinearLayout.LayoutParams(dp(10), 1));
        tgRow.addView(spacer);
        tgRow.addView(makeChip("Owner Support", "#6366F1", () -> openUrl("https://t.me/FeaturesticOwner")));
        topCol.addView(tgRow);

        // Status Card
        LinearLayout statusCard = makeCard();
        tvSdkStatus = makeStatusRow("SDK Shield: Connecting...");
        tvObbStatus = makeStatusRow("OBB: Checking...");
        tvSoStatus = makeStatusRow("Plugin .so: Not uploaded yet");
        statusCard.addView(tvSdkStatus);
        statusCard.addView(tvObbStatus);
        statusCard.addView(tvSoStatus);
        topCol.addView(statusCard);

        scroll.addView(topCol);
        root.addView(scroll);

        // Bottom Premium Action Card
        LinearLayout bottomCard = makeCard();
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bLp.topMargin = dp(12);
        bottomCard.setLayoutParams(bLp);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setIndeterminate(true);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(6));
        pLp.bottomMargin = dp(10);
        progressBar.setLayoutParams(pLp);
        bottomCard.addView(progressBar);

        btnUploadSo = makeButton("UPLOAD YOUR .SO", "#1E293B", "#38BDF8", () -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            pick.setType("*/*");
            startActivityForResult(pick, REQ_PICK_SO);
        });
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
        uLp.bottomMargin = dp(10);
        btnUploadSo.setLayoutParams(uLp);
        bottomCard.addView(btnUploadSo);

        btnStartGame = makeButton("START GAME (AUTO OBB)", "#0EA5E9", "#FFFFFF", this::onStartGameClicked);
        btnStartGame.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54)));
        bottomCard.addView(btnStartGame);

        root.addView(bottomCard);
        setContentView(root);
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
                    JSONObject j = new JSONObject(sb.toString());
                    String sdkKey = j.optString("sdkKey", "").trim();
                    runOnUiThread(() -> tvSdkStatus.setText("SDK Shield: Ready (" + (sdkKey.isEmpty() ? "Active" : sdkKey) + ")"));
                    return;
                }
            } catch (Throwable ignored) {}
            runOnUiThread(() -> tvSdkStatus.setText("SDK Shield: Active (Offline Fallback)"));
        }).start();
    }

    private void refreshObbStatus() {
        boolean hasPerm = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager();
        tvObbStatus.setText(hasPerm ? "OBB: Auto-Copy Ready" : "OBB: Storage Permission Needed");
    }

    private void onStartGameClicked() {
        if (mRamSoUrl.isEmpty()) {
            Toast.makeText(this, "Please upload your .so first", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
            return;
        }
        if (!Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
            return;
        }

        progressBar.setVisibility(View.VISIBLE);
        btnStartGame.setEnabled(false);
        btnStartGame.setText("SYNCING OBB & LAUNCHING...");

        new Thread(() -> {
            try {
                FeaturesticBoxCore.get().setInMemoryPluginUrl(mRamSoUrl, "");
                FeaturesticStorageManager.copyOrSyncObbWithProgress(getApplicationContext(), TARGET_PKG, null);
                runOnUiThread(() -> {
                    progressBar.setVisibility(View.GONE);
                    btnStartGame.setEnabled(true);
                    btnStartGame.setText("START GAME (AUTO OBB)");
                    FeaturesticSdkHelper.launchVirtualGame(this, TARGET_PKG, null);
                });
            } catch (Throwable t) {
                runOnUiThread(() -> {
                    progressBar.setVisibility(View.GONE);
                    btnStartGame.setEnabled(true);
                    btnStartGame.setText("START GAME (AUTO OBB)");
                    Toast.makeText(this, "Launch failed: " + t.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_SO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            String name = getFileName(uri);
            new Thread(() -> {
                try {
                    String ramUrl = LocalSoRamServer.loadFromUri(this, uri);
                    mRamSoUrl = ramUrl;
                    FeaturesticBoxCore.get().setInMemoryPluginUrl(ramUrl, "");
                    float mb = LocalSoRamServer.getLoadedSize() / (1024f * 1024f);
                    runOnUiThread(() -> {
                        tvSoStatus.setText(String.format("Plugin .so: %s (%.2f MB in RAM)", name, mb));
                        tvSoStatus.setTextColor(Color.parseColor("#4ADE80"));
                        btnUploadSo.setText("CHANGE .SO (" + name + ")");
                        Toast.makeText(this, ".so loaded into RAM!", Toast.LENGTH_SHORT).show();
                    });
                } catch (Throwable t) {
                    runOnUiThread(() -> Toast.makeText(this, "Invalid .so: " + t.getMessage(), Toast.LENGTH_LONG).show());
                }
            }).start();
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

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#111827"));
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), Color.parseColor("#1E293B"));
        card.setBackground(bg);
        card.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return card;
    }

    private TextView makeStatusRow(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#CBD5E1"));
        tv.setTextSize(13);
        tv.setPadding(0, dp(4), 0, dp(4));
        return tv;
    }

    private TextView makeChip(String text, String colorHex, Runnable onClick) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(colorHex));
        bg.setCornerRadius(dp(20));
        tv.setBackground(bg);
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private TextView makeButton(String text, String bgHex, String textHex, Runnable onClick) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor(textHex));
        tv.setTextSize(14);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgHex));
        bg.setCornerRadius(dp(14));
        tv.setBackground(bg);
        tv.setOnClickListener(v -> onClick.run());
        return tv;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
