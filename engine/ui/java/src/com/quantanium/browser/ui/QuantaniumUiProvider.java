// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.annotation.NonNull;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.quantanium.browser.api.QuantaniumCore;
import com.quantanium.browser.api.Subscription;
import com.quantanium.browser.api.UiProvider;

public final class QuantaniumUiProvider implements UiProvider {
  private static final String DOCK_TAG = "quantanium_opera_dock";
  private volatile QuantaniumCore mCore;

  @Override
  public void onCoreReady(@NonNull QuantaniumCore core) {
    mCore = core;
  }

  @Override
  public void onActivityStarted(@NonNull Activity activity) {
    QuantaniumCore core = mCore;
    if (core == null || activity.isFinishing() || activity.isDestroyed()) {
      return;
    }
    ViewGroup content = activity.findViewById(android.R.id.content);
    if (content == null || content.findViewWithTag(DOCK_TAG) != null) {
      return;
    }

    Button backBtn = navButton(activity, "\u2190", "Back");
    Button fwdBtn = navButton(activity, "\u2192", "Forward");
    Button hubBtn = pillButton(activity, "Q  Search / Dial", "#00E5FF", "#061326");
    Button tabsBtn = navButton(activity, "1", "Tabs");
    Button extBtn = navButton(activity, "Ext", "Desktop Extensions");

    LinearLayout dock =
        new LinearLayout(activity) {
          @Override
          protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            ViewParent parent = getParent();
            int avail =
                parent instanceof View pv && pv.getMeasuredWidth() > 0
                    ? pv.getMeasuredWidth() - dp(activity, 16)
                    : 0;
            if (avail > 0) {
              int reserved = dp(activity, 240);
              hubBtn.setMaxWidth(Math.max(dp(activity, 96), avail - reserved));
              if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                  || MeasureSpec.getSize(widthMeasureSpec) > avail) {
                widthMeasureSpec = MeasureSpec.makeMeasureSpec(avail, MeasureSpec.AT_MOST);
              }
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
          }
        };
    dock.setTag(DOCK_TAG);
    dock.setOrientation(LinearLayout.HORIZONTAL);
    dock.setGravity(Gravity.CENTER_VERTICAL);
    dock.setElevation(dp(activity, 10));
    int hPad = dp(activity, 10);
    int vPad = dp(activity, 6);
    dock.setPadding(hPad, vPad, hPad, vPad);

    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#EB0F162E"));
    bg.setCornerRadius(dp(activity, 28));
    bg.setStroke(dp(activity, 1), Color.parseColor("#2A3A68"));
    dock.setBackground(bg);

    backBtn.setOnClickListener(v -> core.navigation().back());
    fwdBtn.setOnClickListener(v -> core.navigation().forward());
    hubBtn.setOnClickListener(v -> QuickJumpDialog.show(activity, core));
    tabsBtn.setOnClickListener(v -> TabSwitcherDialog.show(activity, core));
    extBtn.setOnClickListener(v -> ExtensionsSheetDialog.show(activity, core));

    dock.addView(backBtn);
    dock.addView(space(activity, 4));
    dock.addView(fwdBtn);
    dock.addView(space(activity, 6));
    dock.addView(hubBtn);
    dock.addView(space(activity, 6));
    dock.addView(tabsBtn);
    dock.addView(space(activity, 4));
    dock.addView(extBtn);

    Runnable updateCount =
        () -> {
          if (activity.isFinishing() || activity.isDestroyed() || !dock.isAttachedToWindow()) {
            return;
          }
          int total = core.tabs().list(false).size() + core.tabs().list(true).size();
          tabsBtn.setText(String.valueOf(Math.max(1, total)));
          backBtn.setAlpha(core.navigation().canGoBack() ? 1f : 0.45f);
          fwdBtn.setAlpha(core.navigation().canGoForward() ? 1f : 0.45f);
        };
    final Subscription[] subHolder = new Subscription[1];
    dock.addOnAttachStateChangeListener(
        new View.OnAttachStateChangeListener() {
          @Override
          public void onViewAttachedToWindow(@NonNull View v) {
            if (subHolder[0] != null) {
              subHolder[0].dispose();
            }
            subHolder[0] = core.tabs().observe(updateCount);
            updateCount.run();
          }

          @Override
          public void onViewDetachedFromWindow(@NonNull View v) {
            if (subHolder[0] != null) {
              subHolder[0].dispose();
              subHolder[0] = null;
            }
          }
        });

    FrameLayout.LayoutParams lp =
        new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
    int baseMargin = dp(activity, 12);
    int sideMargin = dp(activity, 8);
    lp.leftMargin = sideMargin;
    lp.rightMargin = sideMargin;
    lp.bottomMargin = baseMargin;

    ViewCompat.setOnApplyWindowInsetsListener(
        dock,
        (v, insets) -> {
          Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
          FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) v.getLayoutParams();
          params.bottomMargin = baseMargin + bars.bottom;
          v.setLayoutParams(params);
          return insets;
        });

    content.addView(dock, lp);
    ViewCompat.requestApplyInsets(dock);
  }

  private static Button navButton(
      @NonNull Activity activity, @NonNull String label, @NonNull String description) {
    Button btn = new Button(activity);
    btn.setText(label);
    btn.setContentDescription(description);
    btn.setAllCaps(false);
    btn.setSingleLine(true);
    btn.setTextColor(Color.parseColor("#E8EEFF"));
    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
    int size = dp(activity, 48);
    btn.setMinWidth(size);
    btn.setMinimumWidth(size);
    btn.setMinHeight(size);
    btn.setMinimumHeight(size);
    btn.setPadding(dp(activity, 8), 0, dp(activity, 8), 0);
    GradientDrawable d = new GradientDrawable();
    d.setColor(Color.parseColor("#182346"));
    d.setCornerRadius(dp(activity, 24));
    btn.setBackground(d);
    return btn;
  }

  private static Button pillButton(
      @NonNull Activity activity, @NonNull String label, String bgHex, String fgHex) {
    Button btn = new Button(activity);
    btn.setText(label);
    btn.setAllCaps(false);
    btn.setSingleLine(true);
    btn.setEllipsize(TextUtils.TruncateAt.END);
    btn.setTextColor(Color.parseColor(fgHex));
    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
    int h = dp(activity, 14);
    btn.setMinHeight(dp(activity, 48));
    btn.setMinimumHeight(dp(activity, 48));
    btn.setPadding(h, 0, h, 0);
    GradientDrawable d = new GradientDrawable();
    d.setColor(Color.parseColor(bgHex));
    d.setCornerRadius(dp(activity, 24));
    btn.setBackground(d);
    return btn;
  }

  private static View space(@NonNull Activity activity, int widthDp) {
    View v = new View(activity);
    v.setLayoutParams(new LinearLayout.LayoutParams(dp(activity, widthDp), 1));
    return v;
  }

  private static int dp(@NonNull Activity activity, int value) {
    return (int)
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, activity.getResources().getDisplayMetrics());
  }
}
