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
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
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
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.ColorInt;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;

import com.android.settingslib.widget.TopIntroPreference;

import org.lineageos.settings.R;
import org.lineageos.settings.perf.PerformanceUtils;
import org.lineageos.settings.widget.PartsBasePreferenceFragment;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Material 3 Expressive hardware diagnostics dashboard and interactive self-test suite.
 */
public class DiagnosticsFragment extends PartsBasePreferenceFragment
        implements Preference.OnPreferenceClickListener {

    private static final String TAG = "DiagnosticsFragment";
    private static final String PREFS_NAME = "device_diagnostics_results";
    private static final long REFRESH_INTERVAL_MS = 1500L;

    private static final int STATUS_UNTESTED = 0;
    private static final int STATUS_PASS = 1;
    private static final int STATUS_FAIL = 2;

    private static final String KEY_INTRO = "diag_device_intro";
    private static final String KEY_BATTERY = "diag_battery";
    private static final String KEY_SOC = "diag_soc";
    private static final String KEY_MEMORY = "diag_memory";
    private static final String KEY_STORAGE = "diag_storage";
    private static final String KEY_TESTS_CATEGORY = "diag_tests_category";
    private static final String KEY_RESET = "diag_reset_results";

    private static final String TEST_DISPLAY = "display";
    private static final String TEST_TOUCH = "touch";
    private static final String TEST_AUDIO = "audio";
    private static final String TEST_VIBRATE = "vibrate";
    private static final String TEST_SENSORS = "sensors";
    private static final String TEST_TORCH = "torch";

    private static final class TestSpec {
        final String key;
        final String prefKey;
        @StringRes final int subtitleRes;

        TestSpec(String key, String prefKey, @StringRes int subtitleRes) {
            this.key = key;
            this.prefKey = prefKey;
            this.subtitleRes = subtitleRes;
        }
    }

    private static final TestSpec[] TEST_SPECS = {
        new TestSpec(TEST_DISPLAY, "diag_test_display", R.string.diag_test_display_sub),
        new TestSpec(TEST_TOUCH, "diag_test_touch", R.string.diag_test_touch_sub),
        new TestSpec(TEST_AUDIO, "diag_test_audio", R.string.diag_test_audio_sub),
        new TestSpec(TEST_VIBRATE, "diag_test_vibrate", R.string.diag_test_vibrate_sub),
        new TestSpec(TEST_SENSORS, "diag_test_sensors", R.string.diag_test_sensors_sub),
        new TestSpec(TEST_TORCH, "diag_test_torch", R.string.diag_test_torch_sub),
    };

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean mAudioPlaying = new AtomicBoolean(false);

    private SharedPreferences mPrefs;
    private Preference mBatteryPref;
    private Preference mSocPref;
    private Preference mMemoryPref;
    private Preference mStoragePref;
    private PreferenceCategory mTestsCategory;
    private Preference mResetPref;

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

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.diagnostics_settings, rootKey);
        Context context = requireContext();
        mPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

        TopIntroPreference intro = findPreference(KEY_INTRO);
        if (intro != null) {
            intro.setTitle(String.format(Locale.US, "%s (%s) · Android %s",
                    Build.MODEL, Build.DEVICE, Build.VERSION.RELEASE));
        }

        mBatteryPref = findPreference(KEY_BATTERY);
        mSocPref = findPreference(KEY_SOC);
        mMemoryPref = findPreference(KEY_MEMORY);
        mStoragePref = findPreference(KEY_STORAGE);
        mTestsCategory = findPreference(KEY_TESTS_CATEGORY);
        mResetPref = findPreference(KEY_RESET);

        for (TestSpec spec : TEST_SPECS) {
            Preference pref = findPreference(spec.prefKey);
            if (pref != null) {
                pref.setOnPreferenceClickListener(this);
            }
        }
        if (mResetPref != null) {
            mResetPref.setOnPreferenceClickListener(this);
        }

        refreshTestSummaries();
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

    @Override
    public boolean onPreferenceClick(Preference preference) {
        String key = preference.getKey();
        if (KEY_RESET.equals(key)) {
            if (mPrefs != null) {
                mPrefs.edit().clear().apply();
            }
            refreshTestSummaries();
            Toast.makeText(requireContext(), R.string.diag_results_cleared,
                    Toast.LENGTH_SHORT).show();
            return true;
        }
        for (TestSpec spec : TEST_SPECS) {
            if (spec.prefKey.equals(key)) {
                launchTest(spec.key);
                return true;
            }
        }
        return false;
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

    private LinearLayout createDialogContainer(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(context, 24), dp(context, 16), dp(context, 24), dp(context, 8));
        return layout;
    }

    private TextView createDialogMessage(Context context, @StringRes int textRes) {
        TextView tv = new TextView(context);
        tv.setText(textRes);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setLineSpacing(dp(context, 3), 1f);
        return tv;
    }

    private void showAudioTestDialog() {
        Context context = requireContext();
        LinearLayout layout = createDialogContainer(context);
        layout.addView(createDialogMessage(context, R.string.diag_audio_prompt));

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowLp.topMargin = dp(context, 18);
        row.setLayoutParams(rowLp);

        TextView speakerBtn = createActionPill(context, R.string.diag_audio_play_speaker, false);
        LinearLayout.LayoutParams spkLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        speakerBtn.setLayoutParams(spkLp);
        speakerBtn.setOnClickListener(v -> playTestTone(false));

        TextView earpieceBtn = createActionPill(context, R.string.diag_audio_play_earpiece, false);
        LinearLayout.LayoutParams earLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        earLp.setMarginStart(dp(context, 10));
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
        if (!mAudioPlaying.compareAndSet(false, true)) {
            return;
        }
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
                    pcm[i] = (short) (Math.sin(2.0 * Math.PI * i * freq / sampleRate) * 16000 * env);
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
                mAudioPlaying.set(false);
            }
        }).start();
    }

    private void showVibrateTestDialog() {
        Context context = requireContext();
        boolean triggered = triggerVibrationPattern(context);

        LinearLayout layout = createDialogContainer(context);
        layout.addView(createDialogMessage(context,
                triggered ? R.string.diag_vibrate_prompt : R.string.diag_vibrate_unavailable));

        TextView replay = createActionPill(context, R.string.diag_vibrate_replay, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(context, 18);
        replay.setLayoutParams(lp);
        replay.setEnabled(triggered);
        replay.setAlpha(triggered ? 1f : 0.45f);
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

    private static boolean triggerVibrationPattern(Context context) {
        Vibrator vibrator = null;
        VibratorManager vm = context.getSystemService(VibratorManager.class);
        if (vm != null) {
            vibrator = vm.getDefaultVibrator();
        }
        if (vibrator == null) {
            vibrator = context.getSystemService(Vibrator.class);
        }
        if (vibrator == null || !vibrator.hasVibrator()) {
            return false;
        }
        try {
            long[] timings = { 0, 120, 100, 180, 100, 260 };
            VibrationEffect effect;
            if (vibrator.hasAmplitudeControl()) {
                int[] amplitudes = { 0, 160, 0, 210, 0, 255 };
                effect = VibrationEffect.createWaveform(timings, amplitudes, -1);
            } else {
                effect = VibrationEffect.createWaveform(timings, -1);
            }
            VibrationAttributes attrs = VibrationAttributes.createForUsage(
                    VibrationAttributes.USAGE_ALARM);
            vibrator.vibrate(effect, attrs);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Vibration test failed", e);
            return false;
        }
    }

    private void showSensorsTestDialog() {
        Context context = requireContext();
        SensorManager sm = context.getSystemService(SensorManager.class);

        LinearLayout container = createDialogContainer(context);
        TextView readout = new TextView(context);
        int cardPad = dp(context, 16);
        readout.setPadding(cardPad, cardPad, cardPad, cardPad);
        readout.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        readout.setTypeface(Typeface.MONOSPACE);
        readout.setLineSpacing(dp(context, 6), 1f);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setShape(GradientDrawable.RECTANGLE);
        cardBg.setCornerRadius(dp(context, 16));
        cardBg.setColor(resolveSurfaceContainerColor(context));
        readout.setBackground(cardBg);
        container.addView(readout);

        final float[] accel = new float[3];
        final float[] gyro = new float[3];
        final float[] prox = new float[] { -1f };
        final float[] light = new float[] { -1f };
        final float[] mag = new float[3];

        final String lAccel = context.getString(R.string.diag_sensor_accel);
        final String lGyro = context.getString(R.string.diag_sensor_gyro);
        final String lMag = context.getString(R.string.diag_sensor_mag);
        final String lLight = context.getString(R.string.diag_sensor_light);
        final String lProx = context.getString(R.string.diag_sensor_prox);
        final String lProxIdle = context.getString(R.string.diag_sensor_prox_idle);

        Runnable updateText = () -> readout.setText(String.format(Locale.US,
                "%s: %6.2f, %6.2f, %6.2f m/s²\n"
                        + "%s: %6.2f, %6.2f, %6.2f rad/s\n"
                        + "%s: %6.1f, %6.1f, %6.1f µT\n"
                        + "%s: %s\n"
                        + "%s: %s",
                lAccel, accel[0], accel[1], accel[2],
                lGyro, gyro[0], gyro[1], gyro[2],
                lMag, mag[0], mag[1], mag[2],
                lLight, light[0] >= 0 ? String.format(Locale.US, "%.1f lx", light[0]) : "--",
                lProx, prox[0] >= 0 ? String.format(Locale.US, "%.1f cm", prox[0]) : lProxIdle));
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
                .setView(container)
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

        LinearLayout layout = createDialogContainer(context);
        layout.addView(createDialogMessage(context, torchCameraId != null
                ? R.string.diag_torch_prompt
                : R.string.diag_torch_unavailable));

        TextView toggleBtn = createActionPill(context, R.string.diag_torch_turn_on, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(context, 18);
        toggleBtn.setLayoutParams(lp);
        boolean available = torchCameraId != null;
        toggleBtn.setEnabled(available);
        toggleBtn.setAlpha(available ? 1f : 0.45f);
        toggleBtn.setOnClickListener(v -> {
            if (cm == null || torchCameraId == null) {
                return;
            }
            boolean nextState = !torchOn[0];
            try {
                cm.setTorchMode(torchCameraId, nextState);
                torchOn[0] = nextState;
                toggleBtn.setText(nextState
                        ? R.string.diag_torch_turn_off
                        : R.string.diag_torch_turn_on);
                styleActionPill(toggleBtn, nextState);
            } catch (Exception e) {
                Log.w(TAG, "Failed to toggle torch", e);
                torchOn[0] = false;
                toggleBtn.setText(R.string.diag_torch_turn_on);
                styleActionPill(toggleBtn, false);
                Toast.makeText(context, R.string.diag_torch_error, Toast.LENGTH_SHORT).show();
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

    private TextView createActionPill(Context context, @StringRes int labelRes, boolean active) {
        TextView tv = new TextView(context);
        tv.setText(labelRes);
        tv.setGravity(Gravity.CENTER);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setMinHeight(dp(context, 46));
        tv.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 12));
        tv.setClickable(true);
        tv.setFocusable(true);
        styleActionPill(tv, active);
        return tv;
    }

    private void styleActionPill(TextView view, boolean active) {
        Context context = view.getContext();
        int fillColor = active
                ? resolvePrimaryColor(context)
                : resolvePrimaryContainerColor(context);
        int textColor = active
                ? resolveOnPrimaryColor(context)
                : resolveOnPrimaryContainerColor(context);
        view.setTextColor(textColor);

        float radius = dp(context, 24);
        GradientDrawable content = new GradientDrawable();
        content.setShape(GradientDrawable.RECTANGLE);
        content.setCornerRadius(radius);
        content.setColor(fillColor);

        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.RECTANGLE);
        mask.setCornerRadius(radius);
        mask.setColor(Color.WHITE);

        int rippleColor = (textColor & 0x00FFFFFF) | 0x26000000;
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask));
    }

    private void saveTestResult(String key, int status) {
        if (mPrefs != null) {
            mPrefs.edit().putInt(key, status).apply();
        }
        refreshTestSummaries();
    }

    private void refreshTestSummaries() {
        int passedCount = 0;

        for (TestSpec spec : TEST_SPECS) {
            Preference pref = findPreference(spec.prefKey);
            if (pref == null) {
                continue;
            }
            int status = mPrefs != null ? mPrefs.getInt(spec.key, STATUS_UNTESTED) : STATUS_UNTESTED;
            int statusRes;
            if (status == STATUS_PASS) {
                passedCount++;
                statusRes = R.string.diag_status_pass;
            } else if (status == STATUS_FAIL) {
                statusRes = R.string.diag_status_fail;
            } else {
                statusRes = R.string.diag_status_untested;
            }
            pref.setSummary(getString(R.string.diag_test_row_summary,
                    getString(statusRes), getString(spec.subtitleRes)));
        }

        if (mTestsCategory != null) {
            mTestsCategory.setTitle(getString(R.string.diag_tests_category_header,
                    getString(R.string.diag_tests_section_title),
                    passedCount, TEST_SPECS.length));
        }
    }

    private void refreshLiveTelemetry() {
        Context context = requireContext();

        // 1. Battery
        if (mBatteryPref != null) {
            Intent batt = context.registerReceiver(null,
                    new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int level = batt != null ? batt.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) : -1;
            int scale = batt != null ? batt.getIntExtra(BatteryManager.EXTRA_SCALE, 100) : 100;
            int pct = (level >= 0 && scale > 0) ? (level * 100 / scale) : 0;
            int tempTenths = batt != null ? batt.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) : 0;
            int voltageMv = batt != null ? batt.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) : 0;
            int status = batt != null ? batt.getIntExtra(BatteryManager.EXTRA_STATUS, -1) : -1;
            int health = batt != null ? batt.getIntExtra(BatteryManager.EXTRA_HEALTH, -1) : -1;
            mBatteryPref.setSummary(String.format(Locale.US, "%d%% · %.1f°C · %s · %d mV · %s",
                    pct, tempTenths / 10f, batteryStatusLabel(context, status),
                    voltageMv, batteryHealthLabel(context, health)));
        }

        // 2. CPU / GPU
        if (mSocPref != null) {
            int littleMhz = readKhzAsMhz("/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq");
            int bigMhz = readKhzAsMhz("/sys/devices/system/cpu/cpu4/cpufreq/scaling_cur_freq");
            mSocPref.setSummary(getString(R.string.diag_cpu_freq_format, littleMhz, bigMhz));
        }

        // 3. RAM & ZRAM
        if (mMemoryPref != null) {
            ActivityManager am = context.getSystemService(ActivityManager.class);
            if (am != null) {
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                double totalGb = mi.totalMem / (1024.0 * 1024.0 * 1024.0);
                double usedGb = (mi.totalMem - mi.availMem) / (1024.0 * 1024.0 * 1024.0);
                long swapMb = PerformanceUtils.getActiveSwapMb();
                mMemoryPref.setSummary(getString(R.string.diag_mem_format,
                        usedGb, totalGb, swapMb));
            }
        }

        // 4. Storage
        if (mStoragePref != null) {
            try {
                StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
                long totalBytes = stat.getTotalBytes();
                long freeBytes = stat.getAvailableBytes();
                long usedBytes = totalBytes - freeBytes;
                double totalGb = totalBytes / (1024.0 * 1024.0 * 1024.0);
                double usedGb = usedBytes / (1024.0 * 1024.0 * 1024.0);
                int pct = totalBytes > 0 ? (int) Math.round((usedBytes * 100.0) / totalBytes) : 0;
                mStoragePref.setSummary(getString(R.string.diag_storage_pct_format,
                        usedGb, totalGb, pct));
            } catch (Exception e) {
                Log.w(TAG, "Failed to query storage stats", e);
            }
        }
    }

    private static int readKhzAsMhz(String path) {
        long val = readLongFile(path);
        return val > 0 ? (int) (val / 1000L) : 0;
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

    private static boolean isNightMode(Context context) {
        int mask = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    @ColorInt
    private static int resolvePrimaryColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_accent1_200
                : android.R.color.system_accent1_600);
    }

    @ColorInt
    private static int resolveOnPrimaryColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_accent1_800
                : android.R.color.system_neutral1_0);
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
    private static int resolveSurfaceContainerColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_neutral1_800
                : android.R.color.system_neutral1_100);
    }

    private static int dp(Context context, float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }
}
