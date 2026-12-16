/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.diagnostics;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import org.lineageos.settings.R;
import org.lineageos.settings.perf.PerformanceUtils;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Material 3 Expressive hardware diagnostics dashboard and interactive self-test suite.
 */
public class DiagnosticsFragment extends Fragment {

    private static final String TAG = "DiagnosticsFragment";
    private static final String PREFS_NAME = "device_diagnostics_results";
    private static final long REFRESH_INTERVAL_MS = 1500L;

    private static final int STATUS_UNTESTED = 0;
    private static final int STATUS_PASS = 1;
    private static final int STATUS_FAIL = 2;

    private static final String TEST_DISPLAY = "display";
    private static final String TEST_TOUCH = "touch";
    private static final String TEST_AUDIO = "audio";
    private static final String TEST_VIBRATE = "vibrate";
    private static final String TEST_SENSORS = "sensors";
    private static final String TEST_TORCH = "torch";

    private static final class TestSpec {
        final String key;
        @DrawableRes final int iconRes;
        @StringRes final int titleRes;
        @StringRes final int subtitleRes;

        TestSpec(String key, @DrawableRes int iconRes, @StringRes int titleRes,
                @StringRes int subtitleRes) {
            this.key = key;
            this.iconRes = iconRes;
            this.titleRes = titleRes;
            this.subtitleRes = subtitleRes;
        }
    }

    private static final TestSpec[] TEST_SPECS = {
        new TestSpec(TEST_DISPLAY, R.drawable.ic_diag_display,
                R.string.diag_test_display_title, R.string.diag_test_display_sub),
        new TestSpec(TEST_TOUCH, R.drawable.ic_diag_touch,
                R.string.diag_test_touch_title, R.string.diag_test_touch_sub),
        new TestSpec(TEST_AUDIO, R.drawable.ic_diag_audio,
                R.string.diag_test_audio_title, R.string.diag_test_audio_sub),
        new TestSpec(TEST_VIBRATE, R.drawable.ic_diag_vibrate,
                R.string.diag_test_vibrate_title, R.string.diag_test_vibrate_sub),
        new TestSpec(TEST_SENSORS, R.drawable.ic_diag_sensors,
                R.string.diag_test_sensors_title, R.string.diag_test_sensors_sub),
        new TestSpec(TEST_TORCH, R.drawable.ic_diag_torch,
                R.string.diag_test_torch_title, R.string.diag_test_torch_sub),
    };

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Map<String, TextView> mBadgeViews = new HashMap<>();

    private SharedPreferences mPrefs;
    private TextView mDeviceHeader;
    private TextView mBatteryPrimary;
    private TextView mBatterySecondary;
    private TextView mCpuPrimary;
    private TextView mCpuSecondary;
    private TextView mMemPrimary;
    private ProgressBar mMemProgress;
    private TextView mStoragePrimary;
    private ProgressBar mStorageProgress;
    private TextView mSummaryPill;

    private String mPendingActivityTestKey;
    private ActivityResultLauncher<Intent> mTestLauncher;

