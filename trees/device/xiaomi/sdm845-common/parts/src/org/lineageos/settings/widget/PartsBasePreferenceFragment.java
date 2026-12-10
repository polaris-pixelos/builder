/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.widget;

import android.content.Context;
import android.os.Bundle;
import android.view.View;

import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceScreen;

import com.android.settingslib.widget.GroupSectionDividerMixin;
import com.android.settingslib.widget.SettingsBasePreferenceFragment;
import com.android.settingslib.widget.SettingsThemeHelper;

import org.lineageos.settings.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared base for all XiaomiParts pages.
 *
 * Unifies the PixelOS 17 M3 Expressive card presentation across pages using the
 * mechanisms already provided by SettingsLib:
 * - card corner radii come from the SettingsLib expressive round backgrounds
 *   (settingslib_preference_corner_radius = 20dp group outer corners, 4dp inner);
 * - intra-group item spacing comes from SettingsBasePreferenceFragment
 *   (MarginItemDecoration, settingslib_expressive_space_extrasmall1 = 2dp);
 * - inter-group spacing: titled PreferenceCategory headers and the native
 *   UntitledPreferenceCategory already carry the expressive spacing; for the
 *   remaining adjacent card groups an invisible {@link GroupSpacerPreference}
 *   row is inserted here whose height matches the native inter-group margin
 *   (settingslib_expressive_space_extrasmall6 = 12dp);
 * - row summaries are constrained to a single line on every page via the
 *   ThemeOverlay.XiaomiParts.Expressive overlay, which only overrides
 *   expressivePreferenceTextFrameSummaryStyle and keeps all card tokens intact.
 */
public abstract class PartsBasePreferenceFragment extends SettingsBasePreferenceFragment {

    private boolean mSpacingPass;

    @Override
    public void onAttach(Context context) {
        super.onAttach(context);
        if (SettingsThemeHelper.isExpressiveTheme(context)) {
            // Applied after CollapsingToolbarBaseActivity has applied the
            // expressive theme and before preference inflation.
            context.getTheme().applyStyle(
                    R.style.ThemeOverlay_XiaomiParts_Expressive, true);
        }
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        applyGroupSpacing();
    }

    @Override
    public void setPreferenceScreen(PreferenceScreen preferenceScreen) {
        if (mSpacingPass) {
            // Re-entrant call from our own ordering update; don't recurse.
            super.setPreferenceScreen(preferenceScreen);
            return;
        }
        super.setPreferenceScreen(preferenceScreen);
        if (preferenceScreen != null && getView() != null) {
            applyGroupSpacing();
        }
    }

    /**
     * Inserts a group spacer between adjacent top-level card groups that carry
     * no native spacing of their own, so all pages share the same inter-group
     * gap and each group keeps its full outer corner radius. Idempotent:
     * existing spacers are kept, never duplicated. Pages that rebuild their
     * hierarchy dynamically should call this again after repopulating.
     */
    protected void applyGroupSpacing() {
        PreferenceScreen screen = getPreferenceScreen();
        if (screen == null || getContext() == null
                || !SettingsThemeHelper.isExpressiveTheme(requireContext())) {
            return;
        }

        // Collect insertion points first; mutating the group while iterating
        // would shift indices.
        List<Integer> insertBefore = new ArrayList<>();
        boolean previousWasCard = false;
        for (int i = 0; i < screen.getPreferenceCount(); i++) {
            Preference preference = screen.getPreference(i);
            if (preference instanceof GroupSpacerPreference) {
                previousWasCard = false;
                continue;
            }
            boolean isCard = startsCardGroup(preference);
            if (isCard && previousWasCard) {
                insertBefore.add(i);
            }
            previousWasCard = isCard;
        }
        if (insertBefore.isEmpty()) {
            return;
        }

        // Assign sequential orders and slot spacers in between, then re-sort
        // by re-binding the screen (addPreference() only appends).
        int order = 0;
        int insertIdx = 0;
        int count = screen.getPreferenceCount();
        for (int i = 0; i < count; i++) {
            if (insertIdx < insertBefore.size() && insertBefore.get(insertIdx) == i) {
                GroupSpacerPreference spacer = new GroupSpacerPreference(requireContext());
                spacer.setOrder(order++);
                screen.addPreference(spacer);
                insertIdx++;
            }
            screen.getPreference(i).setOrder(order++);
        }
        screen.setOrderingAsAdded(false);
        mSpacingPass = true;
        try {
            setPreferenceScreen(screen);
        } finally {
            mSpacingPass = false;
        }
    }

    /**
     * Whether this top-level preference begins a rounded card group. Section
     * dividers (categories, intro/footer, main switch) already carry their own
     * spacing in the expressive layouts and must not get extra spacers.
     */
    private static boolean startsCardGroup(Preference preference) {
        if (preference instanceof GroupSectionDividerMixin
                || preference instanceof PreferenceCategory) {
            return false;
        }
        if (preference instanceof PreferenceGroup group) {
            return group.getPreferenceCount() > 0;
        }
        return true;
    }

    /**
     * Invisible inter-group spacer. Implements GroupSectionDividerMixin so the
     * SettingsPreferenceGroupAdapter treats it as a section boundary: the cards
     * above and below keep their full outer corner radius.
     */
    public static class GroupSpacerPreference extends Preference
            implements GroupSectionDividerMixin {

        public GroupSpacerPreference(Context context) {
            super(context);
            setLayoutResource(R.layout.parts_preference_group_spacer);
            setSelectable(false);
            setPersistent(false);
        }
    }
}