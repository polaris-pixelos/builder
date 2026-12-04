/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.charging;

import android.content.Context;
import android.os.Bundle;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.SeekBarPreference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.MainSwitchPreference;

import org.lineageos.settings.R;

public class ChargingControlFragment extends PreferenceFragmentCompat
        implements Preference.OnPreferenceChangeListener {

    private static final String KEY_STATUS = "charging_control_status";

    private MainSwitchPreference mEnabledPref;
    private SwitchPreferenceCompat mBypassPref;
    private SeekBarPreference mLimitPref;
    private Preference mStatusPref;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.charging_control_settings, rootKey);

        mEnabledPref = findPreference(ChargingControlUtils.PREF_ENABLED);
        mBypassPref = findPreference(ChargingControlUtils.PREF_BYPASS);
        mLimitPref = findPreference(ChargingControlUtils.PREF_LIMIT);
        mStatusPref = findPreference(KEY_STATUS);

        if (mEnabledPref != null) {
            mEnabledPref.setOnPreferenceChangeListener(this);
        }
        if (mBypassPref != null) {
            mBypassPref.setOnPreferenceChangeListener(this);
        }
        if (mLimitPref != null) {
            mLimitPref.setMin(ChargingControlUtils.MIN_LIMIT);
            mLimitPref.setMax(ChargingControlUtils.MAX_LIMIT);
            mLimitPref.setSeekBarIncrement(1);
            mLimitPref.setUpdatesContinuously(false);
            mLimitPref.setOnPreferenceChangeListener(this);
        }

        refreshUi(
                ChargingControlUtils.isEnabled(requireContext()),
                ChargingControlUtils.isBypassEnabled(requireContext()),
                ChargingControlUtils.getLimit(requireContext()));
    }

    @Override
    public void onResume() {
        super.onResume();
        Context context = requireContext();
        refreshUi(
                ChargingControlUtils.isEnabled(context),
                ChargingControlUtils.isBypassEnabled(context),
                ChargingControlUtils.getLimit(context));
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        Context context = requireContext();
        String key = preference.getKey();

        boolean enabled = ChargingControlUtils.isEnabled(context);
        boolean bypass = ChargingControlUtils.isBypassEnabled(context);
        int limit = ChargingControlUtils.getLimit(context);

        if (ChargingControlUtils.PREF_ENABLED.equals(key)) {
            enabled = Boolean.TRUE.equals(newValue);
            ChargingControlUtils.setEnabled(context, enabled);
        } else if (ChargingControlUtils.PREF_BYPASS.equals(key)) {
            bypass = Boolean.TRUE.equals(newValue);
            ChargingControlUtils.setBypassEnabled(context, bypass);
        } else if (ChargingControlUtils.PREF_LIMIT.equals(key)) {
            limit = ChargingControlUtils.clampLimit((Integer) newValue);
            ChargingControlUtils.setLimit(context, limit);
        } else {
            return false;
        }

        ChargingControlUtils.notifyService(context);
        refreshUi(enabled, bypass, limit);
        return true;
    }

    private void refreshUi(boolean enabled, boolean bypass, int limit) {
        boolean halAvailable = ChargingControlUtils.isHalAvailable();
        boolean bypassSupported = halAvailable && ChargingControlUtils.supportsBypass();

        if (mEnabledPref != null) {
            mEnabledPref.setChecked(enabled);
            mEnabledPref.setEnabled(halAvailable);
        }
        if (mBypassPref != null) {
            mBypassPref.setChecked(bypass);
            mBypassPref.setEnabled(halAvailable && enabled && bypassSupported);
            if (halAvailable && !bypassSupported) {
                mBypassPref.setSummary(R.string.charging_control_bypass_unsupported);
            } else {
                mBypassPref.setSummary(R.string.charging_control_bypass_summary);
            }
        }
        if (mLimitPref != null) {
            mLimitPref.setValue(limit);
            mLimitPref.setEnabled(halAvailable && enabled && !bypass);
            int resume = ChargingControlUtils.getResumeLevel(limit);
            mLimitPref.setSummary(getString(R.string.charging_control_limit_summary, limit, resume));
        }

        if (mStatusPref != null) {
            if (!halAvailable) {
                mStatusPref.setSummary(R.string.charging_control_status_unavailable);
            } else if (!enabled) {
                mStatusPref.setSummary(R.string.charging_control_status_disabled);
            } else if (bypass) {
                mStatusPref.setSummary(R.string.charging_control_status_bypass);
            } else {
                Boolean charging = ChargingControlUtils.isChargingEnabledHal();
                if (Boolean.FALSE.equals(charging)) {
                    mStatusPref.setSummary(getString(R.string.charging_control_status_paused, limit));
                } else {
                    mStatusPref.setSummary(getString(R.string.charging_control_status_active, limit));
                }
            }
        }
    }
}
