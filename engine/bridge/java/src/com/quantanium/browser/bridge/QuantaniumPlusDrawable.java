// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

/**
 * A Material-style plus glyph drawn in code (two rounded bars), used for the
 * new-tab control on the Quantanium bottom bar. The bar pushes its theme tint
 * in through {@link #setTintListFromBar(ColorStateList)} whenever the theme
 * changes, mirroring how {@code TabSwitcherDrawable} is tinted.
 */
@NullMarked
public final class QuantaniumPlusDrawable extends Drawable {
  private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private @Nullable ColorStateList mTintList;

  /** Pushes the current theme icon tint into the glyph. */
  public void setTintListFromBar(@Nullable ColorStateList tint) {
    mTintList = tint;
    onStateChange(getState());
  }

  @Override
  public void draw(Canvas canvas) {
    Rect bounds = getBounds();
    if (bounds.isEmpty()) {
      return;
    }
    int color =
        mTintList != null
            ? mTintList.getColorForState(getState(), mTintList.getDefaultColor())
            : 0xFFFFFFFF;
    mPaint.setColor(color);
    float cx = bounds.exactCenterX();
    float cy = bounds.exactCenterY();
    float size = Math.min(bounds.width(), bounds.height());
    float barLength = size * 0.56f;
    float thickness = size * 0.14f;
    float radius = thickness / 2f;
    canvas.drawRoundRect(
        cx - barLength / 2f,
        cy - thickness / 2f,
        cx + barLength / 2f,
        cy + thickness / 2f,
        radius,
        radius,
        mPaint);
    canvas.drawRoundRect(
        cx - thickness / 2f,
        cy - barLength / 2f,
        cx + thickness / 2f,
        cy + barLength / 2f,
        radius,
        radius,
        mPaint);
  }

  @Override
  public void setAlpha(int alpha) {
    mPaint.setAlpha(alpha);
    invalidateSelf();
  }

  @Override
  public void setColorFilter(@Nullable ColorFilter colorFilter) {
    mPaint.setColorFilter(colorFilter);
    invalidateSelf();
  }

  @Override
  public int getOpacity() {
    return PixelFormat.TRANSLUCENT;
  }

  @Override
  public boolean isStateful() {
    return mTintList != null && mTintList.isStateful();
  }

  @Override
  protected boolean onStateChange(int[] state) {
    if (mTintList != null && mTintList.isStateful()) {
      invalidateSelf();
      return true;
    }
    return false;
  }
}
