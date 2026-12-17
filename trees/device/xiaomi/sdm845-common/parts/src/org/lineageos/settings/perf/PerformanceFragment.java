/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.perf;

import android.content.Intent;
import android.os.Bundle;

import androidx.preference.ListPreference;
import androidx.preference.Preference;

import com.android.settingslib.widget.SliderPreference;

import org.lineageos.settings.R;
import org.lineageos.settings.widget.PartsBasePreferenceFragment;
import org.lineageos.settings.thermal.ThermalActivity;

public class PerformanceFragment extends PartsBasePreferenceFragment
        implements Preference.OnPreferenceChangeListener, Preference.OnPreferenceClickListener {

    private static final String KEY_ZRAM_STATUS = "zram_status";
    private static final String KEY_THERMAL_PROFILES = "perf_thermal_profiles";
    private static final String KEY_OPTIONAL_SERVICES = "perf_optional_services";

    private ListPreference mProfilePref;
    private SliderPreference mZramSizePref;
    private ListPreference mZramCompPref;
    private Preference mZramStatusPref;
    private Preference mThermalPref;
    private Preference mOptionalServicesPref;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.performance_settings, rootKey);

        mProfilePref = findPreference(PerformanceUtils.PREF_PROFILE);
        mZramSizePref = findPreference(PerformanceUtils.PREF_ZRAM_SIZE);
        mZramCompPref = findPreference(PerformanceUtils.PREF_ZRAM_COMP);
        mZramStatusPref = findPreference(KEY_ZRAM_STATUS);
        mThermalPref = findPreference(KEY_THERMAL_PROFILES);
        mOptionalServicesPref = findPreference(KEY_OPTIONAL_SERVICES);

        if (mProfilePref != null) {
            mProfilePref.setOnPreferenceChangeListener(this);
        }
        if (mZramSizePref != null) {
            mZramSizePref.setSliderIncrement(1);
            mZramSizePref.setOnPreferenceChangeListener(this);
        }
        if (mZramCompPref != null) {
            mZramCompPref.setOnPreferenceChangeListener(this);
        }
        if (mThermalPref != null) {
            mThermalPref.setOnPreferenceClickListener(this);
        }
        if (mOptionalServicesPref != null) {
            mOptionalServicesPref.setOnPreferenceClickListener(this);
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
        String key = preference.getKey();

        if (PerformanceUtils.PREF_PROFILE.equals(key)) {
            PerformanceUtils.setKernelProfile((String) newValue);
            return true;
        }
        if (PerformanceUtils.PREF_ZRAM_SIZE.equals(key)) {
            int gb = (Integer) newValue;
            PerformanceUtils.setZramSize(PerformanceUtils.zramGbToProp(gb));
            updateZramSizeSummary(gb);
            if (mZramCompPref != null) {
                mZramCompPref.setEnabled(gb > 0);
            }
            return true;
        }
        if (PerformanceUtils.PREF_ZRAM_COMP.equals(key)) {
            PerformanceUtils.setZramCompression((String) newValue);
            return true;
        }
        return false;
    }

    @Override
    public boolean onPreferenceClick(Preference preference) {
        if (KEY_THERMAL_PROFILES.equals(preference.getKey())) {
            startActivity(new Intent(requireContext(), ThermalActivity.class));
            return true;
        }
        if (KEY_OPTIONAL_SERVICES.equals(preference.getKey())) {
            startActivity(new Intent(requireContext(), OptionalServicesActivity.class));
            return true;
        }
        return false;
    }

    private void refreshUi() {
        if (mProfilePref != null) {
            mProfilePref.setValue(PerformanceUtils.getKernelProfile());
        }
        int zramGb = PerformanceUtils.getZramSizeGb();
        if (mZramSizePref != null) {
            mZramSizePref.setValue(zramGb);
            updateZramSizeSummary(zramGb);
        }
        if (mZramCompPref != null) {
            mZramCompPref.setValue(PerformanceUtils.getZramCompression());
            mZramCompPref.setEnabled(zramGb > 0);
        }
        if (mZramStatusPref != null) {
            long activeMb = PerformanceUtils.getActiveSwapMb();
            mZramStatusPref.setSummary(activeMb > 0
                    ? getString(R.string.zram_status_active, activeMb)
                    : getString(R.string.zram_status_inactive));
        }
    }

    private void updateZramSizeSummary(int gb) {
        if (mZramSizePref == null) {
            return;
        }
        int resId;
        switch (gb) {
            case 0:
                resId = R.string.zram_size_off;
                break;
            case 1:
                resId = R.string.zram_size_1g;
                break;
            case 2:
                resId = R.string.zram_size_2g;
                break;
            case 4:
                resId = R.string.zram_size_4g;
                break;
            default:
                resId = R.string.zram_size_3g;
                break;
        }
        mZramSizePref.setSummary(resId);
    }
}
