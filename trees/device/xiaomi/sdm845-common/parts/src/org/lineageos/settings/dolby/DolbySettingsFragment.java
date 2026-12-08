/*
 * Copyright (C) 2023-2024 Paranoid Android
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.dolby;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import android.widget.CompoundButton;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.MainSwitchPreference;
import com.android.settingslib.widget.SettingsBasePreferenceFragment;

import org.lineageos.settings.R;

/** PixelOS Material 3 settings UI for Dolby Atmos integrated under Sound & vibration. */
public class DolbySettingsFragment extends SettingsBasePreferenceFragment implements
        Preference.OnPreferenceChangeListener,
        Preference.OnPreferenceClickListener,
        CompoundButton.OnCheckedChangeListener {

    private static final String TAG = "DolbySettingsFragment";
    private static final String KEY_STATUS = "dolby_status";

    private MainSwitchPreference mSwitchBar;
    private Preference mStatusPref;
    private ListPreference mProfilePref;
    private ListPreference mPresetPref;
    private ListPreference mIeqPref;
    private SwitchPreferenceCompat mSpkVirtPref;
    private SwitchPreferenceCompat mHpVirtPref;
    private ListPreference mStereoPref;
    private ListPreference mDialoguePref;
    private SwitchPreferenceCompat mBassPref;
    private SwitchPreferenceCompat mVolumePref;
    private Preference mResetPref;

    private DolbyController mController;
    private boolean mAvailable;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.dolby_settings, rootKey);
        mController = DolbyController.getInstance(requireContext());

        mSwitchBar = findPreference(DolbyConstants.PREF_ENABLE);
        mStatusPref = findPreference(KEY_STATUS);
        mProfilePref = findPreference(DolbyConstants.PREF_PROFILE);
        mPresetPref = findPreference(DolbyConstants.PREF_PRESET);
        mIeqPref = findPreference(DolbyConstants.PREF_IEQ);
        mSpkVirtPref = findPreference(DolbyConstants.PREF_SPK_VIRTUALIZER);
        mHpVirtPref = findPreference(DolbyConstants.PREF_HP_VIRTUALIZER);
        mStereoPref = findPreference(DolbyConstants.PREF_STEREO);
        mDialoguePref = findPreference(DolbyConstants.PREF_DIALOGUE);
        mBassPref = findPreference(DolbyConstants.PREF_BASS);
        mVolumePref = findPreference(DolbyConstants.PREF_VOLUME);
        mResetPref = findPreference(DolbyConstants.PREF_RESET);

        mAvailable = mController.isAvailable();
        if (mStatusPref != null) {
            mStatusPref.setVisible(!mAvailable);
        }

        if (mSwitchBar != null) {
            mSwitchBar.addOnSwitchChangeListener(this);
            mSwitchBar.setEnabled(mAvailable);
        }

        Preference[] changePrefs = {
            mProfilePref, mPresetPref, mIeqPref, mSpkVirtPref,
            mHpVirtPref, mStereoPref, mDialoguePref, mBassPref, mVolumePref
        };
        for (Preference pref : changePrefs) {
            if (pref != null) {
                pref.setOnPreferenceChangeListener(this);
            }
        }
        if (mResetPref != null) {
            mResetPref.setOnPreferenceClickListener(this);
        }

        updatePreferences();
    }

    @Override
    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
        if (!mAvailable) {
            return;
        }
        mController.setDsOn(isChecked);
        DolbyService.syncState(requireContext());
        updatePreferences();
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        if (!mAvailable) {
            return false;
        }
        String key = preference.getKey();
        try {
            if (DolbyConstants.PREF_PROFILE.equals(key)) {
                mController.setProfile(Integer.parseInt(String.valueOf(newValue)));
                updateProfileSpecificPrefs(true);
                return true;
            }
            int profile = mController.getProfile();
            SharedPreferences.Editor editor = mController.getProfilePrefs(profile).edit();

            if (DolbyConstants.PREF_PRESET.equals(key)) {
                String val = String.valueOf(newValue);
                mController.setPreset(val, profile);
                editor.putString(DolbyConstants.PREF_PRESET, val).apply();
                return true;
            }
            if (DolbyConstants.PREF_IEQ.equals(key)) {
                String val = String.valueOf(newValue);
                mController.setIeqPreset(Integer.parseInt(val), profile);
                editor.putString(DolbyConstants.PREF_IEQ, val).apply();
                return true;
            }
            if (DolbyConstants.PREF_SPK_VIRTUALIZER.equals(key)) {
                boolean val = Boolean.TRUE.equals(newValue);
                mController.setSpeakerVirtEnabled(val, profile);
                editor.putBoolean(DolbyConstants.PREF_SPK_VIRTUALIZER, val).apply();
                return true;
            }
            if (DolbyConstants.PREF_HP_VIRTUALIZER.equals(key)) {
                boolean val = Boolean.TRUE.equals(newValue);
                mController.setHeadphoneVirtEnabled(val, profile);
                editor.putBoolean(DolbyConstants.PREF_HP_VIRTUALIZER, val).apply();
                return true;
            }
            if (DolbyConstants.PREF_STEREO.equals(key)) {
                String val = String.valueOf(newValue);
                mController.setStereoWideningAmount(Integer.parseInt(val), profile);
                editor.putString(DolbyConstants.PREF_STEREO, val).apply();
                return true;
            }
            if (DolbyConstants.PREF_DIALOGUE.equals(key)) {
                String val = String.valueOf(newValue);
                mController.setDialogueEnhancerAmount(Integer.parseInt(val), profile);
                editor.putString(DolbyConstants.PREF_DIALOGUE, val).apply();
                return true;
            }
            if (DolbyConstants.PREF_BASS.equals(key)) {
                boolean val = Boolean.TRUE.equals(newValue);
                mController.setBassEnhancerEnabled(val, profile);
                editor.putBoolean(DolbyConstants.PREF_BASS, val).apply();
                return true;
            }
            if (DolbyConstants.PREF_VOLUME.equals(key)) {
                boolean val = Boolean.TRUE.equals(newValue);
                mController.setVolumeLevelerEnabled(val, profile);
                editor.putBoolean(DolbyConstants.PREF_VOLUME, val).apply();
                return true;
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to update Dolby preference " + key, e);
            return false;
        }
        return false;
    }

    @Override
    public boolean onPreferenceClick(Preference preference) {
        if (!DolbyConstants.PREF_RESET.equals(preference.getKey()) || !mAvailable) {
            return false;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.dolby_reset_profile_title)
                .setMessage(R.string.dolby_reset_profile_message)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    mController.resetCurrentProfile();
                    updateProfileSpecificPrefs(true);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        return true;
    }

    private void updatePreferences() {
        boolean dsOn = mAvailable && mController.getDsOn();
        if (mSwitchBar != null) {
            mSwitchBar.setChecked(dsOn);
        }
        if (mProfilePref != null) {
            mProfilePref.setEnabled(dsOn);
            if (dsOn) {
                mProfilePref.setValue(String.valueOf(mController.getProfile()));
            }
        }
        updateProfileSpecificPrefs(dsOn);
    }

    private void updateProfileSpecificPrefs(boolean dsOn) {
        Preference[] deps = {
            mPresetPref, mIeqPref, mSpkVirtPref, mHpVirtPref,
            mStereoPref, mDialoguePref, mBassPref, mVolumePref, mResetPref
        };
        for (Preference pref : deps) {
            if (pref != null) {
                pref.setEnabled(dsOn);
            }
        }
        if (!dsOn) {
            return;
        }
        try {
            int profile = mController.getProfile();
            if (mPresetPref != null) {
                String currentGeq = mController.getPreset(profile);
                if (mPresetPref.findIndexOfValue(currentGeq) >= 0) {
                    mPresetPref.setValue(currentGeq);
                } else {
                    mPresetPref.setValueIndex(0);
                }
            }
            if (mIeqPref != null) {
                mIeqPref.setValue(String.valueOf(mController.getIeqPreset(profile)));
            }
            if (mSpkVirtPref != null) {
                mSpkVirtPref.setChecked(mController.getSpeakerVirtEnabled(profile));
            }
            if (mHpVirtPref != null) {
                mHpVirtPref.setChecked(mController.getHeadphoneVirtEnabled(profile));
            }
            if (mStereoPref != null) {
                mStereoPref.setValue(String.valueOf(mController.getStereoWideningAmount(profile)));
            }
            if (mDialoguePref != null) {
                mDialoguePref.setValue(String.valueOf(mController.getDialogueEnhancerAmount(profile)));
            }
            if (mBassPref != null) {
                mBassPref.setChecked(mController.getBassEnhancerEnabled(profile));
            }
            if (mVolumePref != null) {
                mVolumePref.setChecked(mController.getVolumeLevelerEnabled(profile));
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to read current Dolby parameters", e);
        }
    }
}
