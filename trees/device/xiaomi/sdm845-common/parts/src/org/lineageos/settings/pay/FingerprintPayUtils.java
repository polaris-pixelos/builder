/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.pay;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.SystemProperties;
import android.os.UserHandle;
import android.text.TextUtils;
import android.util.Log;

public final class FingerprintPayUtils {

    private static final String TAG = "FingerprintPayUtils";

    public static final String PREF_WECHAT = "fingerprint_pay_wechat";
    public static final String PREF_ALIPAY = "fingerprint_pay_alipay";

    public static final String PROP_WECHAT = "persist.sys.xiaomi.pay.soter";
    public static final String PROP_ALIPAY = "persist.sys.xiaomi.pay.ifaa";

    public static final String PKG_SOTER = "com.tencent.soter.soterserver";
    public static final String PKG_IFAA = "org.ifaa.aidl.manager";

    private FingerprintPayUtils() {
    }

    public static boolean isWeChatEnabled() {
        return SystemProperties.getBoolean(PROP_WECHAT, false);
    }

    public static boolean isAlipayEnabled() {
        return SystemProperties.getBoolean(PROP_ALIPAY, false);
    }

    public static void setWeChatEnabled(Context context, boolean enabled) {
        SystemProperties.set(PROP_WECHAT, enabled ? "1" : "0");
        setPackageEnabled(context, PKG_SOTER, enabled);
    }

    public static void setAlipayEnabled(Context context, boolean enabled) {
        SystemProperties.set(PROP_ALIPAY, enabled ? "1" : "0");
        setPackageEnabled(context, PKG_IFAA, enabled);
    }

    public static boolean isPackageInstalled(Context context, String packageName) {
        try {
            context.getPackageManager().getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(
                            PackageManager.MATCH_UNINSTALLED_PACKAGES));
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    public static void syncState(Context context) {
        if (TextUtils.isEmpty(SystemProperties.get(PROP_WECHAT, ""))) {
            SystemProperties.set(PROP_WECHAT, "0");
        }
        if (TextUtils.isEmpty(SystemProperties.get(PROP_ALIPAY, ""))) {
            SystemProperties.set(PROP_ALIPAY, "0");
        }
        setPackageEnabled(context, PKG_SOTER, isWeChatEnabled());
        setPackageEnabled(context, PKG_IFAA, isAlipayEnabled());
    }

    private static void setPackageEnabled(Context context, String packageName, boolean enabled) {
        if (!isPackageInstalled(context, packageName)) {
            return;
        }
        PackageManager pm = context.getPackageManager();
        UserHandle user = UserHandle.of(context.getUserId());
        int desiredState = enabled
                ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                : PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        try {
            if (enabled) {
                if (pm.getApplicationHiddenSettingAsUser(packageName, user)) {
                    pm.setApplicationHiddenSettingAsUser(packageName, false, user);
                }
                if (pm.getApplicationEnabledSetting(packageName) != desiredState) {
                    pm.setApplicationEnabledSetting(
                            packageName, desiredState, PackageManager.DONT_KILL_APP);
                }
            } else {
                if (pm.getApplicationEnabledSetting(packageName) != desiredState) {
                    pm.setApplicationEnabledSetting(packageName, desiredState, 0);
                }
                // Persistent system apps (e.g. prebuilt SoterService) are still started at boot
                // when only disabled; hiding excludes them from getPersistentApplications() and
                // terminates any running persistent process immediately.
                if (!pm.getApplicationHiddenSettingAsUser(packageName, user)) {
                    pm.setApplicationHiddenSettingAsUser(packageName, true, user);
                }
            }
        } catch (IllegalArgumentException | SecurityException e) {
            Log.e(TAG, "Failed to set enabled=" + enabled + " for " + packageName, e);
        }
    }
}
