/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.perf;

import android.app.AppOpsManager;
import android.content.ContentResolver;
import android.content.Context;
import android.os.SystemProperties;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

public final class PerformanceUtils {

    private static final String TAG = "PerformanceUtils";

    public static final String PREF_PROFILE = "perf_profile";
    public static final String PREF_ZRAM_SIZE = "zram_size";
    public static final String PREF_ZRAM_COMP = "zram_comp";

    public static final String PROP_PROFILE = "persist.sys.xiaomi.perf.profile";
    public static final String PROP_ZRAM_SIZE = "persist.sys.xiaomi.zram.size";
    public static final String PROP_ZRAM_COMP = "persist.sys.xiaomi.zram.comp";

    public static final String PROFILE_BALANCED = "balanced";
    public static final String ZRAM_OFF = "off";
    public static final String ZRAM_DEFAULT_SIZE = "3g";
    public static final String ZRAM_DEFAULT_COMP = "lz4";

    private static final String SETTING_CACHED_APPS_FREEZER = "cached_apps_freezer";

    private PerformanceUtils() {
    }

    public static String getKernelProfile() {
        String value = SystemProperties.get(PROP_PROFILE, "");
        return TextUtils.isEmpty(value) ? PROFILE_BALANCED : value;
    }

    public static void setKernelProfile(String profile) {
        SystemProperties.set(PROP_PROFILE, profile);
    }

    public static String getZramSize() {
        String value = SystemProperties.get(PROP_ZRAM_SIZE, "");
        return TextUtils.isEmpty(value) ? ZRAM_DEFAULT_SIZE : value;
    }

    public static void setZramSize(String size) {
        SystemProperties.set(PROP_ZRAM_SIZE, size);
    }

    public static String getZramCompression() {
        String value = SystemProperties.get(PROP_ZRAM_COMP, "");
        return TextUtils.isEmpty(value) ? ZRAM_DEFAULT_COMP : value;
    }

    public static void setZramCompression(String algorithm) {
        SystemProperties.set(PROP_ZRAM_COMP, algorithm);
    }

    public static long getActiveSwapMb() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("SwapTotal:")) {
                    String[] parts = line.trim().split("\\s+");
                    if (parts.length >= 2) {
                        long kb = Long.parseLong(parts[1]);
                        return kb / 1024L;
                    }
                }
            }
        } catch (IOException | NumberFormatException e) {
            Log.e(TAG, "Failed to read SwapTotal from /proc/meminfo", e);
        }
        return 0L;
    }

    public static boolean isCachedAppsFreezerEnabled(Context context) {
        String value = Settings.Global.getString(
                context.getContentResolver(), SETTING_CACHED_APPS_FREEZER);
        return !"disabled".equals(value);
    }

    public static void setCachedAppsFreezerEnabled(Context context, boolean enabled) {
        ContentResolver cr = context.getContentResolver();
        Settings.Global.putString(cr, SETTING_CACHED_APPS_FREEZER,
                enabled ? "enabled" : "disabled");
    }

    public static boolean isAppBackgroundRestricted(Context context, int uid, String packageName) {
        AppOpsManager appOps = context.getSystemService(AppOpsManager.class);
        if (appOps == null) {
            return false;
        }
        int mode = appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_RUN_ANY_IN_BACKGROUND, uid, packageName);
        return mode == AppOpsManager.MODE_IGNORED;
    }

    public static void setAppBackgroundRestricted(
            Context context, int uid, String packageName, boolean restricted) {
        AppOpsManager appOps = context.getSystemService(AppOpsManager.class);
        if (appOps == null) {
            return;
        }
        try {
            int code = AppOpsManager.strOpToOp(AppOpsManager.OPSTR_RUN_ANY_IN_BACKGROUND);
            appOps.setMode(code, uid, packageName,
                    restricted ? AppOpsManager.MODE_IGNORED : AppOpsManager.MODE_ALLOWED);
        } catch (SecurityException | IllegalArgumentException e) {
            Log.e(TAG, "Failed to update background restriction for " + packageName, e);
        }
    }
}
