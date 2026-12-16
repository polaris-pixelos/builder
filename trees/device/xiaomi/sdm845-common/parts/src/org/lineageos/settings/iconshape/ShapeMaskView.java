/*
 * Copyright (C) 2026 The LineageOS Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.iconshape;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.PathParser;
import android.view.View;

import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;

/**
 * Renders an adaptive icon mask defined in Android's standard 100x100 viewport,
 * with optional fill, stroke, and centered tinted vector glyph.
 */
public class ShapeMaskView extends View {

    private static final float MASK_VIEWPORT = 100f;

    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix mScaleMatrix = new Matrix();
    private final Path mScaledPath = new Path();

    @Nullable
    private Path mRawPath;
    @Nullable
    private Drawable mGlyph;
    private float mStrokeWidthPx;
    private float mGlyphScale = 0.48f;

    public ShapeMaskView(Context context) {
        this(context, null);
    }

    public ShapeMaskView(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ShapeMaskView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        mFillPaint.setStyle(Paint.Style.FILL);
        mStrokePaint.setStyle(Paint.Style.STROKE);
        mStrokePaint.setStrokeJoin(Paint.Join.ROUND);
        mStrokePaint.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setMaskPath(String pathData) {
        mRawPath = PathParser.createPathFromPathData(pathData);
        rebuildScaledPath();
        invalidate();
    }

    public void setFillColor(@ColorInt int color) {
        mFillPaint.setColor(color);
        invalidate();
    }

    public void setStroke(@ColorInt int color, float strokeWidthPx) {
        mStrokePaint.setColor(color);
        mStrokeWidthPx = Math.max(0f, strokeWidthPx);
        mStrokePaint.setStrokeWidth(mStrokeWidthPx);
        rebuildScaledPath();
        invalidate();
    }

    public void setGlyph(@DrawableRes int resId, @ColorInt int tintColor) {
        if (resId == 0) {
            mGlyph = null;
        } else {
            Drawable d = getContext().getDrawable(resId);
            if (d != null) {
                d = d.mutate();
                d.setTint(tintColor);
            }
            mGlyph = d;
        }
        invalidate();
    }

    public void setGlyphScale(float scale) {
        mGlyphScale = scale;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        rebuildScaledPath();
    }

    private void rebuildScaledPath() {
        mScaledPath.reset();
        if (mRawPath == null) {
            return;
        }
        int availW = getWidth() - getPaddingLeft() - getPaddingRight();
        int availH = getHeight() - getPaddingTop() - getPaddingBottom();
        float inset = mStrokeWidthPx * 0.5f;
        float size = Math.min(availW, availH) - inset * 2f;
        if (size <= 0f) {
            return;
        }
        float left = getPaddingLeft() + (availW - size) * 0.5f;
        float top = getPaddingTop() + (availH - size) * 0.5f;
        float scale = size / MASK_VIEWPORT;
        mScaleMatrix.reset();
        mScaleMatrix.setScale(scale, scale);
        mScaleMatrix.postTranslate(left, top);
        mRawPath.transform(mScaleMatrix, mScaledPath);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (mScaledPath.isEmpty()) {
            return;
        }
        if ((mFillPaint.getColor() >>> 24) != 0) {
            canvas.drawPath(mScaledPath, mFillPaint);
        }
        if (mStrokeWidthPx > 0f && (mStrokePaint.getColor() >>> 24) != 0) {
            canvas.drawPath(mScaledPath, mStrokePaint);
        }
        if (mGlyph != null) {
            int availW = getWidth() - getPaddingLeft() - getPaddingRight();
            int availH = getHeight() - getPaddingTop() - getPaddingBottom();
            int glyphSize = Math.round(Math.min(availW, availH) * mGlyphScale);
            int cx = getPaddingLeft() + availW / 2;
            int cy = getPaddingTop() + availH / 2;
            int half = glyphSize / 2;
            mGlyph.setBounds(cx - half, cy - half, cx + half, cy + half);
            mGlyph.draw(canvas);
        }
    }
}
