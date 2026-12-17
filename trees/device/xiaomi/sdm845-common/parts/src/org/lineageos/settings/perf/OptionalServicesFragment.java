/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.perf;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;

import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import org.lineageos.settings.R;
import org.lineageos.settings.widget.PartsBasePreferenceFragment;

/**
 * Material 3 Expressive on-demand toggle page for optional background system services.
 */
public class OptionalServicesFragment extends PartsBasePreferenceFragment
        implements Preference.OnPreferenceChangeListener {

    private static final String TAG = "OptionalServicesFragment";

    private static final class ServiceGroup {
        final String prefKey;
        final String[] packages;

        ServiceGroup(String prefKey, String... packages) {
            this.prefKey = prefKey;
            this.packages = packages;
        }
    }

    private static final ServiceGroup[] GROUPS = {
        new ServiceGroup("opt_svc_intelligence",
                "com.google.android.as",
                "com.google.android.as.oss"),
        new ServiceGroup("opt_svc_wellbeing",
                "com.google.android.apps.wellbeing"),
        new ServiceGroup("opt_svc_safety",
                "com.google.android.apps.safetyhub"),
        new ServiceGroup("opt_svc_wallpapers",
                "com.google.pixel.livewallpaper",
                "com.google.android.apps.aiwallpapers",
                "com.google.android.apps.emojiwallpaper",
                "com.google.android.wallpaper.effects"),
        new ServiceGroup("opt_svc_tts",
                "com.google.android.tts"),
    };

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.optional_services_settings, rootKey);
        for (ServiceGroup group : GROUPS) {
            SwitchPreferenceCompat pref = findPreference(group.prefKey);
            if (pref != null) {
                pref.setOnPreferenceChangeListener(this);
            }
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
        boolean enabled = Boolean.TRUE.equals(newValue);
        Context context = requireContext();
        for (ServiceGroup group : GROUPS) {
            if (group.prefKey.equals(key)) {
                setGroupEnabled(context, group, enabled);
                return true;
            }
        }
        return false;
    }

    private void refreshUi() {
        Context context = requireContext();
        for (ServiceGroup group : GROUPS) {
            SwitchPreferenceCompat pref = findPreference(group.prefKey);
            if (pref == null) {
                continue;
            }
            boolean installed = isAnyPackageInstalled(context, group.packages);
            pref.setEnabled(installed);
            pref.setChecked(installed && isAnyPackageEnabled(context, group.packages));
        }
    }

    private static boolean isPackageInstalled(PackageManager pm, String packageName) {
        try {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0));
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private static boolean isAnyPackageInstalled(Context context, String[] packages) {
        PackageManager pm = context.getPackageManager();
        for (String pkg : packages) {
            if (isPackageInstalled(pm, pkg)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAnyPackageEnabled(Context context, String[] packages) {
        PackageManager pm = context.getPackageManager();
        for (String pkg : packages) {
            if (!isPackageInstalled(pm, pkg)) {
                continue;
            }
            try {
                int state = pm.getApplicationEnabledSetting(pkg);
                if (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                        || state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                    return true;
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        return false;
    }

    private static void setGroupEnabled(Context context, ServiceGroup group, boolean enabled) {
        PackageManager pm = context.getPackageManager();
        int desiredState = enabled
                ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                : PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
        int flags = enabled ? PackageManager.DONT_KILL_APP : 0;
        for (String pkg : group.packages) {
            if (!isPackageInstalled(pm, pkg)) {
                continue;
            }
            try {
                if (pm.getApplicationEnabledSetting(pkg) != desiredState) {
                    pm.setApplicationEnabledSetting(pkg, desiredState, flags);
                }
            } catch (IllegalArgumentException | SecurityException e) {
                Log.e(TAG, "Failed to set enabled=" + enabled + " for " + pkg, e);
            }
        }
    }
}
