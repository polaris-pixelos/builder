/*
 * Copyright (C) 2015 The CyanogenMod Project
 *               2017-2025 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.lineageos.settings.doze;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.widget.CompoundButton;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.SwitchPreferenceCompat;

import com.android.settingslib.widget.MainSwitchPreference;
import com.android.settingslib.widget.SliderPreference;

import org.lineageos.settings.R;
import org.lineageos.settings.widget.PartsBasePreferenceFragment;

public class DozeSettingsFragment extends PartsBasePreferenceFragment implements
        Preference.OnPreferenceChangeListener, CompoundButton.OnCheckedChangeListener {

    private static final String KEY_EDGE_LIGHT_ENABLED = "edge_light_enabled";
    private static final String KEY_EDGE_LIGHT_COLOR_MODE = "edge_light_color_mode";
    private static final String KEY_EDGE_LIGHT_CUSTOM_COLOR = "edge_light_custom_color";
    private static final String KEY_EDGE_LIGHT_SPREAD = "edge_light_spread";
    private static final String KEY_EDGE_LIGHT_INTENSITY = "edge_light_intensity";

    private MainSwitchPreference mSwitchBar;

    private SwitchPreferenceCompat mAlwaysOnDisplayPreference;

    private SwitchPreferenceCompat mPickUpPreference;
    private SwitchPreferenceCompat mHandwavePreference;
    private SwitchPreferenceCompat mPocketPreference;

    private SwitchPreferenceCompat mEdgeLightEnabledPreference;
    private ListPreference mEdgeLightColorModePreference;
    private ListPreference mEdgeLightCustomColorPreference;
    private SliderPreference mEdgeLightSpreadPreference;
    private SliderPreference mEdgeLightIntensityPreference;

    private Handler mHandler = new Handler();

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.doze_settings, rootKey);

        SharedPreferences prefs = getActivity().getSharedPreferences("doze_settings",
                Context.MODE_PRIVATE);
        if (savedInstanceState == null && !prefs.getBoolean("first_help_shown", false)) {
            showHelp();
        }

        boolean dozeEnabled = DozeUtils.isDozeEnabled(getActivity());

        mSwitchBar = (MainSwitchPreference) findPreference(DozeUtils.DOZE_ENABLE);
        mSwitchBar.addOnSwitchChangeListener(this);
        mSwitchBar.setChecked(dozeEnabled);

        mAlwaysOnDisplayPreference = (SwitchPreferenceCompat) findPreference(DozeUtils.ALWAYS_ON_DISPLAY);
        mAlwaysOnDisplayPreference.setEnabled(dozeEnabled);
        mAlwaysOnDisplayPreference.setChecked(DozeUtils.isAlwaysOnEnabled(getActivity()));
        mAlwaysOnDisplayPreference.setOnPreferenceChangeListener(this);

        PreferenceCategory pickupSensorCategory = (PreferenceCategory) getPreferenceScreen().
                findPreference(DozeUtils.CATEG_PICKUP_SENSOR);
        PreferenceCategory proximitySensorCategory = (PreferenceCategory) getPreferenceScreen().
                findPreference(DozeUtils.CATEG_PROX_SENSOR);

        mPickUpPreference = (SwitchPreferenceCompat) findPreference(DozeUtils.GESTURE_PICK_UP_KEY);
        mPickUpPreference.setEnabled(dozeEnabled);
        mPickUpPreference.setOnPreferenceChangeListener(this);

        mHandwavePreference = (SwitchPreferenceCompat) findPreference(DozeUtils.GESTURE_HAND_WAVE_KEY);
        mHandwavePreference.setEnabled(dozeEnabled);
        mHandwavePreference.setOnPreferenceChangeListener(this);

        mPocketPreference = (SwitchPreferenceCompat) findPreference(DozeUtils.GESTURE_POCKET_KEY);
        mPocketPreference.setEnabled(dozeEnabled);
        mPocketPreference.setOnPreferenceChangeListener(this);

        // Hide proximity sensor related features if the device doesn't support them
        if (!DozeUtils.getProxCheckBeforePulse(getActivity())) {
            getPreferenceScreen().removePreference(proximitySensorCategory);
        }

        // Hide AOD if not supported and set all its dependents otherwise
        if (!DozeUtils.alwaysOnDisplayAvailable(getActivity())) {
            getPreferenceScreen().removePreference(mAlwaysOnDisplayPreference);
        } else {
            pickupSensorCategory.setDependency(DozeUtils.ALWAYS_ON_DISPLAY);
            proximitySensorCategory.setDependency(DozeUtils.ALWAYS_ON_DISPLAY);
        }

        initEdgeLightPreferences(dozeEnabled);
    }

    private void initEdgeLightPreferences(boolean dozeEnabled) {
        Context context = getActivity();
        boolean edgeEnabled = Settings.Secure.getInt(
                context.getContentResolver(), KEY_EDGE_LIGHT_ENABLED, 0) == 1;
        String colorMode = Settings.Secure.getString(
                context.getContentResolver(), KEY_EDGE_LIGHT_COLOR_MODE);
        if (colorMode == null || colorMode.isEmpty()) {
            colorMode = "default";
        }
        int customColor = Settings.Secure.getInt(
                context.getContentResolver(), KEY_EDGE_LIGHT_CUSTOM_COLOR, Color.WHITE);
        int spread = Settings.Secure.getInt(
                context.getContentResolver(), KEY_EDGE_LIGHT_SPREAD, 50);
        int intensity = Settings.Secure.getInt(
                context.getContentResolver(), KEY_EDGE_LIGHT_INTENSITY, 100);

        mEdgeLightEnabledPreference = (SwitchPreferenceCompat) findPreference(KEY_EDGE_LIGHT_ENABLED);
        mEdgeLightEnabledPreference.setChecked(edgeEnabled);
        mEdgeLightEnabledPreference.setOnPreferenceChangeListener(this);

        mEdgeLightColorModePreference = (ListPreference) findPreference(KEY_EDGE_LIGHT_COLOR_MODE);
        mEdgeLightColorModePreference.setValue(colorMode);
        mEdgeLightColorModePreference.setOnPreferenceChangeListener(this);

        mEdgeLightCustomColorPreference =
                (ListPreference) findPreference(KEY_EDGE_LIGHT_CUSTOM_COLOR);
        String hexColor = String.format("#%08X", customColor);
        if (mEdgeLightCustomColorPreference.findIndexOfValue(hexColor) >= 0) {
            mEdgeLightCustomColorPreference.setValue(hexColor);
        } else {
            mEdgeLightCustomColorPreference.setValueIndex(0);
        }
        mEdgeLightCustomColorPreference.setOnPreferenceChangeListener(this);

        int clampedSpread = Math.max(15, Math.min(100, spread));
        mEdgeLightSpreadPreference = (SliderPreference) findPreference(KEY_EDGE_LIGHT_SPREAD);
        mEdgeLightSpreadPreference.setValue(clampedSpread);
        mEdgeLightSpreadPreference.setSummary(clampedSpread + "%");
        mEdgeLightSpreadPreference.setOnPreferenceChangeListener(this);

        int clampedIntensity = Math.max(20, Math.min(100, intensity));
        mEdgeLightIntensityPreference = (SliderPreference) findPreference(KEY_EDGE_LIGHT_INTENSITY);
        mEdgeLightIntensityPreference.setValue(clampedIntensity);
        mEdgeLightIntensityPreference.setSummary(clampedIntensity + "%");
        mEdgeLightIntensityPreference.setOnPreferenceChangeListener(this);

        updateEdgeLightEnabledState(dozeEnabled, edgeEnabled, colorMode);
    }

    private void updateEdgeLightEnabledState(
            boolean dozeEnabled, boolean edgeEnabled, String colorMode) {
        mEdgeLightEnabledPreference.setEnabled(dozeEnabled);
        boolean subEnabled = dozeEnabled && edgeEnabled;
        mEdgeLightColorModePreference.setEnabled(subEnabled);
        mEdgeLightCustomColorPreference.setEnabled(subEnabled && "custom".equals(colorMode));
        mEdgeLightSpreadPreference.setEnabled(subEnabled);
        mEdgeLightIntensityPreference.setEnabled(subEnabled);
    }

    @Override
    public boolean onPreferenceChange(Preference preference, Object newValue) {
        String key = preference.getKey();
        Context context = getActivity();
        if (DozeUtils.ALWAYS_ON_DISPLAY.equals(key)) {
            DozeUtils.enableAlwaysOn(getActivity(), (Boolean) newValue);
        } else if (KEY_EDGE_LIGHT_ENABLED.equals(key)) {
            boolean enabled = (Boolean) newValue;
            Settings.Secure.putInt(context.getContentResolver(), KEY_EDGE_LIGHT_ENABLED, enabled ? 1 : 0);
            updateEdgeLightEnabledState(mSwitchBar.isChecked(), enabled,
                    mEdgeLightColorModePreference.getValue());
            return true;
        } else if (KEY_EDGE_LIGHT_COLOR_MODE.equals(key)) {
            String mode = (String) newValue;
            Settings.Secure.putString(context.getContentResolver(), KEY_EDGE_LIGHT_COLOR_MODE, mode);
            updateEdgeLightEnabledState(mSwitchBar.isChecked(), mEdgeLightEnabledPreference.isChecked(), mode);
            return true;
        } else if (KEY_EDGE_LIGHT_CUSTOM_COLOR.equals(key)) {
            int color = Color.parseColor((String) newValue);
            Settings.Secure.putInt(context.getContentResolver(), KEY_EDGE_LIGHT_CUSTOM_COLOR, color);
            return true;
        } else if (KEY_EDGE_LIGHT_SPREAD.equals(key)) {
            int val = (Integer) newValue;
            Settings.Secure.putInt(context.getContentResolver(), KEY_EDGE_LIGHT_SPREAD, val);
            mEdgeLightSpreadPreference.setSummary(val + "%");
            return true;
        } else if (KEY_EDGE_LIGHT_INTENSITY.equals(key)) {
            int val = (Integer) newValue;
            Settings.Secure.putInt(context.getContentResolver(), KEY_EDGE_LIGHT_INTENSITY, val);
            mEdgeLightIntensityPreference.setSummary(val + "%");
            return true;
        }

        mHandler.post(() -> DozeUtils.checkDozeService(getActivity()));

        return true;
    }

    @Override
    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
        DozeUtils.enableDoze(getActivity(), isChecked);
        DozeUtils.checkDozeService(getActivity());

        mSwitchBar.setChecked(isChecked);

        if (!isChecked) {
            DozeUtils.enableAlwaysOn(getActivity(), false);
            mAlwaysOnDisplayPreference.setChecked(false);
        }
        mAlwaysOnDisplayPreference.setEnabled(isChecked);

        mPickUpPreference.setEnabled(isChecked);
        mHandwavePreference.setEnabled(isChecked);
        mPocketPreference.setEnabled(isChecked);
        updateEdgeLightEnabledState(isChecked,
                mEdgeLightEnabledPreference.isChecked(),
                mEdgeLightColorModePreference.getValue());
    }

    private void showHelp() {
        AlertDialog helpDialog = new AlertDialog.Builder(getActivity())
                .setTitle(R.string.doze_settings_help_title)
                .setMessage(R.string.doze_settings_help_text)
                .setPositiveButton(R.string.dialog_ok,
                        (dialog, which) -> {
                            getActivity()
                                    .getSharedPreferences("doze_settings", Context.MODE_PRIVATE)
                                    .edit()
                                    .putBoolean("first_help_shown", true)
                                    .commit();
                            dialog.cancel();
                        })
                .create();
        helpDialog.show();
    }
}
