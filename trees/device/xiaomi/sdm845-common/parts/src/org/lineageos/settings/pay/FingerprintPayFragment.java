/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.pay;

import android.content.Context;
import android.os.Bundle;

import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.SettingsBasePreferenceFragment;

import org.lineageos.settings.R;

public class FingerprintPayFragment extends SettingsBasePreferenceFragment
        implements Preference.OnPreferenceChangeListener {

    private SwitchPreferenceCompat mWeChatPref;
    private SwitchPreferenceCompat mAlipayPref;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.fingerprint_pay_settings, rootKey);

        Context context = requireContext();
        mWeChatPref = findPreference(FingerprintPayUtils.PREF_WECHAT);
        mAlipayPref = findPreference(FingerprintPayUtils.PREF_ALIPAY);

        if (mWeChatPref != null) {
            boolean installed = FingerprintPayUtils.isPackageInstalled(
                    context, FingerprintPayUtils.PKG_SOTER);
            mWeChatPref.setEnabled(installed);
            mWeChatPref.setChecked(installed && FingerprintPayUtils.isWeChatEnabled());
            mWeChatPref.setOnPreferenceChangeListener(this);
        }

        if (mAlipayPref != null) {
            boolean installed = FingerprintPayUtils.isPackageInstalled(
                    context, FingerprintPayUtils.PKG_IFAA);
            mAlipayPref.setEnabled(installed);
            mAlipayPref.setChecked(installed && FingerprintPayUtils.isAlipayEnabled());
            mAlipayPref.setOnPreferenceChangeListener(this);
        }
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        Context context = requireContext();
        boolean enabled = Boolean.TRUE.equals(newValue);
        String key = preference.getKey();

        if (FingerprintPayUtils.PREF_WECHAT.equals(key)) {
            FingerprintPayUtils.setWeChatEnabled(context, enabled);
            return true;
        }
        if (FingerprintPayUtils.PREF_ALIPAY.equals(key)) {
            FingerprintPayUtils.setAlipayEnabled(context, enabled);
            return true;
        }
        return false;
    }
}
