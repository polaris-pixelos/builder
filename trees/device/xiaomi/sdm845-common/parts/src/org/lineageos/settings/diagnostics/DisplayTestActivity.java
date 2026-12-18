/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.diagnostics;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import org.lineageos.settings.R;

/**
 * Fullscreen display color & dead-pixel inspection test.
 */
public class DisplayTestActivity extends AppCompatActivity {

    public static final String EXTRA_PASSED = "extra_passed";

    private static final int[] SOLID_COLORS = {
        Color.RED,
        Color.GREEN,
        Color.BLUE,
        Color.WHITE,
        Color.BLACK,
        Color.GRAY,
    };

    private FrameLayout mRoot;
    private TextView mHint;
    private int mStep = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mRoot = new FrameLayout(this);
        mHint = new TextView(this);
        mHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        mHint.setPadding(dp(20), dp(10), dp(20), dp(10));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(40);
        mRoot.addView(mHint, lp);
        setContentView(mRoot);

        hideSystemBars();
        renderStep();

        mRoot.setOnClickListener(v -> {
            mStep++;
            if (mStep < SOLID_COLORS.length + 1) {
                renderStep();
            } else {
                showResultPrompt();
            }
        });
    }

    private void hideSystemBars() {
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            controller.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
    }

    private void renderStep() {
        int pillColor;
        if (mStep < SOLID_COLORS.length) {
            int color = SOLID_COLORS[mStep];
            mRoot.setBackgroundColor(color);
            boolean lightBg = (color == Color.WHITE || color == Color.GREEN);
            mHint.setTextColor(lightBg ? Color.BLACK : Color.WHITE);
            pillColor = lightBg ? 0x28000000 : 0x55000000;
        } else {
            GradientDrawable gradient = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[] { Color.BLACK, Color.DKGRAY, Color.GRAY, Color.LTGRAY, Color.WHITE });
            mRoot.setBackground(gradient);
            mHint.setTextColor(Color.BLACK);
            pillColor = 0x66FFFFFF;
        }
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setShape(GradientDrawable.RECTANGLE);
        pillBg.setCornerRadius(dp(24));
        pillBg.setColor(pillColor);
        mHint.setBackground(pillBg);
        mHint.setText(getString(R.string.diag_display_tap_hint, mStep + 1, SOLID_COLORS.length + 1));
    }

    private void showResultPrompt() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.diag_test_display_title)
                .setMessage(R.string.diag_display_result_prompt)
                .setPositiveButton(R.string.diag_mark_pass, (d, w) -> finishWithResult(true))
                .setNegativeButton(R.string.diag_mark_fail, (d, w) -> finishWithResult(false))
                .setNeutralButton(R.string.diag_retry, (d, w) -> {
                    mStep = 0;
                    renderStep();
                })
                .setCancelable(false)
                .show();
    }

    private void finishWithResult(boolean passed) {
        Intent data = new Intent();
        data.putExtra(EXTRA_PASSED, passed);
        setResult(Activity.RESULT_OK, data);
        finish();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
