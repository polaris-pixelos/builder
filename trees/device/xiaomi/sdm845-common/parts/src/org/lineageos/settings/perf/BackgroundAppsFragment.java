/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.perf;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceScreen;
import androidx.preference.SwitchPreferenceCompat;

import org.lineageos.settings.R;

import java.text.Collator;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class BackgroundAppsFragment extends PreferenceFragmentCompat {

    private static final class AppEntry {
        final String packageName;
        final int uid;
        final CharSequence label;
        final Drawable icon;
        final boolean restricted;

        AppEntry(String packageName, int uid, CharSequence label, Drawable icon,
                boolean restricted) {
            this.packageName = packageName;
            this.uid = uid;
            this.label = label;
            this.icon = icon;
            this.restricted = restricted;
        }
    }

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService mExecutor;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.background_apps_settings, rootKey);
        mExecutor = Executors.newSingleThreadExecutor();
        loadAppsAsync();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (mExecutor != null) {
            mExecutor.shutdownNow();
            mExecutor = null;
        }
    }

    private void loadAppsAsync() {
        PreferenceScreen screen = getPreferenceScreen();
        Context context = getContext();
        if (screen == null || context == null) {
            return;
        }

        screen.removeAll();
        Preference loading = new Preference(context);
        loading.setSelectable(false);
        loading.setSummary(R.string.bg_apps_loading);
        screen.addPreference(loading);

        final Context appContext = context.getApplicationContext();
        mExecutor.execute(() -> {
            List<AppEntry> entries = collectUserApps(appContext);
            mMainHandler.post(() -> populateScreen(entries));
        });
    }

    private static List<AppEntry> collectUserApps(Context context) {
        PackageManager pm = context.getPackageManager();
        String selfPkg = context.getPackageName();
        List<ApplicationInfo> apps = pm.getInstalledApplications(
                PackageManager.ApplicationInfoFlags.of(0));
        List<AppEntry> result = new ArrayList<>();

        for (ApplicationInfo ai : apps) {
            if ((ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                continue;
            }
            if (selfPkg.equals(ai.packageName)) {
                continue;
            }
            CharSequence label = ai.loadLabel(pm);
            Drawable icon = ai.loadIcon(pm);
            boolean restricted = PerformanceUtils.isAppBackgroundRestricted(
                    context, ai.uid, ai.packageName);
            result.add(new AppEntry(ai.packageName, ai.uid, label, icon, restricted));
        }

        Collator collator = Collator.getInstance();
        result.sort((a, b) -> {
            if (a.restricted != b.restricted) {
                return a.restricted ? -1 : 1;
            }
            return collator.compare(a.label.toString(), b.label.toString());
        });
        return result;
    }

    private void populateScreen(List<AppEntry> entries) {
        if (!isAdded()) {
            return;
        }
        Context context = getContext();
        PreferenceScreen screen = getPreferenceScreen();
        if (context == null || screen == null) {
            return;
        }

        screen.removeAll();
        if (entries.isEmpty()) {
            Preference empty = new Preference(context);
            empty.setSelectable(false);
            empty.setSummary(R.string.bg_apps_empty);
            screen.addPreference(empty);
            return;
        }

        for (AppEntry entry : entries) {
            SwitchPreferenceCompat pref = new SwitchPreferenceCompat(context);
            pref.setPersistent(false);
            pref.setKey(entry.packageName);
            pref.setTitle(entry.label);
            pref.setIcon(entry.icon);
            pref.setChecked(entry.restricted);
            pref.setSummary(entry.restricted
                    ? R.string.bg_apps_restricted
                    : R.string.bg_apps_allowed);
            pref.setOnPreferenceChangeListener((p, newValue) -> {
                boolean restricted = Boolean.TRUE.equals(newValue);
                PerformanceUtils.setAppBackgroundRestricted(
                        context, entry.uid, entry.packageName, restricted);
                p.setSummary(restricted
                        ? R.string.bg_apps_restricted
                        : R.string.bg_apps_allowed);
                return true;
            });
            screen.addPreference(pref);
        }
    }
}