    private final Runnable mRefreshRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isAdded()) {
                return;
            }
            refreshLiveTelemetry();
            mHandler.postDelayed(this, REFRESH_INTERVAL_MS);
        }
    };

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mTestLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == Activity.RESULT_OK
                            && result.getData() != null
                            && mPendingActivityTestKey != null) {
                        boolean passed = result.getData().getBooleanExtra(
                                DisplayTestActivity.EXTRA_PASSED, false);
                        saveTestResult(mPendingActivityTestKey, passed ? STATUS_PASS : STATUS_FAIL);
                    }
                    mPendingActivityTestKey = null;
                });
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.diagnostics_fragment, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Context context = requireContext();
        mPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        View overviewCard = view.findViewById(R.id.diag_overview_card);
        applyRoundedBg(overviewCard, resolveSurfaceContainerColor(context), 28f, 0, 0f);

        mDeviceHeader = view.findViewById(R.id.diag_device_header);
        mDeviceHeader.setText(String.format(Locale.US, "%s (%s) · Android %s",
                Build.MODEL, Build.DEVICE, Build.VERSION.RELEASE));

        mBatteryPrimary = view.findViewById(R.id.diag_battery_primary);
        mBatterySecondary = view.findViewById(R.id.diag_battery_secondary);
        mCpuPrimary = view.findViewById(R.id.diag_cpu_primary);
        mCpuSecondary = view.findViewById(R.id.diag_cpu_secondary);
        mMemPrimary = view.findViewById(R.id.diag_mem_primary);
        mMemProgress = view.findViewById(R.id.diag_mem_progress);
        mStoragePrimary = view.findViewById(R.id.diag_storage_primary);
        mStorageProgress = view.findViewById(R.id.diag_storage_progress);

        mSummaryPill = view.findViewById(R.id.diag_summary_pill);
        applyRoundedBg(mSummaryPill, resolvePrimaryContainerColor(context), 14f, 0, 0f);
        mSummaryPill.setTextColor(resolveOnPrimaryContainerColor(context));

        TextView resetBtn = view.findViewById(R.id.diag_reset_results);
        resetBtn.setOnClickListener(v -> {
            mPrefs.edit().clear().apply();
            refreshTestBadges();
            Toast.makeText(context, R.string.diag_results_cleared, Toast.LENGTH_SHORT).show();
        });

        GridLayout grid = view.findViewById(R.id.diag_tests_grid);
        buildTestsGrid(context, grid);
        refreshTestBadges();
        refreshLiveTelemetry();
    }

    @Override
    public void onResume() {
        super.onResume();
        mHandler.removeCallbacks(mRefreshRunnable);
        mHandler.post(mRefreshRunnable);
    }

    @Override
    public void onPause() {
        super.onPause();
        mHandler.removeCallbacks(mRefreshRunnable);
    }

    private void buildTestsGrid(Context context, GridLayout grid) {
        grid.removeAllViews();
        mBadgeViews.clear();
        int margin = dp(context, 6);
        int pad = dp(context, 14);
        int iconSize = dp(context, 24);
        int iconBgSize = dp(context, 40);
        int surfaceColor = resolveSurfaceContainerColor(context);
        int outlineColor = resolveOutlineColor(context);
        int iconCircleColor = resolvePrimaryContainerColor(context);
        int iconTintColor = resolveOnPrimaryContainerColor(context);
        int textPrimary = resolveAttrColor(context, android.R.attr.textColorPrimary);
        int textSecondary = resolveAttrColor(context, android.R.attr.textColorSecondary);

        for (int i = 0; i < TEST_SPECS.length; i++) {
            TestSpec spec = TEST_SPECS[i];

            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(pad, pad, pad, pad);
            card.setClickable(true);
            card.setFocusable(true);
            applyRoundedBg(card, surfaceColor, 22f, outlineColor, 1f);

            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.rowSpec = GridLayout.spec(i / 2);
            lp.columnSpec = GridLayout.spec(i % 2, 1f);
            lp.setMargins(margin, margin, margin, margin);
            card.setLayoutParams(lp);

            LinearLayout topRow = new LinearLayout(context);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);

            LinearLayout iconWrap = new LinearLayout(context);
            iconWrap.setGravity(Gravity.CENTER);
            iconWrap.setLayoutParams(new LinearLayout.LayoutParams(iconBgSize, iconBgSize));
            applyRoundedBg(iconWrap, iconCircleColor, 20f, 0, 0f);

            ImageView icon = new ImageView(context);
            icon.setLayoutParams(new LinearLayout.LayoutParams(iconSize, iconSize));
            Drawable d = context.getDrawable(spec.iconRes);
            if (d != null) {
                d = d.mutate();
                d.setTint(iconTintColor);
                icon.setImageDrawable(d);
            }
            iconWrap.addView(icon);

            View spacer = new View(context);
            spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));

            TextView badge = new TextView(context);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            badge.setTypeface(null, Typeface.BOLD);
            badge.setPadding(dp(context, 8), dp(context, 3), dp(context, 8), dp(context, 3));
            mBadgeViews.put(spec.key, badge);

            topRow.addView(iconWrap);
            topRow.addView(spacer);
            topRow.addView(badge);

            TextView title = new TextView(context);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            titleLp.topMargin = dp(context, 12);
            title.setLayoutParams(titleLp);
            title.setText(spec.titleRes);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            title.setTypeface(null, Typeface.BOLD);
            title.setTextColor(textPrimary);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);

            TextView sub = new TextView(context);
            LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            subLp.topMargin = dp(context, 2);
            sub.setLayoutParams(subLp);
            sub.setText(spec.subtitleRes);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            sub.setTextColor(textSecondary);
            sub.setMaxLines(2);
            sub.setEllipsize(TextUtils.TruncateAt.END);

            card.addView(topRow);
            card.addView(title);
            card.addView(sub);
            card.setOnClickListener(v -> launchTest(spec.key));

            grid.addView(card);
        }
    }

    private void launchTest(String key) {
        Context context = requireContext();
        switch (key) {
            case TEST_DISPLAY:
                mPendingActivityTestKey = TEST_DISPLAY;
                mTestLauncher.launch(new Intent(context, DisplayTestActivity.class));
                break;
            case TEST_TOUCH:
                mPendingActivityTestKey = TEST_TOUCH;
                mTestLauncher.launch(new Intent(context, TouchTestActivity.class));
                break;
            case TEST_AUDIO:
                showAudioTestDialog();
                break;
            case TEST_VIBRATE:
                showVibrateTestDialog();
                break;
            case TEST_SENSORS:
                showSensorsTestDialog();
                break;
            case TEST_TORCH:
                showTorchTestDialog();
                break;
            default:
                break;
        }
    }

    private void showAudioTestDialog() {
        Context context = requireContext();
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 20);
        layout.setPadding(pad, dp(context, 12), pad, dp(context, 4));

        TextView desc = new TextView(context);
        desc.setText(R.string.diag_audio_prompt);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        layout.addView(desc);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(context, 14);
        row.setLayoutParams(rowLp);

        TextView speakerBtn = createActionChip(context, R.string.diag_audio_play_speaker);
        speakerBtn.setOnClickListener(v -> playTestTone(false));

        TextView earpieceBtn = createActionChip(context, R.string.diag_audio_play_earpiece);
        LinearLayout.LayoutParams earLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        earLp.setMarginStart(dp(context, 8));
        earpieceBtn.setLayoutParams(earLp);
        earpieceBtn.setOnClickListener(v -> playTestTone(true));

        row.addView(speakerBtn);
        row.addView(earpieceBtn);
        layout.addView(row);

        new AlertDialog.Builder(context)
                .setTitle(R.string.diag_test_audio_title)
                .setView(layout)
                .setPositiveButton(R.string.diag_mark_pass,
                        (d, w) -> saveTestResult(TEST_AUDIO, STATUS_PASS))
                .setNegativeButton(R.string.diag_mark_fail,
                        (d, w) -> saveTestResult(TEST_AUDIO, STATUS_FAIL))
                .setNeutralButton(android.R.string.cancel, null)
                .show();
    }

    private void playTestTone(boolean earpiece) {
        Context context = requireContext().getApplicationContext();
        new Thread(() -> {
            AudioManager am = context.getSystemService(AudioManager.class);
            int prevMode = am != null ? am.getMode() : AudioManager.MODE_NORMAL;
            boolean prevSpeaker = am != null && am.isSpeakerphoneOn();
            AudioTrack track = null;
            try {
                if (am != null && earpiece) {
                    am.setMode(AudioManager.MODE_IN_COMMUNICATION);
                    am.setSpeakerphoneOn(false);
                }
                int sampleRate = 24000;
                int numSamples = sampleRate / 2;
                short[] pcm = new short[numSamples];
                double freq = earpiece ? 659.25 : 523.25;
                for (int i = 0; i < numSamples; i++) {
                    double env = Math.min(1.0, Math.min(i / 600.0, (numSamples - i) / 1200.0));
                    pcm[i] = (short) (Math.sin(2.0 * Math.PI * i * freq / sampleRate) * 14000 * env);
                }
                AudioAttributes attrs = new AudioAttributes.Builder()
                        .setUsage(earpiece
                                ? AudioAttributes.USAGE_VOICE_COMMUNICATION
                                : AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
                AudioFormat format = new AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build();
                track = new AudioTrack.Builder()
                        .setAudioAttributes(attrs)
                        .setAudioFormat(format)
                        .setBufferSizeInBytes(pcm.length * 2)
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build();
                track.write(pcm, 0, pcm.length);
                track.play();
                Thread.sleep(560);
            } catch (Exception e) {
                Log.w(TAG, "Audio test tone failed", e);
            } finally {
                if (track != null) {
                    try {
                        track.stop();
                        track.release();
                    } catch (Exception ignored) {
                    }
                }
                if (am != null && earpiece) {
                    am.setSpeakerphoneOn(prevSpeaker);
                    am.setMode(prevMode);
                }
            }
        }).start();
    }

    private void showVibrateTestDialog() {
        Context context = requireContext();
        triggerVibrationPattern(context);

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 20);
        layout.setPadding(pad, dp(context, 12), pad, dp(context, 4));

        TextView desc = new TextView(context);
        desc.setText(R.string.diag_vibrate_prompt);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        layout.addView(desc);

        TextView replay = createActionChip(context, R.string.diag_vibrate_replay);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(context, 14);
        replay.setLayoutParams(lp);
        replay.setOnClickListener(v -> triggerVibrationPattern(context));
        layout.addView(replay);

        new AlertDialog.Builder(context)
                .setTitle(R.string.diag_test_vibrate_title)
                .setView(layout)
                .setPositiveButton(R.string.diag_mark_pass,
                        (d, w) -> saveTestResult(TEST_VIBRATE, STATUS_PASS))
                .setNegativeButton(R.string.diag_mark_fail,
                        (d, w) -> saveTestResult(TEST_VIBRATE, STATUS_FAIL))
                .setNeutralButton(android.R.string.cancel, null)
                .show();
    }

    private static void triggerVibrationPattern(Context context) {
        VibratorManager vm = context.getSystemService(VibratorManager.class);
        Vibrator vibrator = vm != null ? vm.getDefaultVibrator() : null;
        if (vibrator != null && vibrator.hasVibrator()) {
            long[] timings = { 0, 80, 90, 140, 90, 220 };
            int[] amplitudes = { 0, 140, 0, 200, 0, 255 };
            vibrator.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1));
        }
    }

    private void showSensorsTestDialog() {
        Context context = requireContext();
        SensorManager sm = context.getSystemService(SensorManager.class);
        TextView readout = new TextView(context);
        int pad = dp(context, 20);
        readout.setPadding(pad, dp(context, 12), pad, dp(context, 8));
        readout.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        readout.setTypeface(Typeface.MONOSPACE);
        readout.setLineSpacing(dp(context, 4), 1f);

        final float[] accel = new float[3];
        final float[] gyro = new float[3];
        final float[] prox = new float[] { -1f };
        final float[] light = new float[] { -1f };
        final float[] mag = new float[3];

        Runnable updateText = () -> readout.setText(String.format(Locale.US,
                "Accel : %6.2f, %6.2f, %6.2f m/s²\n"
                        + "Gyro  : %6.2f, %6.2f, %6.2f rad/s\n"
                        + "Mag   : %6.1f, %6.1f, %6.1f µT\n"
                        + "Light : %s\n"
                        + "Prox  : %s",
                accel[0], accel[1], accel[2],
                gyro[0], gyro[1], gyro[2],
                mag[0], mag[1], mag[2],
                light[0] >= 0 ? String.format(Locale.US, "%.1f lx", light[0]) : "--",
                prox[0] >= 0 ? String.format(Locale.US, "%.1f cm", prox[0]) : "--"));
        updateText.run();

        SensorEventListener listener = new SensorEventListener() {
            @Override
            public void onSensorChanged(SensorEvent event) {
                int type = event.sensor.getType();
                if (type == Sensor.TYPE_ACCELEROMETER && event.values.length >= 3) {
                    System.arraycopy(event.values, 0, accel, 0, 3);
                } else if (type == Sensor.TYPE_GYROSCOPE && event.values.length >= 3) {
                    System.arraycopy(event.values, 0, gyro, 0, 3);
                } else if (type == Sensor.TYPE_MAGNETIC_FIELD && event.values.length >= 3) {
                    System.arraycopy(event.values, 0, mag, 0, 3);
                } else if (type == Sensor.TYPE_LIGHT && event.values.length >= 1) {
                    light[0] = event.values[0];
                } else if (type == Sensor.TYPE_PROXIMITY && event.values.length >= 1) {
                    prox[0] = event.values[0];
                }
                updateText.run();
            }

            @Override
            public void onAccuracyChanged(Sensor sensor, int accuracy) {
            }
        };

        if (sm != null) {
            int[] types = {
                Sensor.TYPE_ACCELEROMETER,
                Sensor.TYPE_GYROSCOPE,
                Sensor.TYPE_MAGNETIC_FIELD,
                Sensor.TYPE_LIGHT,
                Sensor.TYPE_PROXIMITY,
            };
            for (int t : types) {
                Sensor s = sm.getDefaultSensor(t);
                if (s != null) {
                    sm.registerListener(listener, s, SensorManager.SENSOR_DELAY_UI);
                }
            }
        }

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.diag_test_sensors_title)
                .setView(readout)
                .setPositiveButton(R.string.diag_mark_pass,
                        (d, w) -> saveTestResult(TEST_SENSORS, STATUS_PASS))
                .setNegativeButton(R.string.diag_mark_fail,
                        (d, w) -> saveTestResult(TEST_SENSORS, STATUS_FAIL))
                .setNeutralButton(android.R.string.cancel, null)
                .create();
        dialog.setOnDismissListener(d -> {
            if (sm != null) {
                sm.unregisterListener(listener);
            }
        });
        dialog.show();
    }

    private void showTorchTestDialog() {
        Context context = requireContext();
        CameraManager cm = context.getSystemService(CameraManager.class);
        final String torchCameraId = findFlashCameraId(cm);
        final boolean[] torchOn = new boolean[] { false };

        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 20);
        layout.setPadding(pad, dp(context, 12), pad, dp(context, 4));

        TextView desc = new TextView(context);
        desc.setText(torchCameraId != null
                ? R.string.diag_torch_prompt
                : R.string.diag_torch_unavailable);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        layout.addView(desc);

        TextView toggleBtn = createActionChip(context, R.string.diag_torch_toggle);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(context, 14);
        toggleBtn.setLayoutParams(lp);
        toggleBtn.setEnabled(torchCameraId != null);
        toggleBtn.setOnClickListener(v -> {
            if (cm == null || torchCameraId == null) {
                return;
            }
            try {
                torchOn[0] = !torchOn[0];
                cm.setTorchMode(torchCameraId, torchOn[0]);
            } catch (Exception e) {
                Log.w(TAG, "Failed to toggle torch", e);
                torchOn[0] = false;
            }
        });
        layout.addView(toggleBtn);

        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.diag_test_torch_title)
                .setView(layout)
                .setPositiveButton(R.string.diag_mark_pass,
                        (d, w) -> saveTestResult(TEST_TORCH, STATUS_PASS))
                .setNegativeButton(R.string.diag_mark_fail,
                        (d, w) -> saveTestResult(TEST_TORCH, STATUS_FAIL))
                .setNeutralButton(android.R.string.cancel, null)
                .create();
        dialog.setOnDismissListener(d -> {
            if (cm != null && torchCameraId != null && torchOn[0]) {
                try {
                    cm.setTorchMode(torchCameraId, false);
                } catch (Exception ignored) {
                }
            }
        });
        dialog.show();
    }

    @Nullable
    private static String findFlashCameraId(@Nullable CameraManager cm) {
        if (cm == null) {
            return null;
        }
        try {
            for (String id : cm.getCameraIdList()) {
                CameraCharacteristics c = cm.getCameraCharacteristics(id);
                Boolean hasFlash = c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer facing = c.get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(hasFlash)
                        && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    return id;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to query camera flash", e);
        }
        return null;
    }

    private TextView createActionChip(Context context, @StringRes int labelRes) {
        TextView tv = new TextView(context);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tv.setLayoutParams(lp);
        tv.setText(labelRes);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setTextColor(resolveOnPrimaryContainerColor(context));
        tv.setPadding(dp(context, 12), dp(context, 10), dp(context, 12), dp(context, 10));
        applyRoundedBg(tv, resolvePrimaryContainerColor(context), 16f, 0, 0f);
        tv.setClickable(true);
        tv.setFocusable(true);
        return tv;
    }

    private void saveTestResult(String key, int status) {
        if (mPrefs != null) {
            mPrefs.edit().putInt(key, status).apply();
        }
        refreshTestBadges();
    }

    private void refreshTestBadges() {
        Context context = requireContext();
        boolean night = isNightMode(context);
        int passedCount = 0;

        for (TestSpec spec : TEST_SPECS) {
            TextView badge = mBadgeViews.get(spec.key);
            if (badge == null) {
                continue;
            }
            int status = mPrefs != null ? mPrefs.getInt(spec.key, STATUS_UNTESTED) : STATUS_UNTESTED;
            if (status == STATUS_PASS) {
                passedCount++;
                badge.setText(R.string.diag_status_pass);
                badge.setTextColor(night ? 0xFF6DD58C : 0xFF146C2E);
                applyRoundedBg(badge, night ? 0xFF0F5223 : 0xFFC4EED0, 12f, 0, 0f);
            } else if (status == STATUS_FAIL) {
                badge.setText(R.string.diag_status_fail);
                badge.setTextColor(night ? 0xFFF2B8B5 : 0xFFB3261E);
                applyRoundedBg(badge, night ? 0xFF8C1D18 : 0xFFF9DEDC, 12f, 0, 0f);
            } else {
                badge.setText(R.string.diag_status_untested);
                badge.setTextColor(resolveAttrColor(context, android.R.attr.textColorSecondary));
                applyRoundedBg(badge, resolveOutlineColor(context), 12f, 0, 0f);
            }
        }
        mSummaryPill.setText(getString(R.string.diag_passed_summary,
                passedCount, TEST_SPECS.length));
    }

    private void refreshLiveTelemetry() {
        Context context = requireContext();

        // 1. Battery
        Intent batt = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        BatteryManager bm = context.getSystemService(BatteryManager.class);
        int level = batt != null ? batt.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) : -1;
        int scale = batt != null ? batt.getIntExtra(BatteryManager.EXTRA_SCALE, 100) : 100;
        int pct = (level >= 0 && scale > 0) ? (level * 100 / scale) : 0;
        int tempTenths = batt != null ? batt.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) : 0;
        int voltageMv = batt != null ? batt.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) : 0;
        int status = batt != null ? batt.getIntExtra(BatteryManager.EXTRA_STATUS, -1) : -1;
        int health = batt != null ? batt.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) : -1;
        int currentMa = 0;
        if (bm != null) {
            int rawUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
            if (rawUa != Integer.MIN_VALUE) {
                currentMa = Math.abs(rawUa) > 10000 ? (rawUa / 1000) : rawUa;
            }
        }
        mBatteryPrimary.setText(String.format(Locale.US, "%d%% · %.1f°C · %s",
                pct, tempTenths / 10f, batteryStatusLabel(context, status)));
        mBatterySecondary.setText(String.format(Locale.US, "%d mV · %d mA · %s",
                voltageMv, currentMa, batteryHealthLabel(context, health)));

        // 2. CPU / GPU
        int littleMhz = readKhzAsMhz("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq");
        int bigMhz = readKhzAsMhz("/sys/devices/system/cpu/cpu4/cpufreq/scaling_cur_freq");
        int gpuMhz = readHzAsMhz("/sys/class/kgsl/kgsl-3d0/gpuclk");
        mCpuPrimary.setText(getString(R.string.diag_cpu_freq_format, littleMhz, bigMhz));
        if (gpuMhz > 0) {
            mCpuSecondary.setText(getString(R.string.diag_gpu_freq_format, gpuMhz));
        } else {
            mCpuSecondary.setText(getString(R.string.diag_soc_label));
        }

        // 3. RAM & ZRAM
        ActivityManager am = context.getSystemService(ActivityManager.class);
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            double totalGb = mi.totalMem / (1024.0 * 1024.0 * 1024.0);
            double usedGb = (mi.totalMem - mi.availMem) / (1024.0 * 1024.0 * 1024.0);
            long swapMb = PerformanceUtils.getActiveSwapMb();
            int memPct = mi.totalMem > 0
                    ? (int) Math.round(((mi.totalMem - mi.availMem) * 100.0) / mi.totalMem) : 0;
            mMemPrimary.setText(getString(R.string.diag_mem_format, usedGb, totalGb, swapMb));
            mMemProgress.setProgress(Math.max(0, Math.min(100, memPct)));
        }

        // 4. Storage
        try {
            StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
            long totalBytes = stat.getTotalBytes();
            long freeBytes = stat.getAvailableBytes();
            long usedBytes = totalBytes - freeBytes;
            double totalGb = totalBytes / (1024.0 * 1024.0 * 1024.0);
            double usedGb = usedBytes / (1024.0 * 1024.0 * 1024.0);
            int stPct = totalBytes > 0 ? (int) Math.round((usedBytes * 100.0) / totalBytes) : 0;
            mStoragePrimary.setText(getString(R.string.diag_storage_format, usedGb, totalGb));
            mStorageProgress.setProgress(Math.max(0, Math.min(100, stPct)));
        } catch (Exception e) {
            Log.w(TAG, "Failed to query storage stats", e);
        }
    }

    private static int readKhzAsMhz(String path) {
        long val = readLongFile(path);
        return val > 0 ? (int) (val / 1000L) : 0;
    }

    private static int readHzAsMhz(String path) {
        long val = readLongFile(path);
        return val > 0 ? (int) (val / 1_000_000L) : 0;
    }

    private static long readLongFile(String path) {
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String line = br.readLine();
            if (line != null) {
                return Long.parseLong(line.trim());
            }
        } catch (IOException | NumberFormatException ignored) {
        }
        return -1L;
    }

    private static String batteryStatusLabel(Context context, int status) {
        switch (status) {
            case BatteryManager.BATTERY_STATUS_CHARGING:
                return context.getString(R.string.diag_batt_charging);
            case BatteryManager.BATTERY_STATUS_FULL:
                return context.getString(R.string.diag_batt_full);
            case BatteryManager.BATTERY_STATUS_DISCHARGING:
            case BatteryManager.BATTERY_STATUS_NOT_CHARGING:
                return context.getString(R.string.diag_batt_discharging);
            default:
                return context.getString(R.string.diag_batt_unknown);
        }
    }

    private static String batteryHealthLabel(Context context, int health) {
        switch (health) {
            case BatteryManager.BATTERY_HEALTH_GOOD:
                return context.getString(R.string.diag_batt_health_good);
            case BatteryManager.BATTERY_HEALTH_OVERHEAT:
                return context.getString(R.string.diag_batt_health_overheat);
            case BatteryManager.BATTERY_HEALTH_COLD:
                return context.getString(R.string.diag_batt_health_cold);
            default:
                return context.getString(R.string.diag_batt_unknown);
        }
    }

    private static void applyRoundedBg(View view, @ColorInt int fillColor, float cornerRadiusDp,
            @ColorInt int strokeColor, float strokeWidthDp) {
        Context context = view.getContext();
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(dp(context, cornerRadiusDp));
        bg.setColor(fillColor);
        if (strokeWidthDp > 0f) {
            bg.setStroke(dp(context, strokeWidthDp), strokeColor);
        }
        view.setBackground(bg);
    }

    private static boolean isNightMode(Context context) {
        int mask = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    @ColorInt
    private static int resolveSurfaceContainerColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_neutral1_800
                : android.R.color.system_neutral1_50);
    }

    @ColorInt
    private static int resolvePrimaryContainerColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_accent1_700
                : android.R.color.system_accent1_100);
    }

    @ColorInt
    private static int resolveOnPrimaryContainerColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_accent1_100
                : android.R.color.system_accent1_900);
    }

    @ColorInt
    private static int resolveOutlineColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_neutral2_700
                : android.R.color.system_neutral2_200);
    }

    @ColorInt
    private static int resolveAttrColor(Context context, int attr) {
        TypedValue tv = new TypedValue();
        context.getTheme().resolveAttribute(attr, tv, true);
        if (tv.resourceId != 0) {
            return context.getColor(tv.resourceId);
        }
        return tv.data;
    }

    private static int dp(Context context, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }
}
