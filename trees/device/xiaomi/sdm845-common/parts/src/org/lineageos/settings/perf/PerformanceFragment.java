/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.perf;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.SwitchPreferenceCompat;

import org.lineageos.settings.R;
import org.lineageos.settings.thermal.ThermalActivity;

public class PerformanceFragment extends PreferenceFragmentCompat
        implements Preference.OnPreferenceChangeListener, Preference.OnPreferenceClickListener {

    private static final String KEY_ZRAM_STATUS = "zram_status";
    private static final String KEY_THERMAL_PROFILES = "perf_thermal_profiles";
    private static final String KEY_CACHED_FREEZER = "perf_cached_freezer";
    private static final String KEY_BG_APPS = "perf_bg_apps";

    private ListPreference mProfilePref;
    private ListPreference mZramSizePref;
    private ListPreference mZramCompPref;
    private Preference mZramStatusPref;
    private Preference mThermalPref;
    private SwitchPreferenceCompat mFreezerPref;
    private Preference mBgAppsPref;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.performance_settings, rootKey);

        mProfilePref = findPreference(PerformanceUtils.PREF_PROFILE);
        mZramSizePref = findPreference(PerformanceUtils.PREF_ZRAM_SIZE);
        mZramCompPref = findPreference(PerformanceUtils.PREF_ZRAM_COMP);
        mZramStatusPref = findPreference(KEY_ZRAM_STATUS);
        mThermalPref = findPreference(KEY_THERMAL_PROFILES);
        mFreezerPref = findPreference(KEY_CACHED_FREEZER);
        mBgAppsPref = findPreference(KEY_BG_APPS);

        if (mProfilePref != null) {
            mProfilePref.setOnPreferenceChangeListener(this);
        }
        if (mZramSizePref != null) {
            mZramSizePref.setOnPreferenceChangeListener(this);
        }
        if (mZramCompPref != null) {
            mZramCompPref.setOnPreferenceChangeListener(this);
        }
        if (mThermalPref != null) {
            mThermalPref.setOnPreferenceClickListener(this);
        }
        if (mFreezerPref != null) {
            mFreezerPref.setOnPreferenceChangeListener(this);
        }
        if (mBgAppsPref != null) {
            mBgAppsPref.setOnPreferenceClickListener(this);
        }

        refreshUi();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshUi();
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        Context context = requireContext();
        String key = preference.getKey();

        if (PerformanceUtils.PREF_PROFILE.equals(key)) {
            PerformanceUtils.setKernelProfile((String) newValue);
            return true;
        }
        if (PerformanceUtils.PREF_ZRAM_SIZE.equals(key)) {
            String size = (String) newValue;
            PerformanceUtils.setZramSize(size);
            if (mZramCompPref != null) {
                mZramCompPref.setEnabled(!PerformanceUtils.ZRAM_OFF.equals(size));
            }
            return true;
        }
        if (PerformanceUtils.PREF_ZRAM_COMP.equals(key)) {
            PerformanceUtils.setZramCompression((String) newValue);
            return true;
        }
        if (KEY_CACHED_FREEZER.equals(key)) {
            PerformanceUtils.setCachedAppsFreezerEnabled(context, Boolean.TRUE.equals(newValue));
            return true;
        }
        return false;
    }

    @Override
    public boolean onPreferenceClick(Preference preference) {
        String key = preference.getKey();
        if (KEY_THERMAL_PROFILES.equals(key)) {
            startActivity(new Intent(requireContext(), ThermalActivity.class));
            return true;
        }
        if (KEY_BG_APPS.equals(key)) {
            startActivity(new Intent(requireContext(), BackgroundAppsActivity.class));
            return true;
        }
        return false;
    }

    private void refreshUi() {
        if (mProfilePref != null) {
            mProfilePref.setValue(PerformanceUtils.getKernelProfile());
        }
        String zramSize = PerformanceUtils.getZramSize();
        if (mZramSizePref != null) {
            mZramSizePref.setValue(zramSize);
        }
        if (mZramCompPref != null) {
            mZramCompPref.setValue(PerformanceUtils.getZramCompression());
            mZramCompPref.setEnabled(!PerformanceUtils.ZRAM_OFF.equals(zramSize));
        }
        if (mZramStatusPref != null) {
            long activeMb = PerformanceUtils.getActiveSwapMb();
            mZramStatusPref.setSummary(activeMb > 0
                    ? getString(R.string.zram_status_active, activeMb)
                    : getString(R.string.zram_status_inactive));
        }
        if (mFreezerPref != null && getContext() != null) {
            mFreezerPref.setChecked(PerformanceUtils.isCachedAppsFreezerEnabled(requireContext()));
        }
    }
}
