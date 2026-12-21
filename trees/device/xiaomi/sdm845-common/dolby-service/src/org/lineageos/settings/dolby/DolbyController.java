/*
 * Copyright (C) 2023-2024 Paranoid Android
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.dolby;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioManager.AudioPlaybackCallback;
import android.media.AudioPlaybackConfiguration;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;

import org.lineageos.settings.dolby.DolbyConstants.DsParam;

import java.util.List;

/**
 * Owns the Session 0 Dolby DAP AudioEffect, audio callbacks, and tuning preferences
 * inside the isolated zero-UI persistent daemon process.
 */
public final class DolbyController {

    private static final String TAG = "DolbyController";
    private static final int EFFECT_PRIORITY = 100;
    private static final String PREF_MAIN = "dolby_prefs";
    private static final String PREF_PROFILE_PREFIX = "dolby_profile_";
    private static final long APPLY_PROFILE_DEBOUNCE_MS = 150L;
    private static final long INIT_RETRY_DELAY_MS = 2000L;
    private static final int MAX_INIT_RETRIES = 5;

    private static volatile DolbyController sInstance;

    private final Context mContext;
    private final AudioManager mAudioManager;
    private final Handler mHandler;
    private DolbyAudioEffect mEffect;
    private boolean mActive;
    private boolean mEffectConfigured;
    private boolean mCallbacksRegistered;
    private int mInitRetryCount;

    private final Runnable mApplyProfileRunnable = this::applyCurrentProfileIfActive;
    private final Runnable mInitRetryRunnable = this::retryInitialize;

