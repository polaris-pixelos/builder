/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.dolby;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.UserHandle;
import android.util.Log;

import androidx.preference.PreferenceManager;

/**
 * Coordinates the isolated persistent XiaomiDolbyService package lifecycle
 * (unhide/enable when Dolby is on; disable/hide when Dolby is off for zero idle processes).
 */
public final class DolbyClient {

    private static final String TAG = "DolbyClient";

    private DolbyClient() {
    }

    public static Intent serviceIntent() {
        return new Intent().setComponent(new ComponentName(
                DolbyConstants.PKG_DOLBY_SERVICE, DolbyConstants.CLS_DOLBY_SERVICE));
    }

    public static boolean isEnabledPref(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(DolbyConstants.PREF_ENABLE, true);
    }

    public static void setEnabledPref(Context context, boolean enabled) {
        PreferenceManager.getDefaultSharedPreferences(context).edit()
                .putBoolean(DolbyConstants.PREF_ENABLE, enabled)
                .apply();
    }

    public static boolean isDaemonInstalled(Context context) {
        try {
            context.getPackageManager().getPackageInfo(
                    DolbyConstants.PKG_DOLBY_SERVICE,
                    PackageManager.PackageInfoFlags.of(
                            PackageManager.MATCH_UNINSTALLED_PACKAGES));
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public static void syncState(Context context) {
        boolean enabled = isEnabledPref(context);
        setDaemonPackageEnabled(context, enabled);
        if (enabled && isDaemonInstalled(context)) {
            try {
                context.startServiceAsUser(serviceIntent(), UserHandle.CURRENT);
            } catch (RuntimeException e) {
                Log.e(TAG, "Failed to start XiaomiDolbyService", e);
            }
        }
    }

    public static boolean setDaemonPackageEnabled(Context context, boolean enabled) {
        if (!isDaemonInstalled(context)) {
            return false;
        }
        PackageManager pm = context.getPackageManager();
        UserHandle user = UserHandle.of(context.getUserId());
        int desiredState = enabled
                ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        try {
            if (enabled) {
                if (pm.getApplicationHiddenSettingAsUser(DolbyConstants.PKG_DOLBY_SERVICE, user)) {
                    pm.setApplicationHiddenSettingAsUser(
                            DolbyConstants.PKG_DOLBY_SERVICE, false, user);
                }
                if (pm.getApplicationEnabledSetting(DolbyConstants.PKG_DOLBY_SERVICE)
                        != desiredState) {
                    pm.setApplicationEnabledSetting(
                            DolbyConstants.PKG_DOLBY_SERVICE,
                            desiredState,
                            PackageManager.DONT_KILL_APP);
                }
            } else {
                try {
                    context.stopServiceAsUser(serviceIntent(), UserHandle.CURRENT);
                } catch (RuntimeException ignored) {
                }
                if (pm.getApplicationEnabledSetting(DolbyConstants.PKG_DOLBY_SERVICE)
                        != desiredState) {
                    pm.setApplicationEnabledSetting(
                            DolbyConstants.PKG_DOLBY_SERVICE, desiredState, 0);
                }
                if (!pm.getApplicationHiddenSettingAsUser(DolbyConstants.PKG_DOLBY_SERVICE, user)) {
                    pm.setApplicationHiddenSettingAsUser(
                            DolbyConstants.PKG_DOLBY_SERVICE, true, user);
                }
            }
            return true;
        } catch (IllegalArgumentException | SecurityException e) {
            Log.e(TAG, "Failed to set XiaomiDolbyService enabled=" + enabled, e);
            return false;
        }
    }
}
