/*
 * Copyright (C) 2023-2024 Paranoid Android
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.dolby;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.os.RemoteException;
import android.os.UserHandle;
import android.util.Log;
import android.widget.CompoundButton;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.MainSwitchPreference;

import org.lineageos.settings.R;
import org.lineageos.settings.widget.PartsBasePreferenceFragment;

/** PixelOS Material 3 settings UI for Dolby Atmos integrated under Sound & vibration. */
public class DolbySettingsFragment extends PartsBasePreferenceFragment implements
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

    private IDolbyService mService;
    private boolean mBound;
    private boolean mDaemonInstalled;
    private boolean mUnavailable;
    private boolean mUpdatingUi;

    private final ServiceConnection mConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (!isAdded() || !mBound) {
                return;
            }
            mService = IDolbyService.Stub.asInterface(binder);
            onDaemonConnected();
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            mService = null;
            if (isAdded()) {
                setTuningEnabled(false);
            }
        }
    };

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.dolby_settings, rootKey);
        Context context = requireContext();
        mDaemonInstalled = DolbyClient.isDaemonInstalled(context);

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

        if (mStatusPref != null) {
            mStatusPref.setVisible(!mDaemonInstalled);
        }
        if (mSwitchBar != null) {
            mSwitchBar.addOnSwitchChangeListener(this);
            mSwitchBar.setEnabled(mDaemonInstalled);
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

        boolean enabled = mDaemonInstalled && DolbyClient.isEnabledPref(context);
        setSwitchChecked(enabled);
        setTuningEnabled(false);
    }

    @Override
    public void onStart() {
        super.onStart();
        if (mDaemonInstalled && DolbyClient.isEnabledPref(requireContext())) {
            connectService();
        } else {
            setSwitchChecked(false);
            setTuningEnabled(false);
        }
    }

    @Override
    public void onStop() {
        disconnectService();
        super.onStop();
    }

    @Override
    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
        if (mUpdatingUi || !mDaemonInstalled || mUnavailable) {
            return;
        }
        Context context = requireContext();
        DolbyClient.setEnabledPref(context, isChecked);
        if (isChecked) {
            connectService();
        } else {
            disableAndShutdownDaemon(context);
        }
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        if (mService == null || mUnavailable) {
            return false;
        }
        String key = preference.getKey();
        try {
            if (DolbyConstants.PREF_PROFILE.equals(key)) {
                mService.setProfile(Integer.parseInt(String.valueOf(newValue)));
                refreshProfileSpecificPrefs();
                return true;
            }
            int profile = mService.getProfile();
            if (DolbyConstants.PREF_PRESET.equals(key)) {
                mService.setPreset(String.valueOf(newValue), profile);
                return true;
            }
            if (DolbyConstants.PREF_IEQ.equals(key)) {
                mService.setIeqPreset(Integer.parseInt(String.valueOf(newValue)), profile);
                return true;
            }
            if (DolbyConstants.PREF_SPK_VIRTUALIZER.equals(key)) {
                mService.setSpeakerVirtEnabled(Boolean.TRUE.equals(newValue), profile);
                return true;
            }
            if (DolbyConstants.PREF_HP_VIRTUALIZER.equals(key)) {
                mService.setHeadphoneVirtEnabled(Boolean.TRUE.equals(newValue), profile);
                return true;
            }
            if (DolbyConstants.PREF_STEREO.equals(key)) {
                mService.setStereoWideningAmount(
                        Integer.parseInt(String.valueOf(newValue)), profile);
                return true;
            }
            if (DolbyConstants.PREF_DIALOGUE.equals(key)) {
                mService.setDialogueEnhancerAmount(
                        Integer.parseInt(String.valueOf(newValue)), profile);
                return true;
            }
            if (DolbyConstants.PREF_BASS.equals(key)) {
                mService.setBassEnhancerEnabled(Boolean.TRUE.equals(newValue), profile);
                return true;
            }
            if (DolbyConstants.PREF_VOLUME.equals(key)) {
                mService.setVolumeLevelerEnabled(Boolean.TRUE.equals(newValue), profile);
                return true;
            }
        } catch (RemoteException | RuntimeException e) {
            Log.e(TAG, "Failed to update Dolby preference " + key, e);
            return false;
        }
        return false;
    }

    @Override
    public boolean onPreferenceClick(Preference preference) {
        if (!DolbyConstants.PREF_RESET.equals(preference.getKey()) || mService == null) {
            return false;
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.dolby_reset_profile_title)
                .setMessage(R.string.dolby_reset_profile_message)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    if (mService == null) {
                        return;
                    }
                    try {
                        mService.resetCurrentProfile();
                        refreshProfileSpecificPrefs();
                    } catch (RemoteException | RuntimeException e) {
                        Log.e(TAG, "Failed to reset Dolby profile", e);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
        return true;
    }

    private void connectService() {
        Context context = requireContext();
        if (!DolbyClient.setDaemonPackageEnabled(context, true)) {
            markUnavailable();
            return;
        }
        try {
            context.startServiceAsUser(DolbyClient.serviceIntent(), UserHandle.CURRENT);
            if (!mBound) {
                mBound = context.bindServiceAsUser(
                        DolbyClient.serviceIntent(),
                        mConnection,
                        Context.BIND_AUTO_CREATE,
                        UserHandle.CURRENT);
                if (!mBound) {
                    markUnavailable();
                }
            } else if (mService != null) {
                onDaemonConnected();
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "Failed to connect to XiaomiDolbyService", e);
            markUnavailable();
        }
    }

    private void disconnectService() {
        if (mBound) {
            Context context = getContext();
            if (context != null) {
                try {
                    context.unbindService(mConnection);
                } catch (IllegalArgumentException ignored) {
                }
            }
            mBound = false;
        }
        mService = null;
    }

    private void disableAndShutdownDaemon(Context context) {
        if (mService != null) {
            try {
                mService.setDsOn(false);
            } catch (RemoteException | RuntimeException e) {
                Log.w(TAG, "Failed to disable Dolby effect cleanly before stop", e);
            }
        }
        disconnectService();
        DolbyClient.setDaemonPackageEnabled(context, false);
        setTuningEnabled(false);
    }

    private void onDaemonConnected() {
        if (mService == null) {
            return;
        }
        try {
            if (!mService.isAvailable()) {
                Context context = requireContext();
                DolbyClient.setEnabledPref(context, false);
                disableAndShutdownDaemon(context);
                markUnavailable();
                return;
            }
            if (!mService.isDsOn()) {
                mService.setDsOn(true);
            }
            mUnavailable = false;
            if (mStatusPref != null) {
                mStatusPref.setVisible(false);
            }
            if (mSwitchBar != null) {
                mSwitchBar.setEnabled(true);
            }
            setSwitchChecked(true);
            if (mProfilePref != null) {
                mProfilePref.setEnabled(true);
                mProfilePref.setValue(String.valueOf(mService.getProfile()));
            }
            refreshProfileSpecificPrefs();
        } catch (RemoteException | RuntimeException e) {
            Log.e(TAG, "Failed to query XiaomiDolbyService", e);
            setTuningEnabled(false);
        }
    }

    private void markUnavailable() {
        mUnavailable = true;
        setSwitchChecked(false);
        if (mSwitchBar != null) {
            mSwitchBar.setEnabled(false);
        }
        if (mStatusPref != null) {
            mStatusPref.setVisible(true);
        }
        setTuningEnabled(false);
    }

    private void setSwitchChecked(boolean checked) {
        if (mSwitchBar == null) {
            return;
        }
        mUpdatingUi = true;
        try {
            mSwitchBar.setChecked(checked);
        } finally {
            mUpdatingUi = false;
        }
    }

    private void setTuningEnabled(boolean enabled) {
        Preference[] deps = {
            mProfilePref, mPresetPref, mIeqPref, mSpkVirtPref, mHpVirtPref,
            mStereoPref, mDialoguePref, mBassPref, mVolumePref, mResetPref
        };
        for (Preference pref : deps) {
            if (pref != null) {
                pref.setEnabled(enabled);
            }
        }
    }

    private void refreshProfileSpecificPrefs() {
        if (mService == null) {
            setTuningEnabled(false);
            return;
        }
        setTuningEnabled(true);
        try {
            int profile = mService.getProfile();
            if (mPresetPref != null) {
                String currentGeq = mService.getPreset(profile);
                if (mPresetPref.findIndexOfValue(currentGeq) >= 0) {
                    mPresetPref.setValue(currentGeq);
                } else {
                    mPresetPref.setValueIndex(0);
                }
            }
            if (mIeqPref != null) {
                mIeqPref.setValue(String.valueOf(mService.getIeqPreset(profile)));
            }
            if (mSpkVirtPref != null) {
                mSpkVirtPref.setChecked(mService.getSpeakerVirtEnabled(profile));
            }
            if (mHpVirtPref != null) {
                mHpVirtPref.setChecked(mService.getHeadphoneVirtEnabled(profile));
            }
            if (mStereoPref != null) {
                mStereoPref.setValue(String.valueOf(mService.getStereoWideningAmount(profile)));
            }
            if (mDialoguePref != null) {
                mDialoguePref.setValue(
                        String.valueOf(mService.getDialogueEnhancerAmount(profile)));
            }
            if (mBassPref != null) {
                mBassPref.setChecked(mService.getBassEnhancerEnabled(profile));
            }
            if (mVolumePref != null) {
                mVolumePref.setChecked(mService.getVolumeLevelerEnabled(profile));
            }
        } catch (RemoteException | RuntimeException e) {
            Log.e(TAG, "Failed to read current Dolby parameters", e);
        }
    }
}