    private final AudioPlaybackCallback mPlaybackCallback = new AudioPlaybackCallback() {
        @Override
        public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
            for (AudioPlaybackConfiguration cfg : configs) {
                if (cfg.getPlayerState() == AudioPlaybackConfiguration.PLAYER_STATE_STARTED) {
                    scheduleApplyCurrentProfile();
                    return;
                }
            }
        }
    };

    private final AudioDeviceCallback mAudioDeviceCallback = new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
            scheduleApplyCurrentProfile();
        }

        @Override
        public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
            scheduleApplyCurrentProfile();
        }
    };

    private DolbyController(Context context) {
        mContext = context.getApplicationContext();
        mAudioManager = mContext.getSystemService(AudioManager.class);
        mHandler = new Handler(Looper.getMainLooper());
    }

    public static DolbyController getInstance(Context context) {
        DolbyController inst = sInstance;
        if (inst == null) {
            synchronized (DolbyController.class) {
                inst = sInstance;
                if (inst == null) {
                    inst = new DolbyController(context);
                    sInstance = inst;
                }
            }
        }
        return inst;
    }

    private synchronized void retryInitialize() {
        if (mActive) {
            initialize();
        }
    }

    /** Activates Dolby DAP and restores all saved profile settings once per effect lifetime. */
    public synchronized void initialize() {
        mActive = true;
        mHandler.removeCallbacks(mInitRetryRunnable);
        DolbyAudioEffect effect = ensureEffect();
        if (effect == null) {
            if (mInitRetryCount < MAX_INIT_RETRIES) {
                mInitRetryCount++;
                Log.w(TAG, "Dolby AudioEffect not ready, scheduling retry "
                        + mInitRetryCount + "/" + MAX_INIT_RETRIES);
                mHandler.postDelayed(mInitRetryRunnable, INIT_RETRY_DELAY_MS);
            }
            return;
        }
        mInitRetryCount = 0;
        if (mEffectConfigured && effect.isDsOn()) {
            setCallbacksRegistered(true);
            return;
        }
        try {
            effect.setDsOn(true);
            for (int profile = 0; profile < DolbyConstants.PROFILE_COUNT; profile++) {
                effect.resetProfileSpecificSettings(profile);
                restoreProfileSettings(profile);
            }
            applyCurrentProfileLocked(effect);
            setCallbacksRegistered(true);
            mEffectConfigured = true;
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to initialize Dolby AudioEffect", e);
            mEffectConfigured = false;
        }
    }

    public synchronized boolean isAvailable() {
        return ensureEffect() != null;
    }

    public synchronized void release() {
        mActive = false;
        mEffectConfigured = false;
        mInitRetryCount = 0;
        mHandler.removeCallbacks(mApplyProfileRunnable);
        mHandler.removeCallbacks(mInitRetryRunnable);
        setCallbacksRegistered(false);
        if (mEffect != null) {
            try {
                mEffect.setDsOn(false);
            } catch (RuntimeException e) {
                Log.w(TAG, "Failed to disable effect before release", e);
            }
            mEffect.release();
            mEffect = null;
        }
    }

    public synchronized boolean getDsOn() {
        if (!mActive) {
            return false;
        }
        DolbyAudioEffect effect = ensureEffect();
        return effect != null && effect.isDsOn();
    }

    public synchronized void setDsOn(boolean enabled) {
        if (!enabled) {
            release();
            return;
        }
        initialize();
    }

    public synchronized int getProfile() {
        DolbyAudioEffect effect = ensureEffect();
        if (effect == null) {
            return getSavedProfile();
        }
        return effect.getProfile();
    }

    public synchronized void setProfile(int profile) {
        int clamped = clampProfile(profile);
        getMainPrefs().edit().putString(DolbyConstants.PREF_PROFILE, String.valueOf(clamped))
                .apply();
        DolbyAudioEffect effect = ensureEffect();
        if (effect != null) {
            effect.setProfile(clamped);
        }
    }

    public synchronized void resetCurrentProfile() {
        DolbyAudioEffect effect = ensureEffect();
        if (effect == null) {
            return;
        }
        int profile = effect.getProfile();
        effect.resetProfileSpecificSettings(profile);
        mContext.deleteSharedPreferences(PREF_PROFILE_PREFIX + profile);
    }

    public synchronized String getPreset(int profile) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect == null) {
            return "";
        }
        int[] gains = effect.getDapParameter(DsParam.GEQ_BAND_GAINS, profile);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < gains.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(gains[i]);
        }
        return sb.toString();
    }

    public synchronized void setPreset(String value, int profile) {
        if (TextUtils.isEmpty(value)) {
            return;
        }
        if (applyPresetLocked(value, profile)) {
            getProfilePrefs(profile).edit().putString(DolbyConstants.PREF_PRESET, value).apply();
        }
    }

    public synchronized int getIeqPreset(int profile) {
        DolbyAudioEffect effect = ensureEffect();
        return effect != null ? effect.getDapParameterInt(DsParam.IEQ_PRESET, profile) : 0;
    }

    public synchronized void setIeqPreset(int value, int profile) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect != null) {
            effect.setDapParameter(DsParam.IEQ_PRESET, value, profile);
            getProfilePrefs(profile).edit()
                    .putString(DolbyConstants.PREF_IEQ, String.valueOf(value)).apply();
        }
    }

    public synchronized boolean getHeadphoneVirtEnabled(int profile) {
        DolbyAudioEffect effect = ensureEffect();
        return effect != null && effect.getDapParameterBool(DsParam.HEADPHONE_VIRTUALIZER, profile);
    }

    public synchronized void setHeadphoneVirtEnabled(boolean enabled, int profile) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect != null) {
            effect.setDapParameter(DsParam.HEADPHONE_VIRTUALIZER, enabled, profile);
            getProfilePrefs(profile).edit()
                    .putBoolean(DolbyConstants.PREF_HP_VIRTUALIZER, enabled).apply();
        }
    }

    public synchronized boolean getSpeakerVirtEnabled(int profile) {
        DolbyAudioEffect effect = ensureEffect();
        return effect != null && effect.getDapParameterBool(DsParam.SPEAKER_VIRTUALIZER, profile);
    }

    public synchronized void setSpeakerVirtEnabled(boolean enabled, int profile) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect != null) {
            effect.setDapParameter(DsParam.SPEAKER_VIRTUALIZER, enabled, profile);
            getProfilePrefs(profile).edit()
                    .putBoolean(DolbyConstants.PREF_SPK_VIRTUALIZER, enabled).apply();
        }
    }

    public synchronized boolean getBassEnhancerEnabled(int profile) {
        DolbyAudioEffect effect = ensureEffect();
        return effect != null && effect.getDapParameterBool(DsParam.BASS_ENHANCER_ENABLE, profile);
    }

    public synchronized void setBassEnhancerEnabled(boolean enabled, int profile) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect != null) {
            effect.setDapParameter(DsParam.BASS_ENHANCER_ENABLE, enabled, profile);
            getProfilePrefs(profile).edit()
                    .putBoolean(DolbyConstants.PREF_BASS, enabled).apply();
        }
    }

    public synchronized boolean getVolumeLevelerEnabled(int profile) {
        DolbyAudioEffect effect = ensureEffect();
        return effect != null && effect.getDapParameterBool(DsParam.VOLUME_LEVELER_ENABLE, profile);
    }

    public synchronized void setVolumeLevelerEnabled(boolean enabled, int profile) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect != null) {
            effect.setDapParameter(DsParam.VOLUME_LEVELER_ENABLE, enabled, profile);
            getProfilePrefs(profile).edit()
                    .putBoolean(DolbyConstants.PREF_VOLUME, enabled).apply();
        }
    }

    public synchronized int getStereoWideningAmount(int profile) {
        DolbyAudioEffect effect = ensureEffect();
        return effect != null
                ? effect.getDapParameterInt(DsParam.STEREO_WIDENING_AMOUNT, profile) : 4;
    }

    public synchronized void setStereoWideningAmount(int value, int profile) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect != null) {
            effect.setDapParameter(DsParam.STEREO_WIDENING_AMOUNT, value, profile);
            getProfilePrefs(profile).edit()
                    .putString(DolbyConstants.PREF_STEREO, String.valueOf(value)).apply();
        }
    }

    public synchronized int getDialogueEnhancerAmount(int profile) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect == null) {
            return 0;
        }
        if (!effect.getDapParameterBool(DsParam.DIALOGUE_ENHANCER_ENABLE, profile)) {
            return 0;
        }
        return effect.getDapParameterInt(DsParam.DIALOGUE_ENHANCER_AMOUNT, profile);
    }

    public synchronized void setDialogueEnhancerAmount(int value, int profile) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect != null) {
            effect.setDapParameter(DsParam.DIALOGUE_ENHANCER_ENABLE, value > 0, profile);
            effect.setDapParameter(DsParam.DIALOGUE_ENHANCER_AMOUNT, value, profile);
            getProfilePrefs(profile).edit()
                    .putString(DolbyConstants.PREF_DIALOGUE, String.valueOf(value)).apply();
        }
    }

    private SharedPreferences getMainPrefs() {
        return mContext.getSharedPreferences(PREF_MAIN, Context.MODE_PRIVATE);
    }

    private SharedPreferences getProfilePrefs(int profile) {
        return mContext.getSharedPreferences(PREF_PROFILE_PREFIX + profile, Context.MODE_PRIVATE);
    }

    private int getSavedProfile() {
        String value = getMainPrefs().getString(
                DolbyConstants.PREF_PROFILE, DolbyConstants.DEFAULT_PROFILE);
        try {
            return clampProfile(Integer.parseInt(value));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int clampProfile(int profile) {
        if (profile < 0 || profile >= DolbyConstants.PROFILE_COUNT) {
            return 0;
        }
        return profile;
    }

    private void scheduleApplyCurrentProfile() {
        mHandler.removeCallbacks(mApplyProfileRunnable);
        mHandler.postDelayed(mApplyProfileRunnable, APPLY_PROFILE_DEBOUNCE_MS);
    }

    private synchronized void applyCurrentProfileIfActive() {
        if (!mActive) {
            return;
        }
        DolbyAudioEffect effect = ensureEffect();
        if (effect == null) {
            return;
        }
        if (!mEffectConfigured) {
            initialize();
            return;
        }
        try {
            applyCurrentProfileLocked(effect);
        } catch (RuntimeException e) {
            Log.w(TAG, "Failed to reapply Dolby profile on audio event", e);
        }
    }

    private void applyCurrentProfileLocked(DolbyAudioEffect effect) {
        effect.setProfile(getSavedProfile());
    }

    private boolean applyPresetLocked(String value, int profile) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect == null || TextUtils.isEmpty(value)) {
            return false;
        }
        String[] parts = value.split(",");
        int[] gains = new int[parts.length];
        try {
            for (int i = 0; i < parts.length; i++) {
                gains[i] = Integer.parseInt(parts[i].trim());
            }
        } catch (NumberFormatException e) {
            Log.w(TAG, "Ignoring malformed GEQ preset: " + value, e);
            return false;
        }
        effect.setDapParameter(DsParam.GEQ_BAND_GAINS, gains, profile);
        return true;
    }

    private void restoreProfileSettings(int profile) {
        DolbyAudioEffect effect = mEffect;
        if (effect == null) {
            return;
        }
        SharedPreferences prefs = getProfilePrefs(profile);
        String savedPreset = prefs.getString(DolbyConstants.PREF_PRESET, null);
        if (!TextUtils.isEmpty(savedPreset)) {
            applyPresetLocked(savedPreset, profile);
        }
        String savedIeq = prefs.getString(DolbyConstants.PREF_IEQ, null);
        if (!TextUtils.isEmpty(savedIeq)) {
            try {
                effect.setDapParameter(DsParam.IEQ_PRESET, Integer.parseInt(savedIeq), profile);
            } catch (NumberFormatException ignored) {
            }
        }
        if (prefs.contains(DolbyConstants.PREF_HP_VIRTUALIZER)) {
            effect.setDapParameter(DsParam.HEADPHONE_VIRTUALIZER,
                    prefs.getBoolean(DolbyConstants.PREF_HP_VIRTUALIZER, false), profile);
        }
        if (prefs.contains(DolbyConstants.PREF_SPK_VIRTUALIZER)) {
            effect.setDapParameter(DsParam.SPEAKER_VIRTUALIZER,
                    prefs.getBoolean(DolbyConstants.PREF_SPK_VIRTUALIZER, false), profile);
        }
        String savedStereo = prefs.getString(DolbyConstants.PREF_STEREO, null);
        if (!TextUtils.isEmpty(savedStereo)) {
            try {
                effect.setDapParameter(DsParam.STEREO_WIDENING_AMOUNT,
                        Integer.parseInt(savedStereo), profile);
            } catch (NumberFormatException ignored) {
            }
        }
        String savedDialogue = prefs.getString(DolbyConstants.PREF_DIALOGUE, null);
        if (!TextUtils.isEmpty(savedDialogue)) {
            try {
                int amount = Integer.parseInt(savedDialogue);
                effect.setDapParameter(DsParam.DIALOGUE_ENHANCER_ENABLE, amount > 0, profile);
                effect.setDapParameter(DsParam.DIALOGUE_ENHANCER_AMOUNT, amount, profile);
            } catch (NumberFormatException ignored) {
            }
        }
        if (prefs.contains(DolbyConstants.PREF_BASS)) {
            effect.setDapParameter(DsParam.BASS_ENHANCER_ENABLE,
                    prefs.getBoolean(DolbyConstants.PREF_BASS, false), profile);
        }
        if (prefs.contains(DolbyConstants.PREF_VOLUME)) {
            effect.setDapParameter(DsParam.VOLUME_LEVELER_ENABLE,
                    prefs.getBoolean(DolbyConstants.PREF_VOLUME, false), profile);
        }
    }

    private DolbyAudioEffect ensureEffect() {
        if (mEffect != null && mEffect.hasControl()) {
            return mEffect;
        }
        if (mEffect != null) {
            mEffect.release();
            mEffect = null;
            mEffectConfigured = false;
        }
        try {
            mEffect = new DolbyAudioEffect(EFFECT_PRIORITY, 0);
        } catch (RuntimeException e) {
            Log.e(TAG, "Dolby AudioEffect unavailable", e);
            mEffect = null;
        }
        return mEffect;
    }

    private void setCallbacksRegistered(boolean register) {
        if (mCallbacksRegistered == register || mAudioManager == null) {
            return;
        }
        mCallbacksRegistered = register;
        if (register) {
            mAudioManager.registerAudioPlaybackCallback(mPlaybackCallback, mHandler);
            mAudioManager.registerAudioDeviceCallback(mAudioDeviceCallback, mHandler);
        } else {
            mAudioManager.unregisterAudioPlaybackCallback(mPlaybackCallback);
            mAudioManager.unregisterAudioDeviceCallback(mAudioDeviceCallback);
        }
    }
}
