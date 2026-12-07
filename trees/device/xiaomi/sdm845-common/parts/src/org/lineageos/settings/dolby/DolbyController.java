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

import androidx.preference.PreferenceManager;

import org.lineageos.settings.dolby.DolbyConstants.DsParam;

import java.util.List;

/** Manages Dolby DAP AudioEffect lifecycle, callbacks, and per-profile preferences. */
public final class DolbyController {

    private static final String TAG = "DolbyController";
    private static final int EFFECT_PRIORITY = 100;
    private static final String PREF_PROFILE_PREFIX = "dolby_profile_";

    private static volatile DolbyController sInstance;

    private final Context mContext;
    private final AudioManager mAudioManager;
    private final Handler mHandler;
    private DolbyAudioEffect mEffect;
    private boolean mCallbacksRegistered;

    private final AudioPlaybackCallback mPlaybackCallback = new AudioPlaybackCallback() {
        @Override
        public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
            for (AudioPlaybackConfiguration cfg : configs) {
                if (cfg.getPlayerState() == AudioPlaybackConfiguration.PLAYER_STATE_STARTED) {
                    applyCurrentProfile();
                    return;
                }
            }
        }
    };

    private final AudioDeviceCallback mAudioDeviceCallback = new AudioDeviceCallback() {
        @Override
        public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
            applyCurrentProfile();
        }

        @Override
        public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
            applyCurrentProfile();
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

    public synchronized boolean isAvailable() {
        return ensureEffect() != null;
    }

    public synchronized void applySavedSettings() {
        boolean enabled = PreferenceManager.getDefaultSharedPreferences(mContext)
                .getBoolean(DolbyConstants.PREF_ENABLE, true);
        DolbyAudioEffect effect = ensureEffect();
        if (effect == null) {
            return;
        }
        effect.setDsOn(enabled);
        setCallbacksRegistered(enabled);
        if (!enabled) {
            return;
        }
        for (int profile = 0; profile < DolbyConstants.PROFILE_COUNT; profile++) {
            effect.resetProfileSpecificSettings(profile);
            restoreProfileSettings(profile);
        }
        applyCurrentProfile();
    }

    public synchronized void release() {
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
        DolbyAudioEffect effect = ensureEffect();
        return effect != null && effect.isDsOn();
    }

    public synchronized void setDsOn(boolean enabled) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect == null) {
            return;
        }
        effect.setDsOn(enabled);
        setCallbacksRegistered(enabled);
        if (enabled) {
            applyCurrentProfile();
        }
    }

    public synchronized int getProfile() {
        DolbyAudioEffect effect = ensureEffect();
        if (effect == null) {
            return Integer.parseInt(DolbyConstants.DEFAULT_PROFILE);
        }
        return effect.getProfile();
    }

    public synchronized void setProfile(int profile) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect != null) {
            effect.setProfile(profile);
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
        DolbyAudioEffect effect = ensureEffect();
        if (effect == null || TextUtils.isEmpty(value)) {
            return;
        }
        String[] parts = value.split(",");
        int[] gains = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            gains[i] = Integer.parseInt(parts[i].trim());
        }
        effect.setDapParameter(DsParam.GEQ_BAND_GAINS, gains, profile);
    }

    public synchronized int getIeqPreset(int profile) {
        DolbyAudioEffect effect = ensureEffect();
        return effect != null ? effect.getDapParameterInt(DsParam.IEQ_PRESET, profile) : 0;
    }

    public synchronized void setIeqPreset(int value, int profile) {
        DolbyAudioEffect effect = ensureEffect();
        if (effect != null) {
            effect.setDapParameter(DsParam.IEQ_PRESET, value, profile);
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
        }
    }

    public SharedPreferences getProfilePrefs(int profile) {
        return mContext.getSharedPreferences(PREF_PROFILE_PREFIX + profile, Context.MODE_PRIVATE);
    }

    private void applyCurrentProfile() {
        String value = PreferenceManager.getDefaultSharedPreferences(mContext)
                .getString(DolbyConstants.PREF_PROFILE, DolbyConstants.DEFAULT_PROFILE);
        setProfile(Integer.parseInt(value));
    }

    private void restoreProfileSettings(int profile) {
        SharedPreferences prefs = getProfilePrefs(profile);
        String savedPreset = prefs.getString(DolbyConstants.PREF_PRESET, null);
        if (!TextUtils.isEmpty(savedPreset)) {
            setPreset(savedPreset, profile);
        }
        String savedIeq = prefs.getString(DolbyConstants.PREF_IEQ, null);
        if (!TextUtils.isEmpty(savedIeq)) {
            setIeqPreset(Integer.parseInt(savedIeq), profile);
        }
        if (prefs.contains(DolbyConstants.PREF_HP_VIRTUALIZER)) {
            setHeadphoneVirtEnabled(
                    prefs.getBoolean(DolbyConstants.PREF_HP_VIRTUALIZER, false), profile);
        }
        if (prefs.contains(DolbyConstants.PREF_SPK_VIRTUALIZER)) {
            setSpeakerVirtEnabled(
                    prefs.getBoolean(DolbyConstants.PREF_SPK_VIRTUALIZER, false), profile);
        }
        String savedStereo = prefs.getString(DolbyConstants.PREF_STEREO, null);
        if (!TextUtils.isEmpty(savedStereo)) {
            setStereoWideningAmount(Integer.parseInt(savedStereo), profile);
        }
        String savedDialogue = prefs.getString(DolbyConstants.PREF_DIALOGUE, null);
        if (!TextUtils.isEmpty(savedDialogue)) {
            setDialogueEnhancerAmount(Integer.parseInt(savedDialogue), profile);
        }
        if (prefs.contains(DolbyConstants.PREF_BASS)) {
            setBassEnhancerEnabled(prefs.getBoolean(DolbyConstants.PREF_BASS, false), profile);
        }
        if (prefs.contains(DolbyConstants.PREF_VOLUME)) {
            setVolumeLevelerEnabled(prefs.getBoolean(DolbyConstants.PREF_VOLUME, false), profile);
        }
    }

    private DolbyAudioEffect ensureEffect() {
        if (mEffect != null && mEffect.hasControl()) {
            return mEffect;
        }
        if (mEffect != null) {
            mEffect.release();
            mEffect = null;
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
