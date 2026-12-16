/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.perf;

import android.os.SystemProperties;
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

    public static int getZramSizeGb() {
        String size = getZramSize();
        if (ZRAM_OFF.equals(size)) {
            return 0;
        }
        if ("1g".equals(size)) {
            return 1;
        }
        if ("2g".equals(size)) {
            return 2;
        }
        if ("4g".equals(size)) {
            return 4;
        }
        return 3;
    }

    public static String zramGbToProp(int gb) {
        switch (gb) {
            case 0:
                return ZRAM_OFF;
            case 1:
                return "1g";
            case 2:
                return "2g";
            case 4:
                return "4g";
            default:
                return "3g";
        }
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
}
