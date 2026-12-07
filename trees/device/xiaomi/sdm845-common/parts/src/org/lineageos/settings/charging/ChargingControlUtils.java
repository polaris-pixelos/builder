/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.charging;

import android.os.RemoteException;
import android.os.ServiceManager;
import android.util.Log;

import vendor.lineage.health.ChargingControlSupportedMode;
import vendor.lineage.health.IChargingControl;

public final class ChargingControlUtils {

    private static final String TAG = "ChargingControlUtils";
    private static final String SERVICE_NAME = IChargingControl.DESCRIPTOR + "/default";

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
}
