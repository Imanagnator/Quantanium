// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.ui;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.quantanium.browser.api.QuantaniumCore;
import com.quantanium.browser.api.Subscription;
import com.quantanium.browser.api.UiProvider;

public final class QuantaniumUiProvider implements UiProvider {
  private static final String DOCK_TAG = "quantanium_opera_dock";
  private static final int DOCK_BASE_MARGIN_DP = 12;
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
    hideNavigationBar(activity);
    ViewGroup content = activity.findViewById(android.R.id.content);
    if (content == null || content.findViewWithTag(DOCK_TAG) != null) {
      return;
    }

    Button backBtn = dockButton(activity, "\u2190", "Back");
    Button fwdBtn = dockButton(activity, "\u2192", "Forward");
    Button hubBtn = dockCenterPill(activity, "Q  Search / Dial");
    Button tabsBtn = dockButton(activity, "1", "Tabs");
    Button extBtn = dockButton(activity, "Ext", "Desktop Extensions");
    Button menuBtn = dockButton(activity, "\u2630", "Quantanium Hub Menu");

    LinearLayout dock =
        new LinearLayout(activity) {
          @Override
          protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            ViewParent parent = getParent();
            int avail =
                parent instanceof View pv && pv.getMeasuredWidth() > 0
                    ? pv.getMeasuredWidth() - dp(activity, 12)
                    : 0;
            if (avail > 0) {
              int reserved = dp(activity, 268);
              hubBtn.setMaxWidth(Math.max(dp(activity, 80), avail - reserved));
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
    int hPad = dp(activity, 6);
    int vPad = dp(activity, 6);
    dock.setPadding(hPad, vPad, hPad, vPad);

    Runnable applyTheme =
        () -> {
          if (activity.isFinishing() || activity.isDestroyed()) {
            return;
          }
          UiPrefs.Theme t = UiPrefs.theme(activity);
          GradientDrawable bg = new GradientDrawable();
          bg.setColor(t.dockBg);
          bg.setCornerRadius(dp(activity, 28));
          bg.setStroke(dp(activity, 1), t.stroke);
          dock.setBackground(bg);

          styleCircleBtn(activity, backBtn, t.surfaceAlt, t.textMain);
          styleCircleBtn(activity, fwdBtn, t.surfaceAlt, t.textMain);
          styleCenterPill(activity, hubBtn, t.secondary, t.secondaryFg);
          styleCircleBtn(activity, tabsBtn, t.surfaceAlt, t.textMain);
          styleCircleBtn(activity, extBtn, t.surfaceAlt, t.textMain);
          styleCircleBtn(activity, menuBtn, t.accent, t.accentFg);
        };
    applyTheme.run();

    backBtn.setOnClickListener(v -> core.navigation().back());
    fwdBtn.setOnClickListener(v -> core.navigation().forward());
    hubBtn.setOnClickListener(v -> QuickJumpDialog.show(activity, core));
    tabsBtn.setOnClickListener(v -> TabSwitcherDialog.show(activity, core));
    extBtn.setOnClickListener(v -> ExtensionsSheetDialog.show(activity, core));
    menuBtn.setOnClickListener(v -> BrowserMenuDialog.show(activity, core, applyTheme));

    dock.addView(backBtn);
    dock.addView(space(activity, 2));
    dock.addView(fwdBtn);
    dock.addView(space(activity, 4));
    dock.addView(hubBtn);
    dock.addView(space(activity, 4));
    dock.addView(tabsBtn);
    dock.addView(space(activity, 2));
    dock.addView(extBtn);
    dock.addView(space(activity, 2));
    dock.addView(menuBtn);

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
    final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
        (sp, key) -> {
          if (UiPrefs.KEY_THEME.equals(key)) {
            dock.post(applyTheme);
          }
        };
    ViewTreeObserver.OnWindowFocusChangeListener rehideOnFocus =
        hasFocus -> {
          if (hasFocus && !activity.isFinishing() && !activity.isDestroyed()) {
            hideNavigationBar(activity);
          }
        };
    dock.addOnAttachStateChangeListener(
        new View.OnAttachStateChangeListener() {
          @Override
          public void onViewAttachedToWindow(@NonNull View v) {
            if (subHolder[0] != null) {
              subHolder[0].dispose();
            }
            subHolder[0] = core.tabs().observe(updateCount);
            UiPrefs.prefs(activity).registerOnSharedPreferenceChangeListener(prefListener);
            applyTheme.run();
            updateCount.run();
            hideNavigationBar(activity);
            applyDockInsets(v, null);
            v.getViewTreeObserver().addOnWindowFocusChangeListener(rehideOnFocus);
          }

          @Override
          public void onViewDetachedFromWindow(@NonNull View v) {
            v.getViewTreeObserver().removeOnWindowFocusChangeListener(rehideOnFocus);
            if (subHolder[0] != null) {
              subHolder[0].dispose();
              subHolder[0] = null;
            }
            UiPrefs.prefs(activity).unregisterOnSharedPreferenceChangeListener(prefListener);
          }
        });

    FrameLayout.LayoutParams lp =
        new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
    int sideMargin = dp(activity, 6);
    lp.leftMargin = sideMargin;
    lp.rightMargin = sideMargin;
    lp.bottomMargin = dp(activity, DOCK_BASE_MARGIN_DP);

    ViewCompat.setOnApplyWindowInsetsListener(
        dock,
        (v, insets) -> {
          applyDockInsets(v, insets);
          return insets;
        });

    content.addView(dock, lp);
    ViewCompat.requestApplyInsets(dock);
  }

  /**
   * The Android system navigation bar is drawn by the OS on top of the app
   * window, so in three-button mode its buttons float over the lower half of
   * the dock and steal taps meant for the dock controls. Quantanium carries
   * its own navigation controls on the same screen edge, so keep the OS bar
   * hidden while the dock is on screen. A swipe up from the bottom edge still
   * reveals it transiently (sticky behaviour), and it returns whenever the
   * browser loses focus to another app. Chromium's own fullscreen handling is
   * unaffected because it drives the same controller when it needs it.
   */
  private static void hideNavigationBar(@NonNull Activity activity) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      // No WindowInsetsController before R; the inset-aware dock margin below
      // still keeps the dock clear of the OS bar on those devices.
      return;
    }
    WindowInsetsController controller = activity.getWindow().getInsetsController();
    if (controller == null) {
      return;
    }
    controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
    controller.hide(WindowInsets.Type.navigationBars());
  }

  /**
   * Insets dispatched down Chromium's view tree are normally consumed by the
   * browser's own root view before they reach the dock (the dock is attached
   * as a late sibling), so the dispatched value can be all zeros even while
   * the system bar is visible. Cross-check the authoritative window-root
   * insets and keep the dock above whatever system chrome is on screen.
   */
  private static void applyDockInsets(@NonNull View dock, @Nullable WindowInsetsCompat dispatched) {
    int bottom =
        dispatched != null
            ? dispatched.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            : 0;
    WindowInsetsCompat root = ViewCompat.getRootWindowInsets(dock);
    if (root != null) {
      bottom = Math.max(bottom, root.getInsets(WindowInsetsCompat.Type.systemBars()).bottom);
    }
    FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) dock.getLayoutParams();
    int target = dp(dock.getContext(), DOCK_BASE_MARGIN_DP) + bottom;
    if (params == null || params.bottomMargin == target) {
      return;
    }
    params.bottomMargin = target;
    dock.setLayoutParams(params);
  }

  private static Button dockButton(
      @NonNull Activity activity, @NonNull String label, @NonNull String description) {
    Button btn = new Button(activity);
    btn.setText(label);
    btn.setContentDescription(description);
    btn.setAllCaps(false);
    btn.setSingleLine(true);
    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
    int size = dp(activity, 48);
    btn.setMinWidth(size);
    btn.setMinimumWidth(size);
    btn.setMinHeight(size);
    btn.setMinimumHeight(size);
    btn.setPadding(dp(activity, 4), 0, dp(activity, 4), 0);
    return btn;
  }

  private static Button dockCenterPill(@NonNull Activity activity, @NonNull String label) {
    Button btn = new Button(activity);
    btn.setText(label);
    btn.setContentDescription("Search or Speed Dial");
    btn.setAllCaps(false);
    btn.setSingleLine(true);
    btn.setEllipsize(TextUtils.TruncateAt.END);
    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
    int h = dp(activity, 12);
    btn.setMinHeight(dp(activity, 48));
    btn.setMinimumHeight(dp(activity, 48));
    btn.setPadding(h, 0, h, 0);
    return btn;
  }

  private static void styleCircleBtn(
      @NonNull Activity activity, @NonNull Button btn, int bgColor, int fgColor) {
    btn.setTextColor(fgColor);
    GradientDrawable d = new GradientDrawable();
    d.setColor(bgColor);
    d.setCornerRadius(dp(activity, 24));
    btn.setBackground(d);
  }

  private static void styleCenterPill(
      @NonNull Activity activity, @NonNull Button btn, int bgColor, int fgColor) {
    btn.setTextColor(fgColor);
    GradientDrawable d = new GradientDrawable();
    d.setColor(bgColor);
    d.setCornerRadius(dp(activity, 24));
    btn.setBackground(d);
  }

  private static View space(@NonNull Activity activity, int widthDp) {
    View v = new View(activity);
    v.setLayoutParams(new LinearLayout.LayoutParams(dp(activity, widthDp), 1));
    return v;
  }

  private static int dp(@NonNull Context context, int value) {
    return (int)
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics());
  }
}
