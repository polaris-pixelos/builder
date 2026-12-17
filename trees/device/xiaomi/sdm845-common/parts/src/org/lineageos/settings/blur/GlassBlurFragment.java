/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.blur;

import android.content.ContentResolver;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.CompoundButton;

import com.android.settingslib.widget.MainSwitchPreference;

import org.lineageos.settings.R;
import org.lineageos.settings.widget.PartsBasePreferenceFragment;

/**
 * Material 3 Expressive settings page for lightweight system window blur.
 */
public class GlassBlurFragment extends PartsBasePreferenceFragment
        implements CompoundButton.OnCheckedChangeListener {

    private static final String KEY_MASTER_SWITCH = "glass_blur_enabled";

    private MainSwitchPreference mMasterSwitch;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.glass_blur_settings, rootKey);

        mMasterSwitch = (MainSwitchPreference) findPreference(KEY_MASTER_SWITCH);
        if (mMasterSwitch != null) {
            mMasterSwitch.addOnSwitchChangeListener(this);
            mMasterSwitch.setChecked(isBlurEnabled());
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mMasterSwitch != null) {
            mMasterSwitch.setChecked(isBlurEnabled());
        }
    }

    @Override
    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
        ContentResolver resolver = requireContext().getContentResolver();
        Settings.Global.putInt(resolver,
                Settings.Global.DISABLE_WINDOW_BLURS, isChecked ? 0 : 1);
    }

    private boolean isBlurEnabled() {
        ContentResolver resolver = requireContext().getContentResolver();
        return Settings.Global.getInt(resolver,
                Settings.Global.DISABLE_WINDOW_BLURS, 0) == 0;
    }
}
