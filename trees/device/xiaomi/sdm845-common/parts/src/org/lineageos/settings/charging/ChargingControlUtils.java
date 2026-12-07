/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.charging;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.UserHandle;
import android.util.Log;

import androidx.preference.PreferenceManager;

import vendor.lineage.health.ChargingControlSupportedMode;
import vendor.lineage.health.IChargingControl;

public final class ChargingControlUtils {

    private static final String TAG = "ChargingControlUtils";
    private static final String SERVICE_NAME = IChargingControl.DESCRIPTOR + "/default";

    public static final String PREF_ENABLED = "charging_control_enabled";
    public static final String PREF_BYPASS = "charging_control_bypass";
    public static final String PREF_LIMIT = "charging_control_limit";
    public static final String ACTION_REFRESH = "org.lineageos.settings.charging.ACTION_REFRESH";

    public static final int DEFAULT_LIMIT = 80;
    public static final int MIN_LIMIT = 60;
    public static final int MAX_LIMIT = 95;
    public static final int RESUME_HYSTERESIS = 5;

    private ChargingControlUtils() {
    }

    public static IChargingControl getService() {
        return IChargingControl.Stub.asInterface(ServiceManager.checkService(SERVICE_NAME));
    }

    public static boolean isHalAvailable() {
        return getService() != null;
    }

    public static boolean supportsBypass() {
        IChargingControl hal = getService();
        if (hal == null) {
            return false;
        }
        try {
            return (hal.getSupportedMode() & ChargingControlSupportedMode.BYPASS) != 0;
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to query charging control supported modes", e);
            return false;
        }
    }

    public static Boolean isChargingEnabledHal() {
        IChargingControl hal = getService();
        if (hal == null) {
            return null;
        }
        try {
            return hal.getChargingEnabled();
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to read charging enabled state from HAL", e);
            return null;
        }
    }

    public static boolean setChargingEnabledHal(boolean enabled) {
        IChargingControl hal = getService();
        if (hal == null) {
            return false;
        }
        try {
            Boolean current = hal.getChargingEnabled();
            if (current != null && current == enabled) {
                return true;
            }
            hal.setChargingEnabled(enabled);
            return true;
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to set charging enabled=" + enabled, e);
            return false;
        }
    }

    private static SharedPreferences getPrefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    public static boolean isEnabled(Context context) {
        return getPrefs(context).getBoolean(PREF_ENABLED, false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        getPrefs(context).edit().putBoolean(PREF_ENABLED, enabled).apply();
    }

    public static boolean isBypassEnabled(Context context) {
        return getPrefs(context).getBoolean(PREF_BYPASS, false);
    }

    public static void setBypassEnabled(Context context, boolean bypass) {
        getPrefs(context).edit().putBoolean(PREF_BYPASS, bypass).apply();
    }

    public static int getLimit(Context context) {
        return clampLimit(getPrefs(context).getInt(PREF_LIMIT, DEFAULT_LIMIT));
    }

    public static void setLimit(Context context, int limit) {
        getPrefs(context).edit().putInt(PREF_LIMIT, clampLimit(limit)).apply();
    }

    public static int clampLimit(int limit) {
        return Math.max(MIN_LIMIT, Math.min(MAX_LIMIT, limit));
    }

    public static int getResumeLevel(int limit) {
        return Math.max(50, clampLimit(limit) - RESUME_HYSTERESIS);
    }

    public static void startService(Context context) {
        if (isEnabled(context)) {
            context.startServiceAsUser(new Intent(context, ChargingControlService.class),
                    UserHandle.CURRENT);
        } else if (isHalAvailable()) {
            setChargingEnabledHal(true);
        }
    }

    public static void notifyService(Context context) {
        Intent intent = new Intent(context, ChargingControlService.class);
        intent.setAction(ACTION_REFRESH);
        context.startServiceAsUser(intent, UserHandle.CURRENT);
    }
}
