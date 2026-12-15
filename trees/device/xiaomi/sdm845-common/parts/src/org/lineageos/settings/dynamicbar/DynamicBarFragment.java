/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.dynamicbar;

import android.content.ContentResolver;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.widget.CompoundButton;

import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.MainSwitchPreference;

import org.json.JSONArray;
import org.lineageos.settings.R;
import org.lineageos.settings.widget.PartsBasePreferenceFragment;

import java.util.HashSet;
import java.util.Set;

public class DynamicBarFragment extends PartsBasePreferenceFragment
        implements Preference.OnPreferenceChangeListener, CompoundButton.OnCheckedChangeListener {

    private static final String KEY_ENABLED = "ax_dynamic_bar_enabled";
    private static final String KEY_KEYGUARD_ENABLED = "ax_dynamic_bar_keyguard_enabled";
    private static final String KEY_KEYGUARD_HIDE_MEDIA = "ax_dynamic_bar_keyguard_hide_media_player";
    private static final String KEY_EVENTS = "ax_dynamic_bar_events";

    private static final String EVENT_PREF_PREFIX = "dynamic_bar_event_";

    private static final String[] EVENT_TYPES = {
        "media",
        "timer",
        "stopwatch",
        "alarm",
        "audio_recording",
        "charging",
        "bluetooth",
        "hotspot",
        "ringer",
        "vpn",
        "clipboard",
        "torch",
        "promoted_ongoing",
        "sports",
        "app_switch",
        "biometric_unlock",
    };

    private MainSwitchPreference mMasterSwitch;
    private SwitchPreferenceCompat mKeyguardSwitch;
    private SwitchPreferenceCompat mHideMediaSwitch;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.dynamic_bar_settings, rootKey);

        ContentResolver resolver = requireContext().getContentResolver();
        boolean enabled = Settings.Secure.getIntForUser(
                resolver, KEY_ENABLED, 0, UserHandle.USER_CURRENT) == 1;
        boolean keyguardEnabled = Settings.Secure.getIntForUser(
                resolver, KEY_KEYGUARD_ENABLED, 1, UserHandle.USER_CURRENT) == 1;
        boolean hideMedia = Settings.Secure.getIntForUser(
                resolver, KEY_KEYGUARD_HIDE_MEDIA, 0, UserHandle.USER_CURRENT) == 1;

        mMasterSwitch = (MainSwitchPreference) findPreference(KEY_ENABLED);
        if (mMasterSwitch != null) {
            mMasterSwitch.addOnSwitchChangeListener(this);
            mMasterSwitch.setChecked(enabled);
        }

        mKeyguardSwitch = findPreference(KEY_KEYGUARD_ENABLED);
        if (mKeyguardSwitch != null) {
            mKeyguardSwitch.setChecked(keyguardEnabled);
            mKeyguardSwitch.setEnabled(enabled);
            mKeyguardSwitch.setOnPreferenceChangeListener(this);
        }

        mHideMediaSwitch = findPreference(KEY_KEYGUARD_HIDE_MEDIA);
        if (mHideMediaSwitch != null) {
            mHideMediaSwitch.setChecked(hideMedia);
            mHideMediaSwitch.setEnabled(enabled && keyguardEnabled);
            mHideMediaSwitch.setOnPreferenceChangeListener(this);
        }

        Set<String> disabledEvents = loadDisabledEvents(resolver);
        for (String typeId : EVENT_TYPES) {
            SwitchPreferenceCompat pref = findPreference(EVENT_PREF_PREFIX + typeId);
            if (pref != null) {
                pref.setChecked(!disabledEvents.contains(typeId));
                pref.setEnabled(enabled);
                pref.setOnPreferenceChangeListener(this);
            }
        }
    }

    @Override
    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
        Settings.Secure.putIntForUser(
                requireContext().getContentResolver(),
                KEY_ENABLED, isChecked ? 1 : 0, UserHandle.USER_CURRENT);
        updateDependentState(isChecked,
                mKeyguardSwitch != null && mKeyguardSwitch.isChecked());
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        ContentResolver resolver = requireContext().getContentResolver();
        boolean checked = Boolean.TRUE.equals(newValue);
        String key = preference.getKey();

        if (KEY_KEYGUARD_ENABLED.equals(key)) {
            Settings.Secure.putIntForUser(
                    resolver, KEY_KEYGUARD_ENABLED, checked ? 1 : 0, UserHandle.USER_CURRENT);
            if (mHideMediaSwitch != null) {
                mHideMediaSwitch.setEnabled(
                        mMasterSwitch != null && mMasterSwitch.isChecked() && checked);
            }
            return true;
        }
        if (KEY_KEYGUARD_HIDE_MEDIA.equals(key)) {
            Settings.Secure.putIntForUser(
                    resolver, KEY_KEYGUARD_HIDE_MEDIA, checked ? 1 : 0, UserHandle.USER_CURRENT);
            return true;
        }
        if (key != null && key.startsWith(EVENT_PREF_PREFIX)) {
            String typeId = key.substring(EVENT_PREF_PREFIX.length());
            Set<String> disabled = loadDisabledEvents(resolver);
            if (checked) {
                disabled.remove(typeId);
            } else {
                disabled.add(typeId);
            }
            saveDisabledEvents(resolver, disabled);
            return true;
        }
        return false;
    }

    private void updateDependentState(boolean masterEnabled, boolean keyguardEnabled) {
        if (mKeyguardSwitch != null) {
            mKeyguardSwitch.setEnabled(masterEnabled);
        }
        if (mHideMediaSwitch != null) {
            mHideMediaSwitch.setEnabled(masterEnabled && keyguardEnabled);
        }
        for (String typeId : EVENT_TYPES) {
            Preference pref = findPreference(EVENT_PREF_PREFIX + typeId);
            if (pref != null) {
                pref.setEnabled(masterEnabled);
            }
        }
    }

    private Set<String> loadDisabledEvents(ContentResolver resolver) {
        Set<String> result = new HashSet<>();
        String json = Settings.Secure.getStringForUser(
                resolver, KEY_EVENTS, UserHandle.USER_CURRENT);
        if (json == null || json.isEmpty()) {
            return result;
        }
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                String item = arr.optString(i, "");
                if (!item.isEmpty()) {
                    result.add(item);
                }
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    private void saveDisabledEvents(ContentResolver resolver, Set<String> disabled) {
        JSONArray arr = new JSONArray();
        for (String typeId : disabled) {
            arr.put(typeId);
        }
        Settings.Secure.putStringForUser(
                resolver, KEY_EVENTS, arr.toString(), UserHandle.USER_CURRENT);
    }
}
