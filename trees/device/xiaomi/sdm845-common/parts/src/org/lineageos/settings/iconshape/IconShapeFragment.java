/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.iconshape;

import android.content.Context;
import android.content.om.OverlayInfo;
import android.content.om.OverlayManager;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.UserHandle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;

import org.json.JSONObject;
import org.lineageos.settings.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Visual Material 3 Expressive icon shape picker with live 6-icon preview
 * and selectable shape tile grid (no popup dialog).
 */
public class IconShapeFragment extends Fragment {

    private static final String TAG = "IconShapeFragment";
    private static final String OVERLAY_CATEGORY_ICON_SHAPE =
            "android.theme.customization.adaptive_icon_shape";
    private static final String SETTING_THEME_PACKAGES =
            "theme_customization_overlay_packages";

    private static final class ShapeOption {
        @Nullable final String overlayPackage;
        @StringRes final int labelRes;
        final String maskPath;

        ShapeOption(@Nullable String overlayPackage, @StringRes int labelRes, String maskPath) {
            this.overlayPackage = overlayPackage;
            this.labelRes = labelRes;
            this.maskPath = maskPath;
        }
    }

    private static final class PreviewApp {
        @DrawableRes final int iconRes;
        @StringRes final int labelRes;
        final int toneGroup;

        PreviewApp(@DrawableRes int iconRes, @StringRes int labelRes, int toneGroup) {
            this.iconRes = iconRes;
            this.labelRes = labelRes;
            this.toneGroup = toneGroup;
        }
    }

    private static final ShapeOption[] SHAPE_OPTIONS = {
        new ShapeOption(
                null,
                R.string.icon_shape_circle,
                "M50,0 C77.61,0 100,22.39 100,50 C100,77.61 77.61,100 50,100 "
                        + "C22.39,100 0,77.61 0,50 C0,22.39 22.39,0 50,0 Z"),
        new ShapeOption(
                "com.android.theme.icon.roundedrect",
                R.string.icon_shape_rounded_rect,
                "M50,0 L78,0 C90.15,0 100,9.85 100,22 L100,78 C100,90.15 90.15,100 78,100 "
                        + "L22,100 C9.85,100 0,90.15 0,78 L0,22 C0,9.85 9.85,0 22,0 L50,0 Z"),
        new ShapeOption(
                "com.android.theme.icon.squircle",
                R.string.icon_shape_squircle,
                "M50,0 C10,0 0,10 0,50 0,90 10,100 50,100 90,100 100,90 100,50 "
                        + "100,10 90,0 50,0 Z"),
        new ShapeOption(
                "com.android.theme.icon.pebble",
                R.string.icon_shape_pebble,
                "M55,0 C25,0 0,25 0,50 0,78 28,100 55,100 85,100 100,85 100,58 "
                        + "100,30 86,0 55,0 Z"),
        new ShapeOption(
                "com.android.theme.icon.teardrop",
                R.string.icon_shape_teardrop,
                "M50,0 C77.6,0 100,22.4 100,50 L100,88 C100,94.6 94.6,100 88,100 "
                        + "L50,100 C22.4,100 0,77.6 0,50 C0,22.4 22.4,0 50,0 Z"),
    };

    private static final PreviewApp[] PREVIEW_APPS = {
        new PreviewApp(R.drawable.ic_preview_phone, R.string.icon_shape_preview_phone, 0),
        new PreviewApp(R.drawable.ic_preview_messages, R.string.icon_shape_preview_messages, 1),
        new PreviewApp(R.drawable.ic_preview_camera, R.string.icon_shape_preview_camera, 2),
        new PreviewApp(R.drawable.ic_preview_browser, R.string.icon_shape_preview_browser, 1),
        new PreviewApp(R.drawable.ic_preview_photos, R.string.icon_shape_preview_photos, 2),
        new PreviewApp(R.drawable.ic_preview_settings, R.string.icon_shape_preview_settings, 0),
    };

    private static final class OptionTileHolder {
        final ShapeOption option;
        final LinearLayout container;
        final ShapeMaskView shapeView;
        final TextView labelView;

        OptionTileHolder(ShapeOption option, LinearLayout container,
                ShapeMaskView shapeView, TextView labelView) {
            this.option = option;
            this.container = container;
            this.shapeView = shapeView;
            this.labelView = labelView;
        }
    }

