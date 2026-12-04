/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.display;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.util.Log;

import androidx.preference.PreferenceManager;

import vendor.lineage.livedisplay.DisplayMode;
import vendor.lineage.livedisplay.FloatRange;
import vendor.lineage.livedisplay.HSIC;
import vendor.lineage.livedisplay.IDisplayModes;
import vendor.lineage.livedisplay.IPictureAdjustment;

public final class DisplayColorUtils {

    private static final String TAG = "DisplayColorUtils";

    private static final String DISPLAY_MODES_SERVICE = IDisplayModes.DESCRIPTOR + "/default";
    private static final String PA_SERVICE = IPictureAdjustment.DESCRIPTOR + "/default";

    public static final String PREF_MODE_ID = "display_color_mode";
    public static final String PREF_HUE = "display_pa_hue";
    public static final String PREF_SATURATION = "display_pa_saturation";
    public static final String PREF_INTENSITY = "display_pa_intensity";
    public static final String PREF_CONTRAST = "display_pa_contrast";
    public static final String PREF_PA_CUSTOMIZED = "display_pa_customized";

    private static final int NO_SAVED_MODE = Integer.MIN_VALUE;

    private DisplayColorUtils() {
    }

    public static IDisplayModes getDisplayModesService() {
        return IDisplayModes.Stub.asInterface(ServiceManager.checkService(DISPLAY_MODES_SERVICE));
    }

    public static IPictureAdjustment getPictureAdjustmentService() {
        return IPictureAdjustment.Stub.asInterface(ServiceManager.checkService(PA_SERVICE));
    }

    public static DisplayMode[] getDisplayModes() {
        IDisplayModes hal = getDisplayModesService();
        if (hal == null) {
            return new DisplayMode[0];
        }
        try {
            DisplayMode[] modes = hal.getDisplayModes();
            return modes != null ? modes : new DisplayMode[0];
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to query display modes", e);
            return new DisplayMode[0];
        }
    }

    public static DisplayMode getCurrentDisplayMode() {
        IDisplayModes hal = getDisplayModesService();
        if (hal == null) {
            return null;
        }
        try {
            return hal.getCurrentDisplayMode();
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to read current display mode", e);
            return null;
        }
    }

    public static boolean setDisplayMode(Context context, int modeId) {
        IDisplayModes hal = getDisplayModesService();
        if (hal == null) {
            return false;
        }
        try {
            hal.setDisplayMode(modeId, true);
            getPrefs(context).edit().putInt(PREF_MODE_ID, modeId).apply();
            return true;
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to set display mode " + modeId, e);
            return false;
        }
    }

    public static HSIC getPictureAdjustment() {
        IPictureAdjustment hal = getPictureAdjustmentService();
        if (hal == null) {
            return null;
        }
        try {
            return hal.getPictureAdjustment();
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to read picture adjustment", e);
            return null;
        }
    }

    public static HSIC getDefaultPictureAdjustment() {
        IPictureAdjustment hal = getPictureAdjustmentService();
        if (hal == null) {
            return null;
        }
        try {
            return hal.getDefaultPictureAdjustment();
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to read default picture adjustment", e);
            return null;
        }
    }

    public static boolean applyPictureAdjustment(Context context, HSIC hsic) {
        IPictureAdjustment hal = getPictureAdjustmentService();
        if (hal == null || hsic == null) {
            return false;
        }
        try {
            HSIC clamped = clampHsic(hal, hsic);
            hal.setPictureAdjustment(clamped);
            getPrefs(context).edit()
                    .putFloat(PREF_HUE, clamped.hue)
                    .putFloat(PREF_SATURATION, clamped.saturation)
                    .putFloat(PREF_INTENSITY, clamped.intensity)
                    .putFloat(PREF_CONTRAST, clamped.contrast)
                    .putBoolean(PREF_PA_CUSTOMIZED, true)
                    .apply();
            return true;
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to set picture adjustment", e);
            return false;
        }
    }

    public static HSIC resetPictureAdjustment(Context context) {
        IPictureAdjustment hal = getPictureAdjustmentService();
        if (hal == null) {
            return null;
        }
        try {
            HSIC defaults = hal.getDefaultPictureAdjustment();
            if (defaults == null) {
                return null;
            }
            hal.setPictureAdjustment(defaults);
            getPrefs(context).edit()
                    .remove(PREF_HUE)
                    .remove(PREF_SATURATION)
                    .remove(PREF_INTENSITY)
                    .remove(PREF_CONTRAST)
                    .putBoolean(PREF_PA_CUSTOMIZED, false)
                    .apply();
            return defaults;
        } catch (RemoteException e) {
            Log.e(TAG, "Failed to reset picture adjustment", e);
            return null;
        }
    }

    public static void restore(Context context) {
        SharedPreferences prefs = getPrefs(context);
        int savedMode = prefs.getInt(PREF_MODE_ID, NO_SAVED_MODE);
        if (savedMode != NO_SAVED_MODE) {
            IDisplayModes dmHal = getDisplayModesService();
            if (dmHal != null) {
                try {
                    dmHal.setDisplayMode(savedMode, true);
                } catch (RemoteException e) {
                    Log.e(TAG, "Failed to restore display mode " + savedMode, e);
                }
            }
        }

        if (prefs.getBoolean(PREF_PA_CUSTOMIZED, false)) {
            IPictureAdjustment paHal = getPictureAdjustmentService();
            if (paHal != null) {
                try {
                    HSIC base = paHal.getPictureAdjustment();
                    if (base != null) {
                        HSIC restored = new HSIC();
                        restored.hue = prefs.getFloat(PREF_HUE, base.hue);
                        restored.saturation = prefs.getFloat(PREF_SATURATION, base.saturation);
                        restored.intensity = prefs.getFloat(PREF_INTENSITY, base.intensity);
                        restored.contrast = prefs.getFloat(PREF_CONTRAST, base.contrast);
                        restored.saturationThreshold = base.saturationThreshold;
                        paHal.setPictureAdjustment(clampHsic(paHal, restored));
                    }
                } catch (RemoteException e) {
                    Log.e(TAG, "Failed to restore picture adjustment", e);
                }
            }
        }
    }

    private static HSIC clampHsic(IPictureAdjustment hal, HSIC hsic) throws RemoteException {
        HSIC out = new HSIC();
        out.hue = clamp(hsic.hue, hal.getHueRange());
        out.saturation = clamp(hsic.saturation, hal.getSaturationRange());
        out.intensity = clamp(hsic.intensity, hal.getIntensityRange());
        out.contrast = clamp(hsic.contrast, hal.getContrastRange());
        out.saturationThreshold = clamp(hsic.saturationThreshold, hal.getSaturationThresholdRange());
        return out;
    }

    private static float clamp(float value, FloatRange range) {
        if (range == null) {
            return value;
        }
        return Math.max(range.min, Math.min(range.max, value));
    }

    private static SharedPreferences getPrefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }
}
