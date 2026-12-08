/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.display;

import android.os.Bundle;
import android.os.RemoteException;
import android.util.Log;

import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.SeekBarPreference;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;

import org.lineageos.settings.R;

import java.util.Locale;

import vendor.lineage.livedisplay.DisplayMode;
import vendor.lineage.livedisplay.FloatRange;
import vendor.lineage.livedisplay.HSIC;
import vendor.lineage.livedisplay.IPictureAdjustment;

public class DisplayColorFragment extends SettingsBasePreferenceFragment
        implements Preference.OnPreferenceChangeListener {

    private static final String TAG = "DisplayColorFragment";
    private static final String KEY_CATEGORY_MODE = "display_color_mode_category";
    private static final String KEY_CATEGORY_PA = "display_color_pa_category";
    private static final String KEY_RESET = "display_pa_reset";
    private static final String KEY_STATUS = "display_color_status";

    private PreferenceCategory mModeCategory;
    private PreferenceCategory mPaCategory;
    private ListPreference mModePref;
    private SeekBarPreference mHuePref;
    private SeekBarPreference mSaturationPref;
    private SeekBarPreference mIntensityPref;
    private SeekBarPreference mContrastPref;
    private Preference mResetPref;
    private Preference mStatusPref;

    private FloatRange mHueRange;
    private FloatRange mSaturationRange;
    private FloatRange mIntensityRange;
    private FloatRange mContrastRange;
    private HSIC mCurrentHsic;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.display_color_settings, rootKey);

        mModeCategory = findPreference(KEY_CATEGORY_MODE);
        mPaCategory = findPreference(KEY_CATEGORY_PA);
        mModePref = findPreference(DisplayColorUtils.PREF_MODE_ID);
        mHuePref = findPreference(DisplayColorUtils.PREF_HUE);
        mSaturationPref = findPreference(DisplayColorUtils.PREF_SATURATION);
        mIntensityPref = findPreference(DisplayColorUtils.PREF_INTENSITY);
        mContrastPref = findPreference(DisplayColorUtils.PREF_CONTRAST);
        mResetPref = findPreference(KEY_RESET);
        mStatusPref = findPreference(KEY_STATUS);

        boolean hasModes = setupDisplayModes();
        boolean hasPa = setupPictureAdjustment();

        if (mStatusPref != null) {
            mStatusPref.setVisible(!hasModes && !hasPa);
        }
    }

    private boolean setupDisplayModes() {
        DisplayMode[] modes = DisplayColorUtils.getDisplayModes();
        if (mModeCategory == null || mModePref == null || modes.length == 0) {
            if (mModeCategory != null) {
                mModeCategory.setVisible(false);
            }
            return false;
        }

        CharSequence[] entries = new CharSequence[modes.length];
        CharSequence[] values = new CharSequence[modes.length];
        for (int i = 0; i < modes.length; i++) {
            entries[i] = mapDisplayModeName(modes[i].name);
            values[i] = String.valueOf(modes[i].id);
        }

        mModePref.setEntries(entries);
        mModePref.setEntryValues(values);

        DisplayMode current = DisplayColorUtils.getCurrentDisplayMode();
        if (current != null) {
            mModePref.setValue(String.valueOf(current.id));
            mModePref.setSummary(mapDisplayModeName(current.name));
        }
        mModePref.setOnPreferenceChangeListener(this);
        return true;
    }

    private boolean setupPictureAdjustment() {
        IPictureAdjustment hal = DisplayColorUtils.getPictureAdjustmentService();
        if (mPaCategory == null || hal == null) {
            if (mPaCategory != null) {
                mPaCategory.setVisible(false);
            }
            return false;
        }

        try {
            mHueRange = hal.getHueRange();
            mSaturationRange = hal.getSaturationRange();
            mIntensityRange = hal.getIntensityRange();
            mContrastRange = hal.getContrastRange();
            mCurrentHsic = hal.getPictureAdjustment();
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to query picture adjustment ranges", e);
            mPaCategory.setVisible(false);
            return false;
        }

        if (mCurrentHsic == null) {
            mPaCategory.setVisible(false);
            return false;
        }

        bindSlider(mHuePref, mHueRange, mCurrentHsic.hue);
        bindSlider(mSaturationPref, mSaturationRange, mCurrentHsic.saturation);
        bindSlider(mIntensityPref, mIntensityRange, mCurrentHsic.intensity);
        bindSlider(mContrastPref, mContrastRange, mCurrentHsic.contrast);

        if (mResetPref != null) {
            mResetPref.setOnPreferenceClickListener(pref -> {
                HSIC reset = DisplayColorUtils.resetPictureAdjustment(requireContext());
                if (reset != null) {
                    mCurrentHsic = reset;
                    updateSliderValue(mHuePref, mHueRange, reset.hue);
                    updateSliderValue(mSaturationPref, mSaturationRange, reset.saturation);
                    updateSliderValue(mIntensityPref, mIntensityRange, reset.intensity);
                    updateSliderValue(mContrastPref, mContrastRange, reset.contrast);
                }
                return true;
            });
        }
        return true;
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        String key = preference.getKey();

        if (DisplayColorUtils.PREF_MODE_ID.equals(key)) {
            int modeId = Integer.parseInt(String.valueOf(newValue));
            if (DisplayColorUtils.setDisplayMode(requireContext(), modeId)) {
                int idx = mModePref.findIndexOfValue(String.valueOf(modeId));
                if (idx >= 0) {
                    mModePref.setSummary(mModePref.getEntries()[idx]);
                }
                refreshPictureAdjustmentFromHal();
                return true;
            }
            return false;
        }

        if (mCurrentHsic == null) {
            return false;
        }

        int progress = (Integer) newValue;
        HSIC updated = new HSIC();
        updated.hue = mCurrentHsic.hue;
        updated.saturation = mCurrentHsic.saturation;
        updated.intensity = mCurrentHsic.intensity;
        updated.contrast = mCurrentHsic.contrast;
        updated.saturationThreshold = mCurrentHsic.saturationThreshold;

        if (DisplayColorUtils.PREF_HUE.equals(key)) {
            updated.hue = progressToValue(progress, mHueRange);
            updateSummary(mHuePref, mHueRange, updated.hue);
        } else if (DisplayColorUtils.PREF_SATURATION.equals(key)) {
            updated.saturation = progressToValue(progress, mSaturationRange);
            updateSummary(mSaturationPref, mSaturationRange, updated.saturation);
        } else if (DisplayColorUtils.PREF_INTENSITY.equals(key)) {
            updated.intensity = progressToValue(progress, mIntensityRange);
            updateSummary(mIntensityPref, mIntensityRange, updated.intensity);
        } else if (DisplayColorUtils.PREF_CONTRAST.equals(key)) {
            updated.contrast = progressToValue(progress, mContrastRange);
            updateSummary(mContrastPref, mContrastRange, updated.contrast);
        } else {
            return false;
        }

        if (DisplayColorUtils.applyPictureAdjustment(requireContext(), updated)) {
            mCurrentHsic = updated;
            return true;
        }
        return false;
    }

    private void refreshPictureAdjustmentFromHal() {
        HSIC latest = DisplayColorUtils.getPictureAdjustment();
        if (latest == null) {
            return;
        }
        mCurrentHsic = latest;
        updateSliderValue(mHuePref, mHueRange, latest.hue);
        updateSliderValue(mSaturationPref, mSaturationRange, latest.saturation);
        updateSliderValue(mIntensityPref, mIntensityRange, latest.intensity);
        updateSliderValue(mContrastPref, mContrastRange, latest.contrast);
    }

    private void bindSlider(SeekBarPreference pref, FloatRange range, float currentValue) {
        if (pref == null) {
            return;
        }
        if (!isRangeValid(range)) {
            pref.setVisible(false);
            return;
        }
        int steps = Math.max(1, Math.round((range.max - range.min) / effectiveStep(range)));
        pref.setMin(0);
        pref.setMax(steps);
        pref.setSeekBarIncrement(1);
        pref.setUpdatesContinuously(false);
        pref.setShowSeekBarValue(false);
        updateSliderValue(pref, range, currentValue);
        pref.setOnPreferenceChangeListener(this);
    }

    private void updateSliderValue(SeekBarPreference pref, FloatRange range, float value) {
        if (pref == null || !isRangeValid(range)) {
            return;
        }
        int steps = Math.max(1, Math.round((range.max - range.min) / effectiveStep(range)));
        int progress = Math.round((value - range.min) / effectiveStep(range));
        pref.setValue(Math.max(0, Math.min(steps, progress)));
        updateSummary(pref, range, value);
    }

    private void updateSummary(SeekBarPreference pref, FloatRange range, float value) {
        if (pref == null || !isRangeValid(range)) {
            return;
        }
        if (effectiveStep(range) >= 1.0f) {
            pref.setSummary(String.format(Locale.US, "%.0f", value));
        } else {
            pref.setSummary(String.format(Locale.US, "%.2f", value));
        }
    }

    private float progressToValue(int progress, FloatRange range) {
        float val = range.min + progress * effectiveStep(range);
        return Math.max(range.min, Math.min(range.max, val));
    }

    private boolean isRangeValid(FloatRange range) {
        return range != null && range.max > range.min;
    }

    private float effectiveStep(FloatRange range) {
        return range.step > 0.0f ? range.step : (range.max - range.min) / 100.0f;
    }

    private String mapDisplayModeName(String rawName) {
        if (rawName == null) {
            return "";
        }
        switch (rawName) {
            case "00default":
                return getString(R.string.display_color_mode_standard);
            case "srgb_d65":
            case "sRGB_d65":
                return getString(R.string.display_color_mode_srgb);
            default:
                return rawName;
        }
    }
}
