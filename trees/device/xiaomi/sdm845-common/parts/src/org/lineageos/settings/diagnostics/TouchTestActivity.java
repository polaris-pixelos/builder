/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.diagnostics;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;

import org.lineageos.settings.R;

/**
 * Fullscreen interactive multi-touch and grid coverage test.
 */
public class TouchTestActivity extends AppCompatActivity {

    public static final String EXTRA_PASSED = "extra_passed";

    private TouchGridView mTouchView;
    private TextView mStatusView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF121316);

        mTouchView = new TouchGridView(this);
        root.addView(mTouchView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_HORIZONTAL);
        bar.setPadding(dp(16), dp(14), dp(16), dp(14));
        GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(0xE61E2025);
        barBg.setCornerRadius(dp(24));
        barBg.setStroke(dp(1), 0x33FFFFFF);
        bar.setBackground(barBg);

        mStatusView = new TextView(this);
        mStatusView.setTextColor(Color.WHITE);
        mStatusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        mStatusView.setText(getString(R.string.diag_touch_status_format, 0, 0,
                TouchGridView.COLS * TouchGridView.ROWS));
        bar.addView(mStatusView);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        buttons.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = dp(10);
        buttons.setLayoutParams(btnRowLp);

        TextView clearBtn = createBarButton(R.string.diag_clear, 0xFF333740, Color.WHITE, false);
        clearBtn.setOnClickListener(v -> {
            mTouchView.clearGrid();
            updateStatus(0, 0);
        });

        TextView failBtn = createBarButton(R.string.diag_mark_fail, 0xFF602424, 0xFFFFDAD6, true);
        failBtn.setOnClickListener(v -> finishWithResult(false));

        TextView passBtn = createBarButton(R.string.diag_mark_pass, 0xFF1E5631, 0xFFC8F7C5, true);
        passBtn.setOnClickListener(v -> finishWithResult(true));

        buttons.addView(clearBtn);
        buttons.addView(failBtn);
        buttons.addView(passBtn);
        bar.addView(buttons);

        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        barLp.bottomMargin = dp(28);
        root.addView(bar, barLp);

        mTouchView.setListener(this::updateStatus);
        setContentView(root);
        hideSystemBars();
    }

    private TextView createBarButton(@StringRes int labelRes, int fillColor, int textColor,
            boolean addMarginStart) {
        TextView btn = new TextView(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        if (addMarginStart) {
            lp.setMarginStart(dp(8));
        }
        btn.setLayoutParams(lp);
        btn.setText(labelRes);
        btn.setTextColor(textColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(16), dp(10), dp(16), dp(10));
        btn.setClickable(true);
        btn.setFocusable(true);

        float radius = dp(20);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(radius);
        bg.setColor(fillColor);

        GradientDrawable mask = new GradientDrawable();
        mask.setShape(GradientDrawable.RECTANGLE);
        mask.setCornerRadius(radius);
        mask.setColor(Color.WHITE);

        btn.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), bg, mask));
        return btn;
    }

    private void updateStatus(int activePointers, int touchedCells) {
        mStatusView.setText(getString(R.string.diag_touch_status_format,
                activePointers, touchedCells, TouchGridView.COLS * TouchGridView.ROWS));
    }

    private void hideSystemBars() {
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
            controller.setSystemBarsBehavior(
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        }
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

    private static final class TouchGridView extends View {
        static final int COLS = 6;
        static final int ROWS = 10;

        interface OnTouchStatsListener {
            void onStatsChanged(int activePointers, int touchedCells);
        }

        private final boolean[][] mTouched = new boolean[ROWS][COLS];
        private final Paint mGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mCellPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint mPointerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float[] mPointerX = new float[10];
        private final float[] mPointerY = new float[10];
        private int mActiveCount = 0;
        private int mTouchedCount = 0;
        private OnTouchStatsListener mListener;

        TouchGridView(Context context) {
            super(context);
            mGridPaint.setStyle(Paint.Style.STROKE);
            mGridPaint.setColor(0x44FFFFFF);
            mGridPaint.setStrokeWidth(2f);

            mCellPaint.setStyle(Paint.Style.FILL);
            mCellPaint.setColor(0x994CAF50);

            mPointerPaint.setStyle(Paint.Style.FILL);
            mPointerPaint.setColor(0xFF8AB4F8);
        }

        void setListener(OnTouchStatsListener listener) {
            mListener = listener;
        }

        void clearGrid() {
            for (int r = 0; r < ROWS; r++) {
                for (int c = 0; c < COLS; c++) {
                    mTouched[r][c] = false;
                }
            }
            mTouchedCount = 0;
            mActiveCount = 0;
            invalidate();
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                mActiveCount = 0;
            } else {
                int count = Math.min(event.getPointerCount(), mPointerX.length);
                mActiveCount = count;
                int w = Math.max(1, getWidth());
                int h = Math.max(1, getHeight());
                for (int i = 0; i < count; i++) {
                    float x = event.getX(i);
                    float y = event.getY(i);
                    mPointerX[i] = x;
                    mPointerY[i] = y;
                    int col = Math.max(0, Math.min(COLS - 1, (int) (x * COLS / w)));
                    int row = Math.max(0, Math.min(ROWS - 1, (int) (y * ROWS / h)));
                    if (!mTouched[row][col]) {
                        mTouched[row][col] = true;
                        mTouchedCount++;
                    }
                }
            }
            if (mListener != null) {
                mListener.onStatsChanged(mActiveCount, mTouchedCount);
            }
            invalidate();
            return true;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cellW = getWidth() / (float) COLS;
            float cellH = getHeight() / (float) ROWS;
            for (int r = 0; r < ROWS; r++) {
                for (int c = 0; c < COLS; c++) {
                    float left = c * cellW;
                    float top = r * cellH;
                    if (mTouched[r][c]) {
                        canvas.drawRect(left + 2, top + 2, left + cellW - 2, top + cellH - 2,
                                mCellPaint);
                    }
                    canvas.drawRect(left, top, left + cellW, top + cellH, mGridPaint);
                }
            }
            for (int i = 0; i < mActiveCount; i++) {
                canvas.drawCircle(mPointerX[i], mPointerY[i], 44f, mPointerPaint);
            }
        }
    }
}
