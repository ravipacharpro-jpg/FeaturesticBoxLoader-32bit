package com.rdx.loader.ui;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.RelativeLayout;
import android.widget.TextView;

import com.rdx.loader.R;
import com.rdx.loader.auth.PhpAuthManager;
import com.rdx.loader.auth.RdxSecurityGuard;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public class EmergencyLockoutActivity extends Activity {

    public static final String EXTRA_REASON = "extra_reason";
    public static final String EXTRA_MINUTES = "extra_minutes";
    public static final String EXTRA_AUDIO_URL = "extra_audio_url";

    private RelativeLayout mRootLayout;
    private TextView mTvBadge;
    private TextView mTvDeviceModel;
    private TextView mTvDeviceHwid;
    private TextView mTvReason;
    private TextView mTvTimer;

    private MediaPlayer mMediaPlayer;
    private AudioTrack mSirenTrack;
    private Thread mSirenThread;
    private volatile boolean mIsSirenRunning = false;
    private CountDownTimer mCountDownTimer;
    private ValueAnimator mPulseAnimator;

    public static void startLockout(Context context, String reason, int minutes, String customAudioUrl) {
        if (context == null) return;
        try {
            Intent intent = new Intent(context, EmergencyLockoutActivity.class);
            intent.putExtra(EXTRA_REASON, reason != null ? reason : "Unauthorized Security Breach");
            intent.putExtra(EXTRA_MINUTES, minutes > 0 ? minutes : 60);
            if (customAudioUrl != null && !customAudioUrl.trim().isEmpty()) {
                intent.putExtra(EXTRA_AUDIO_URL, customAudioUrl.trim());
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            context.startActivity(intent);
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Keep screen awake & display over locks
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON |
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD |
                WindowManager.LayoutParams.FLAG_FULLSCREEN
        );

        setContentView(R.layout.activity_emergency_lockout);

        mRootLayout = findViewById(R.id.rootLockoutLayout);
        mTvBadge = findViewById(R.id.tvAlertBadge);
        mTvDeviceModel = findViewById(R.id.tvDeviceModel);
        mTvDeviceHwid = findViewById(R.id.tvDeviceHwid);
        mTvReason = findViewById(R.id.tvLockoutReason);
        mTvTimer = findViewById(R.id.tvLockoutTimer);

        String reason = getIntent().getStringExtra(EXTRA_REASON);
        if (reason == null || reason.trim().isEmpty()) {
            reason = "SDK Container Breach - Access Revoked";
        }
        int minutes = getIntent().getIntExtra(EXTRA_MINUTES, 60);
        String customAudio = getIntent().getStringExtra(EXTRA_AUDIO_URL);

        String hwid = PhpAuthManager.getDeviceHwid(this);
        String model = Build.MANUFACTURER + " " + Build.MODEL;

        mTvDeviceModel.setText("Target: " + model);
        mTvDeviceHwid.setText("HWID: " + hwid);
        mTvReason.setText("Reason: " + reason);

        startVisualPulse();
        startLockdownTimer(minutes * 60L * 1000L);
        startSiren(customAudio);

        // Report ban to Master Owner Panel
        reportDeviceBanAsync(hwid, reason);
    }

    private void startVisualPulse() {
        mPulseAnimator = ValueAnimator.ofObject(new ArgbEvaluator(), 0xFF150202, 0xFF3E0505);
        mPulseAnimator.setDuration(800);
        mPulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
        mPulseAnimator.setRepeatMode(ValueAnimator.REVERSE);
        mPulseAnimator.addUpdateListener(animator -> {
            if (mRootLayout != null) {
                mRootLayout.setBackgroundColor((int) animator.getAnimatedValue());
            }
        });
        mPulseAnimator.start();
    }

    private void startLockdownTimer(long durationMs) {
        if (mCountDownTimer != null) mCountDownTimer.cancel();
        mCountDownTimer = new CountDownTimer(durationMs, 1000) {
            @Override
            public void onTick(long millisUntilFinished) {
                long totalSec = millisUntilFinished / 1000;
                long m = totalSec / 60;
                long s = totalSec % 60;
                if (mTvTimer != null) {
                    mTvTimer.setText(String.format(Locale.US, "LOCKDOWN ACTIVE: %02d:%02d", m, s));
                }
            }

            @Override
            public void onFinish() {
                if (mTvTimer != null) {
                    mTvTimer.setText("LOCKDOWN ACTIVE: 00:00 (PERMANENT)");
                }
            }
        }.start();
    }

    private void startSiren(String audioUrl) {
        if (audioUrl != null && !audioUrl.trim().isEmpty() && (audioUrl.startsWith("http://") || audioUrl.startsWith("https://"))) {
            try {
                mMediaPlayer = new MediaPlayer();
                mMediaPlayer.setAudioStreamType(AudioManager.STREAM_MUSIC);
                mMediaPlayer.setDataSource(audioUrl.trim());
                mMediaPlayer.setLooping(true);
                mMediaPlayer.prepareAsync();
                mMediaPlayer.setOnPreparedListener(mp -> mp.start());
                mMediaPlayer.setOnErrorListener((mp, what, extra) -> {
                    startSynthesizedSiren();
                    return true;
                });
                return;
            } catch (Throwable ignored) {
            }
        }
        startSynthesizedSiren();
    }

    /**
     * Synthesizes a loud alternating high-pitch alarm siren directly via PCM AudioTrack.
     * Guaranteed to work 100% offline without assets or internet connection.
     */
    private synchronized void startSynthesizedSiren() {
        if (mIsSirenRunning) return;
        mIsSirenRunning = true;
        mSirenThread = new Thread(() -> {
            try {
                int sampleRate = 22050;
                int bufferSize = AudioTrack.getMinBufferSize(sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (bufferSize < 2048) bufferSize = 2048;

                mSirenTrack = new AudioTrack(
                        AudioManager.STREAM_MUSIC,
                        sampleRate,
                        AudioFormat.CHANNEL_OUT_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize,
                        AudioTrack.MODE_STREAM
                );
                mSirenTrack.play();

                short[] buffer = new short[bufferSize];
                double phase = 0.0;
                int count = 0;

                while (mIsSirenRunning) {
                    // Alternate frequency between 950 Hz and 1450 Hz every 0.3s
                    count++;
                    double freq = ((count / 6) % 2 == 0) ? 950.0 : 1450.0;
                    for (int i = 0; i < buffer.length; i++) {
                        phase += 2.0 * Math.PI * freq / sampleRate;
                        if (phase > 2.0 * Math.PI) phase -= 2.0 * Math.PI;
                        buffer[i] = (short) (Math.sin(phase) * 28000.0);
                    }
                    mSirenTrack.write(buffer, 0, buffer.length);
                }
            } catch (Throwable ignored) {
            }
        }, "SecurityAlertSiren");
        mSirenThread.setPriority(Thread.MAX_PRIORITY);
        mSirenThread.start();
    }

    private void stopSiren() {
        mIsSirenRunning = false;
        if (mSirenTrack != null) {
            try {
                mSirenTrack.stop();
                mSirenTrack.release();
            } catch (Throwable ignored) {}
            mSirenTrack = null;
        }
        if (mMediaPlayer != null) {
            try {
                mMediaPlayer.stop();
                mMediaPlayer.release();
            } catch (Throwable ignored) {}
            mMediaPlayer = null;
        }
    }

    private void reportDeviceBanAsync(String hwid, String reason) {
        new Thread(() -> {
            try {
                String panelUrl = RdxSecurityGuard.getPanelLoginUrl();
                if (panelUrl == null || panelUrl.isEmpty()) return;
                // e.g. https://featurestic-key-panel.vercel.app/api/security/ban
                String baseUrl = panelUrl.replace("/connect", "");
                URL url = new URL(baseUrl + "/api/security/ban");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(6000);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");

                JSONObject body = new JSONObject();
                body.put("device_id", hwid);
                body.put("reason", "AUTO-TERMINATED: " + reason);
                body.put("banned_hours", 72);

                byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(data);
                }
                conn.getResponseCode();
                conn.disconnect();
            } catch (Throwable ignored) {
            }
        }, "ReportDeviceBan").start();
    }

    @Override
    public void onBackPressed() {
        // Strict Lockout: Prevent back navigation out of the alert screen
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopSiren();
        if (mCountDownTimer != null) mCountDownTimer.cancel();
        if (mPulseAnimator != null) mPulseAnimator.cancel();
    }
}
