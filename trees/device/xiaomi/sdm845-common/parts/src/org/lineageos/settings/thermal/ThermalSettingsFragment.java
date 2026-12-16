/*
 * Copyright (C) 2020-2026 The LineageOS Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.lineageos.settings.thermal;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.widget.SearchView;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import com.android.settingslib.widget.UntitledPreferenceCategory;

import org.lineageos.settings.R;
import org.lineageos.settings.widget.PartsBasePreferenceFragment;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ThermalSettingsFragment extends PartsBasePreferenceFragment {

    private static final int MENU_SEARCH = Menu.FIRST;
    private static final int MENU_RESET = Menu.FIRST + 1;

    private static final class AppEntry {
        final String packageName;
        final String label;
        final Drawable icon;
        int state;

        AppEntry(String packageName, String label, Drawable icon, int state) {
            this.packageName = packageName;
            this.label = label;
            this.icon = icon;
            this.state = state;
        }
    }

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private final List<AppEntry> mAllApps = new ArrayList<>();
    private ExecutorService mExecutor;
    private ThermalUtils mThermalUtils;
    private String mQuery = "";
    private boolean mLoaded = false;

    @Override
    public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
        setPreferencesFromResource(R.xml.thermal_settings, rootKey);
        setHasOptionsMenu(true);
        mThermalUtils = new ThermalUtils(requireContext());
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

    @Override
    public void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
        MenuItem searchItem = menu.add(Menu.NONE, MENU_SEARCH, Menu.NONE, R.string.thermal_search_hint);
        searchItem.setIcon(R.drawable.ic_search);
        searchItem.setShowAsAction(
                MenuItem.SHOW_AS_ACTION_IF_ROOM | MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW);
        SearchView searchView = new SearchView(requireContext());
        searchView.setQueryHint(getString(R.string.thermal_search_hint));
        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                updateFilter(query);
                return true;
            }

            @Override
            public boolean onQueryTextChange(String newText) {
                updateFilter(newText);
                return true;
            }
        });
        searchItem.setActionView(searchView);

        menu.add(Menu.NONE, MENU_RESET, Menu.NONE, R.string.thermal_reset_all)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == MENU_RESET) {
            confirmResetAll();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void updateFilter(String query) {
        mQuery = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (mLoaded) {
            renderList();
        }
    }

    private void confirmResetAll() {
        Context context = getContext();
        if (context == null) {
            return;
        }
        new AlertDialog.Builder(context)
                .setTitle(R.string.thermal_reset_confirm_title)
                .setMessage(R.string.thermal_reset_confirm_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.thermal_reset_all, (dialog, which) -> {
                    mThermalUtils.resetAllProfiles(context);
                    for (AppEntry entry : mAllApps) {
                        entry.state = ThermalUtils.STATE_DEFAULT;
                    }
                    renderList();
                })
                .show();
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
        loading.setSummary(R.string.thermal_loading);
        screen.addPreference(loading);

        final Context appContext = context.getApplicationContext();
        mExecutor.execute(() -> {
            List<AppEntry> loaded = collectLauncherApps(appContext, mThermalUtils);
            mMainHandler.post(() -> {
                if (!isAdded()) {
                    return;
                }
                mAllApps.clear();
                mAllApps.addAll(loaded);
                mLoaded = true;
                renderList();
            });
        });
    }

    private static List<AppEntry> collectLauncherApps(Context context, ThermalUtils thermalUtils) {
        PackageManager pm = context.getPackageManager();
        Intent launcherIntent = new Intent(Intent.ACTION_MAIN, null)
                .addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = pm.queryIntentActivities(
                launcherIntent, PackageManager.ResolveInfoFlags.of(0));

        Map<String, AppEntry> dedup = new HashMap<>();
        String selfPkg = context.getPackageName();
        for (ResolveInfo info : resolved) {
            if (info.activityInfo == null || info.activityInfo.applicationInfo == null) {
                continue;
            }
            String pkg = info.activityInfo.packageName;
            if (selfPkg.equals(pkg) || dedup.containsKey(pkg)) {
                continue;
            }
            String label = info.activityInfo.applicationInfo.loadLabel(pm).toString();
            Drawable icon = info.activityInfo.applicationInfo.loadIcon(pm);
            int state = thermalUtils.getStateForPackage(pkg);
            dedup.put(pkg, new AppEntry(pkg, label, icon, state));
        }

        Collator collator = Collator.getInstance();
        List<AppEntry> result = new ArrayList<>(dedup.values());
        result.sort((a, b) -> collator.compare(a.label, b.label));
        return result;
    }

    private void renderList() {
        if (!isAdded()) {
            return;
        }
        Context context = getContext();
        PreferenceScreen screen = getPreferenceScreen();
        if (context == null || screen == null) {
            return;
        }

        screen.removeAll();
        List<AppEntry> custom = new ArrayList<>();
        List<AppEntry> normal = new ArrayList<>();

        for (AppEntry entry : mAllApps) {
            if (!TextUtils.isEmpty(mQuery)
                    && !entry.label.toLowerCase(Locale.ROOT).contains(mQuery)
                    && !entry.packageName.toLowerCase(Locale.ROOT).contains(mQuery)) {
                continue;
            }
            if (entry.state != ThermalUtils.STATE_DEFAULT) {
                custom.add(entry);
            } else {
                normal.add(entry);
            }
        }

        if (custom.isEmpty() && normal.isEmpty()) {
            Preference empty = new Preference(context);
            empty.setSelectable(false);
            empty.setSummary(R.string.thermal_empty);
            screen.addPreference(empty);
            return;
        }

        if (!custom.isEmpty()) {
            PreferenceCategory customCat = new PreferenceCategory(context);
            customCat.setTitle(R.string.thermal_category_custom);
            screen.addPreference(customCat);
            for (AppEntry entry : custom) {
                customCat.addPreference(buildAppPreference(context, entry));
            }
        }

        if (!normal.isEmpty()) {
            if (!custom.isEmpty()) {
                PreferenceCategory allCat = new PreferenceCategory(context);
                allCat.setTitle(R.string.thermal_category_all);
                screen.addPreference(allCat);
                for (AppEntry entry : normal) {
                    allCat.addPreference(buildAppPreference(context, entry));
                }
            } else {
                UntitledPreferenceCategory allCat = new UntitledPreferenceCategory(context);
                screen.addPreference(allCat);
                for (AppEntry entry : normal) {
                    allCat.addPreference(buildAppPreference(context, entry));
                }
            }
        }

        applyGroupSpacing();
    }

    private ListPreference buildAppPreference(Context context, AppEntry entry) {
        ListPreference pref = new ListPreference(context);
        pref.setPersistent(false);
        pref.setKey(entry.packageName);
        pref.setTitle(entry.label);
        pref.setDialogTitle(entry.label);
        pref.setIcon(entry.icon);
        pref.setEntries(R.array.thermal_profile_entries);
        pref.setEntryValues(R.array.thermal_profile_values);
        pref.setValue(String.valueOf(entry.state));
        updatePrefSummary(pref, entry.state);
        pref.setOnPreferenceChangeListener((p, newValue) -> {
            int newState = Integer.parseInt((String) newValue);
            entry.state = newState;
            mThermalUtils.writePackage(entry.packageName, newState);
            ThermalUtils.syncService(context);
            renderList();
            return true;
        });
        return pref;
    }

    private void updatePrefSummary(ListPreference pref, int state) {
        CharSequence[] entries = pref.getEntries();
        if (entries != null && state >= 0 && state < entries.length) {
            pref.setSummary(entries[state]);
        }
    }
}