    private final List<ShapeMaskView> mPreviewViews = new ArrayList<>();
    private final List<OptionTileHolder> mOptionTiles = new ArrayList<>();
    private TextView mPreviewBadge;
    private OverlayManager mOverlayManager;
    private int mSelectedIndex = 0;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.icon_shape_fragment, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Context context = requireContext();
        mOverlayManager = context.getSystemService(OverlayManager.class);

        View previewCard = view.findViewById(R.id.icon_shape_preview_card);
        applyCardBackground(previewCard, resolveSurfaceContainerColor(context), 28f, 0, 0f);

        mPreviewBadge = view.findViewById(R.id.icon_shape_preview_badge);
        applyCardBackground(mPreviewBadge, resolveBadgeBgColor(context), 16f, 0, 0f);
        mPreviewBadge.setTextColor(resolveOnPrimaryContainerColor(context));

        GridLayout previewGrid = view.findViewById(R.id.icon_shape_preview_grid);
        buildPreviewGrid(context, previewGrid);

        GridLayout optionsGrid = view.findViewById(R.id.icon_shape_options_grid);
        buildOptionsGrid(context, optionsGrid);

        mSelectedIndex = detectActiveShapeIndex();
        updateVisualSelection(false);
    }

    @Override
    public void onResume() {
        super.onResume();
        int active = detectActiveShapeIndex();
        if (active != mSelectedIndex) {
            mSelectedIndex = active;
            updateVisualSelection(false);
        }
    }

    private void buildPreviewGrid(Context context, GridLayout grid) {
        grid.removeAllViews();
        mPreviewViews.clear();
        int iconPx = dpToPx(context, 52);
        int cellPad = dpToPx(context, 8);
        int labelTop = dpToPx(context, 6);
        int labelColor = resolveAttrColor(context, android.R.attr.textColorPrimary);

        for (int i = 0; i < PREVIEW_APPS.length; i++) {
            PreviewApp app = PREVIEW_APPS[i];
            LinearLayout cell = new LinearLayout(context);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(cellPad, cellPad, cellPad, cellPad);

            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.rowSpec = GridLayout.spec(i / 3);
            lp.columnSpec = GridLayout.spec(i % 3, 1f);
            cell.setLayoutParams(lp);

            ShapeMaskView iconView = new ShapeMaskView(context);
            iconView.setLayoutParams(new LinearLayout.LayoutParams(iconPx, iconPx));
            iconView.setFillColor(resolvePreviewFillColor(context, app.toneGroup));
            iconView.setGlyph(app.iconRes, resolvePreviewGlyphColor(context, app.toneGroup));
            mPreviewViews.add(iconView);

            TextView label = new TextView(context);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            labelLp.topMargin = labelTop;
            label.setLayoutParams(labelLp);
            label.setText(app.labelRes);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            label.setTextColor(labelColor);
            label.setMaxLines(1);
            label.setEllipsize(TextUtils.TruncateAt.END);

            cell.addView(iconView);
            cell.addView(label);
            grid.addView(cell);
        }
    }

    private void buildOptionsGrid(Context context, GridLayout grid) {
        grid.removeAllViews();
        mOptionTiles.clear();
        int margin = dpToPx(context, 6);
        int padV = dpToPx(context, 14);
        int padH = dpToPx(context, 8);
        int shapePx = dpToPx(context, 42);
        int labelTop = dpToPx(context, 10);

        for (int i = 0; i < SHAPE_OPTIONS.length; i++) {
            final int index = i;
            ShapeOption option = SHAPE_OPTIONS[i];

            LinearLayout tile = new LinearLayout(context);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(padH, padV, padH, padV);
            tile.setClickable(true);
            tile.setFocusable(true);
            tile.setContentDescription(context.getString(option.labelRes));

            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = 0;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.rowSpec = GridLayout.spec(i / 3);
            lp.columnSpec = GridLayout.spec(i % 3, 1f);
            lp.setMargins(margin, margin, margin, margin);
            tile.setLayoutParams(lp);

            ShapeMaskView maskView = new ShapeMaskView(context);
            maskView.setLayoutParams(new LinearLayout.LayoutParams(shapePx, shapePx));
            maskView.setMaskPath(option.maskPath);

            TextView label = new TextView(context);
            LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            labelLp.topMargin = labelTop;
            label.setLayoutParams(labelLp);
            label.setText(option.labelRes);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(1);
            label.setEllipsize(TextUtils.TruncateAt.END);

            tile.addView(maskView);
            tile.addView(label);
            tile.setOnClickListener(v -> onOptionClicked(index));

            grid.addView(tile);
            mOptionTiles.add(new OptionTileHolder(option, tile, maskView, label));
        }
    }

    private void onOptionClicked(int index) {
        if (index == mSelectedIndex) {
            return;
        }
        ShapeOption target = SHAPE_OPTIONS[index];
        if (!applyShapeOverlay(target.overlayPackage)) {
            Toast.makeText(requireContext(), R.string.icon_shape_apply_failed,
                    Toast.LENGTH_SHORT).show();
            return;
        }
        mSelectedIndex = index;
        updateVisualSelection(true);
    }

    private int detectActiveShapeIndex() {
        if (mOverlayManager == null) {
            return 0;
        }
        UserHandle user = UserHandle.of(UserHandle.myUserId());
        for (int i = 1; i < SHAPE_OPTIONS.length; i++) {
            String pkg = SHAPE_OPTIONS[i].overlayPackage;
            if (pkg == null) {
                continue;
            }
            try {
                OverlayInfo info = mOverlayManager.getOverlayInfo(pkg, user);
                if (info != null && info.isEnabled()) {
                    return i;
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to query overlay " + pkg, e);
            }
        }
        return 0;
    }

    private boolean applyShapeOverlay(@Nullable String targetPackage) {
        if (mOverlayManager == null) {
            return false;
        }
        UserHandle user = UserHandle.of(UserHandle.myUserId());
        try {
            if (targetPackage == null) {
                for (int i = 1; i < SHAPE_OPTIONS.length; i++) {
                    String pkg = SHAPE_OPTIONS[i].overlayPackage;
                    if (pkg != null) {
                        OverlayInfo info = mOverlayManager.getOverlayInfo(pkg, user);
                        if (info != null && info.isEnabled()) {
                            mOverlayManager.setEnabled(pkg, false, user);
                        }
                    }
                }
            } else {
                mOverlayManager.setEnabledExclusiveInCategory(targetPackage, user);
            }
            syncThemeCustomizationSetting(targetPackage);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to apply icon shape overlay: " + targetPackage, e);
            return false;
        }
    }

    private void syncThemeCustomizationSetting(@Nullable String targetPackage) {
        try {
            Context context = requireContext();
            String current = Settings.Secure.getStringForUser(
                    context.getContentResolver(), SETTING_THEME_PACKAGES, UserHandle.myUserId());
            JSONObject json = TextUtils.isEmpty(current) ? new JSONObject() : new JSONObject(current);
            if (targetPackage == null) {
                json.remove(OVERLAY_CATEGORY_ICON_SHAPE);
            } else {
                json.put(OVERLAY_CATEGORY_ICON_SHAPE, targetPackage);
            }
            Settings.Secure.putStringForUser(context.getContentResolver(),
                    SETTING_THEME_PACKAGES, json.toString(), UserHandle.myUserId());
        } catch (Exception e) {
            Log.w(TAG, "Unable to sync theme_customization_overlay_packages", e);
        }
    }

    private void updateVisualSelection(boolean animate) {
        Context context = requireContext();
        ShapeOption active = SHAPE_OPTIONS[mSelectedIndex];

        for (ShapeMaskView preview : mPreviewViews) {
            preview.setMaskPath(active.maskPath);
            if (animate) {
                preview.animate().cancel();
                preview.setScaleX(0.88f);
                preview.setScaleY(0.88f);
                preview.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(200)
                        .setInterpolator(new OvershootInterpolator(1.4f))
                        .start();
            }
        }
        mPreviewBadge.setText(context.getString(R.string.icon_shape_current_badge,
                context.getString(active.labelRes)));

        int selectedCardBg = resolvePrimaryContainerColor(context);
        int unselectedCardBg = resolveSurfaceContainerColor(context);
        int selectedBorder = resolveAccentColor(context);
        int unselectedBorder = resolveOutlineColor(context);
        int selectedText = resolveOnPrimaryContainerColor(context);
        int unselectedText = resolveAttrColor(context, android.R.attr.textColorPrimary);
        int selectedShapeFill = resolveAccentColor(context);
        int unselectedShapeFill = resolveUnselectedShapeFillColor(context);
        int unselectedShapeStroke = resolveAttrColor(context, android.R.attr.textColorSecondary);
        float shapeStrokePx = dpToPx(context, 2);

        for (int i = 0; i < mOptionTiles.size(); i++) {
            OptionTileHolder holder = mOptionTiles.get(i);
            boolean selected = (i == mSelectedIndex);
            holder.container.setSelected(selected);

            applyCardBackground(
                    holder.container,
                    selected ? selectedCardBg : unselectedCardBg,
                    20f,
                    selected ? selectedBorder : unselectedBorder,
                    selected ? 2f : 1f);

            if (selected) {
                holder.shapeView.setFillColor(selectedShapeFill);
                holder.shapeView.setStroke(0, 0f);
                holder.labelView.setTextColor(selectedText);
                holder.labelView.setTypeface(null, Typeface.BOLD);
            } else {
                holder.shapeView.setFillColor(unselectedShapeFill);
                holder.shapeView.setStroke(unselectedShapeStroke, shapeStrokePx);
                holder.labelView.setTextColor(unselectedText);
                holder.labelView.setTypeface(null, Typeface.NORMAL);
            }
        }
    }

    private void applyCardBackground(View view, @ColorInt int fillColor, float cornerRadiusDp,
            @ColorInt int strokeColor, float strokeWidthDp) {
        Context context = view.getContext();
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(dpToPx(context, cornerRadiusDp));
        bg.setColor(fillColor);
        if (strokeWidthDp > 0f) {
            bg.setStroke(dpToPx(context, strokeWidthDp), strokeColor);
        }
        view.setBackground(bg);
    }

    private static boolean isNightMode(Context context) {
        int mask = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    @ColorInt
    private static int resolveSurfaceContainerColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_neutral1_800
                : android.R.color.system_neutral1_50);
    }

    @ColorInt
    private static int resolvePrimaryContainerColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_accent1_700
                : android.R.color.system_accent1_100);
    }

    @ColorInt
    private static int resolveBadgeBgColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_accent1_800
                : android.R.color.system_accent1_100);
    }

    @ColorInt
    private static int resolveOnPrimaryContainerColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_accent1_100
                : android.R.color.system_accent1_900);
    }

    @ColorInt
    private static int resolveAccentColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_accent1_200
                : android.R.color.system_accent1_600);
    }

    @ColorInt
    private static int resolveOutlineColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_neutral2_700
                : android.R.color.system_neutral2_200);
    }

    @ColorInt
    private static int resolveUnselectedShapeFillColor(Context context) {
        return context.getColor(isNightMode(context)
                ? android.R.color.system_neutral2_700
                : android.R.color.system_neutral2_100);
    }

    @ColorInt
    private static int resolvePreviewFillColor(Context context, int toneGroup) {
        boolean night = isNightMode(context);
        switch (toneGroup) {
            case 1:
                return context.getColor(night
                        ? android.R.color.system_accent2_700
                        : android.R.color.system_accent2_100);
            case 2:
                return context.getColor(night
                        ? android.R.color.system_accent3_700
                        : android.R.color.system_accent3_100);
            default:
                return context.getColor(night
                        ? android.R.color.system_accent1_700
                        : android.R.color.system_accent1_100);
        }
    }

    @ColorInt
    private static int resolvePreviewGlyphColor(Context context, int toneGroup) {
        boolean night = isNightMode(context);
        switch (toneGroup) {
            case 1:
                return context.getColor(night
                        ? android.R.color.system_accent2_100
                        : android.R.color.system_accent2_800);
            case 2:
                return context.getColor(night
                        ? android.R.color.system_accent3_100
                        : android.R.color.system_accent3_800);
            default:
                return context.getColor(night
                        ? android.R.color.system_accent1_100
                        : android.R.color.system_accent1_800);
        }
    }

    @ColorInt
    private static int resolveAttrColor(Context context, int attr) {
        TypedValue tv = new TypedValue();
        context.getTheme().resolveAttribute(attr, tv, true);
        if (tv.resourceId != 0) {
            return context.getColor(tv.resourceId);
        }
        return tv.data;
    }

    private static int dpToPx(Context context, float dp) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, dp, context.getResources().getDisplayMetrics()));
    }
}
