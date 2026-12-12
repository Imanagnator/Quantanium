// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.FragmentActivity;
import com.quantanium.browser.api.ExtensionsApi;
import com.quantanium.browser.api.QuantaniumCore;
import com.quantanium.browser.api.QuantaniumHooks;
import com.quantanium.browser.api.Subscription;
import com.quantanium.browser.api.UiProvider;

/**
 * Quantanium's own bottom navigation bar, attached as a late sibling of the
 * browser content so it stays independent of Chromium's view tree.
 *
 * <p>The bar is full-width and carries Back, Forward, Home (moved here from
 * the top toolbar), the native tab switcher and the native app menu. The
 * tab-switcher and menu buttons drive Chromium's real toolbar controls, so
 * they behave exactly like the toolbar originals. Colors are resolved from
 * the activity theme, so the bar follows the browser's light/dark theme.
 */
public final class QuantaniumUiProvider implements UiProvider {
  private static final String BAR_TAG = "quantanium_bottom_bar";
  /** The bar sits flush with the screen bottom; system bar insets are added on top. */
  private static final int BAR_BASE_MARGIN_DP = 0;

  private volatile QuantaniumCore mCore;

  @Override
  public void onCoreReady(@NonNull QuantaniumCore core) {
    mCore = core;
    QuantaniumHooks.setExtensionPackageInstaller(
        activity -> {
          QuantaniumCore currentCore = mCore;
          if (currentCore == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
          }
          if (!(activity instanceof FragmentActivity fa)) {
            Toast.makeText(
                    activity,
                    "Open a browser window to install CRX or ZIP extensions",
                    Toast.LENGTH_SHORT)
                .show();
            return;
          }
          ExtensionFilePickerFragment.pickPackage(
              fa,
              (liveActivity, file) ->
                  currentCore
                      .extensions()
                      .install(
                          liveActivity,
                          file,
                          code -> {
                            //noinspection ResultOfMethodCallIgnored
                            file.delete();
                            if (liveActivity.isFinishing() || liveActivity.isDestroyed()) {
                              return;
                            }
                            String msg =
                                code == ExtensionsApi.RESULT_INSTALLED
                                    ? "Extension installed"
                                    : (code == ExtensionsApi.RESULT_CANCELED
                                        ? "Extension install canceled"
                                        : "Extension install failed");
                            liveActivity.runOnUiThread(
                                () -> {
                                  if (!liveActivity.isFinishing() && !liveActivity.isDestroyed()) {
                                    Toast.makeText(liveActivity, msg, Toast.LENGTH_SHORT).show();
                                  }
                                });
                          }));
        });
  }

  @Override
  public void onActivityStarted(@NonNull Activity activity) {
    QuantaniumCore core = mCore;
    if (core == null || activity.isFinishing() || activity.isDestroyed()) {
      return;
    }
    hideNavigationBar(activity);
    ViewGroup content = activity.findViewById(android.R.id.content);
    if (content == null || content.findViewWithTag(BAR_TAG) != null) {
      return;
    }

    int[] theme = themeColors(activity);
    int barColor = theme[0];
    int fgColor = theme[1];

    TextView backBtn = barGlyph(activity, "\u2190", "Back", fgColor, 18);
    TextView fwdBtn = barGlyph(activity, "\u2192", "Forward", fgColor, 18);
    ImageView homeBtn = barHomeButton(activity, fgColor);
    TextView tabsBtn = barGlyph(activity, "1", "Tabs", fgColor, 14);
    tabsBtn.setTypeface(tabsBtn.getTypeface(), android.graphics.Typeface.BOLD);
    TextView menuBtn = barGlyph(activity, "\u22EE", "Menu", fgColor, 20);

    LinearLayout bar = new LinearLayout(activity);
    bar.setTag(BAR_TAG);
    bar.setOrientation(LinearLayout.HORIZONTAL);
    bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
    bar.setElevation(dp(activity, 8));
    bar.setPadding(dp(activity, 4), dp(activity, 6), dp(activity, 4), dp(activity, 6));
    GradientDrawable barBg = new GradientDrawable();
    barBg.setColor(barColor);
    float top = dp(activity, 28);
    barBg.setCornerRadii(new float[] {top, top, top, top, 0, 0, 0, 0});
    bar.setBackground(barBg);

    // Even distribution across the full bar width.
    bar.addView(backBtn, stretch(1f));
    bar.addView(fwdBtn, stretch(1f));
    bar.addView(homeBtn, stretch(1f));
    bar.addView(tabsBtn, stretch(1f));
    bar.addView(menuBtn, stretch(1f));

    backBtn.setOnClickListener(v -> core.navigation().back());
    fwdBtn.setOnClickListener(v -> core.navigation().forward());
    homeBtn.setOnClickListener(v -> core.navigation().home());
    tabsBtn.setOnClickListener(v -> core.tabs().showTabSwitcher());
    menuBtn.setOnClickListener(v -> core.showAppMenu());

    Runnable updateCount =
        () -> {
          if (activity.isFinishing() || activity.isDestroyed() || !bar.isAttachedToWindow()) {
            return;
          }
          int total = core.tabs().list(false).size() + core.tabs().list(true).size();
          tabsBtn.setText(String.valueOf(Math.max(1, total)));
          backBtn.setAlpha(core.navigation().canGoBack() ? 1f : 0.4f);
          fwdBtn.setAlpha(core.navigation().canGoForward() ? 1f : 0.4f);
        };
    final Subscription[] subHolder = new Subscription[1];
    ViewTreeObserver.OnWindowFocusChangeListener rehideOnFocus =
        hasFocus -> {
          if (hasFocus && !activity.isFinishing() && !activity.isDestroyed()) {
            hideNavigationBar(activity);
          }
        };
    bar.addOnAttachStateChangeListener(
        new View.OnAttachStateChangeListener() {
          @Override
          public void onViewAttachedToWindow(@NonNull View v) {
            if (subHolder[0] != null) {
              subHolder[0].dispose();
            }
            subHolder[0] = core.tabs().observe(updateCount);
            updateCount.run();
            hideNavigationBar(activity);
            applyBarInsets(v, null);
            v.getViewTreeObserver().addOnWindowFocusChangeListener(rehideOnFocus);
          }

          @Override
          public void onViewDetachedFromWindow(@NonNull View v) {
            v.getViewTreeObserver().removeOnWindowFocusChangeListener(rehideOnFocus);
            if (subHolder[0] != null) {
              subHolder[0].dispose();
              subHolder[0] = null;
            }
          }
        });

    FrameLayout.LayoutParams lp =
        new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.gravity = android.view.Gravity.BOTTOM;
    lp.bottomMargin = dp(activity, BAR_BASE_MARGIN_DP);

    ViewCompat.setOnApplyWindowInsetsListener(
        bar,
        (v, insets) -> {
          applyBarInsets(v, insets);
          return insets;
        });

    content.addView(bar, lp);
    ViewCompat.requestApplyInsets(bar);
  }

  /**
   * Resolves the bar's colors from the activity theme so it follows the
   * browser's light/dark theme. Falls back to an explicit dark/light pair if
   * the theme does not carry usable values.
   */
  private static int[] themeColors(@NonNull Activity activity) {
    TypedArray ta =
        activity.obtainStyledAttributes(
            new int[] {android.R.attr.colorBackground, android.R.attr.textColorPrimary});
    int bg = ta.getColor(0, 0);
    int fg = ta.getColor(1, 0);
    ta.recycle();
    if (Color.alpha(fg) == 0) {
      fg = 0xFFE5E1E6;
    }
    if (Color.alpha(bg) == 0) {
      bg = isDark(fg) ? 0xFF1C1B1F : 0xFFFFFBFE;
    }
    return new int[] {bg, fg};
  }

  private static boolean isDark(int color) {
    return (0.2126 * Color.red(color) + 0.7152 * Color.green(color) + 0.0722 * Color.blue(color))
        < 128;
  }

  /** One glyph control of the bar: a tinted glyph centered on a soft circle. */
  private static TextView barGlyph(
      @NonNull Activity activity,
      @NonNull String glyph,
      @NonNull String description,
      int fgColor,
      int textSizeSp) {
    TextView tv = new TextView(activity);
    tv.setText(glyph);
    tv.setContentDescription(description);
    tv.setGravity(android.view.Gravity.CENTER);
    tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, textSizeSp);
    tv.setTextColor(fgColor);
    tv.setMinHeight(dp(activity, 48));
    tv.setMinimumHeight(dp(activity, 48));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor((fgColor & 0x00FFFFFF) | 0x14000000); // ~8% of the foreground color
    bg.setShape(GradientDrawable.OVAL);
    tv.setBackground(bg);
    return tv;
  }

  /**
   * The Home control moved from the top toolbar. Rendered as a Material house
   * glyph drawn into a bitmap so it renders identically on every device
   * without depending on any Chromium resource.
   */
  private static ImageView barHomeButton(@NonNull Activity activity, int fgColor) {
    ImageView iv = new ImageView(activity);
    iv.setContentDescription("Home");
    iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
    iv.setMinimumHeight(dp(activity, 48));
    iv.setPadding(dp(activity, 14), 0, dp(activity, 14), 0);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor((fgColor & 0x00FFFFFF) | 0x14000000);
    bg.setShape(GradientDrawable.OVAL);
    iv.setBackground(bg);
    iv.setImageDrawable(houseIcon(activity, fgColor, 22));
    return iv;
  }

  /** Material-style house glyph painted at the given size and color. */
  private static Drawable houseIcon(@NonNull Activity activity, int tint, float sizeDp) {
    int px = (int) (sizeDp * activity.getResources().getDisplayMetrics().density);
    Bitmap bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(bitmap);
    Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    paint.setColor(tint);
    float s = px / 24f;
    Path home = new Path();
    // Material "home" glyph: M10,20 v-6 h4 v6 h5 v-8 h3 L12,3 L2,12 h3 v8 z
    home.moveTo(10f * s, 20f * s);
    home.lineTo(10f * s, 14f * s);
    home.lineTo(14f * s, 14f * s);
    home.lineTo(14f * s, 20f * s);
    home.lineTo(19f * s, 20f * s);
    home.lineTo(19f * s, 12f * s);
    home.lineTo(22f * s, 12f * s);
    home.lineTo(12f * s, 3f * s);
    home.lineTo(2f * s, 12f * s);
    home.lineTo(5f * s, 12f * s);
    home.lineTo(5f * s, 20f * s);
    home.close();
    canvas.drawPath(home, paint);
    return new BitmapDrawable(activity.getResources(), bitmap);
  }

  /**
   * The Android system navigation bar is drawn by the OS on top of the app
   * window, so in three-button mode its buttons float over the Quantanium
   * bottom navigation bar and steal taps meant for the bar controls.
   * Quantanium carries its own navigation controls on the same screen edge,
   * so keep the OS bar hidden while the bar is on screen. A swipe up from
   * the bottom edge still reveals it transiently (sticky behaviour), and it
   * returns whenever the browser loses focus to another app. Chromium's own
   * fullscreen handling is unaffected because it drives the same controller
   * when it needs it.
   */
  private static void hideNavigationBar(@NonNull Activity activity) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      // No WindowInsetsController before R; the inset-aware bar margin below
      // still keeps the bar clear of the OS bar on those devices.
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
   * browser's own root view before they reach the bar (the bar is attached
   * as a late sibling), so the dispatched value can be all zeros even while
   * the system bar is visible. Cross-check the authoritative window-root
   * insets and keep the bar above whatever system chrome is on screen.
   */
  private static void applyBarInsets(@NonNull View bar, WindowInsetsCompat dispatched) {
    int bottom =
        dispatched != null
            ? dispatched.getInsets(WindowInsetsCompat.Type.systemBars()).bottom
            : 0;
    WindowInsetsCompat root = ViewCompat.getRootWindowInsets(bar);
    if (root != null) {
      bottom = Math.max(bottom, root.getInsets(WindowInsetsCompat.Type.systemBars()).bottom);
    }
    ViewGroup.LayoutParams params = bar.getLayoutParams();
    if (params instanceof FrameLayout.LayoutParams flp) {
      int target = dp(bar.getContext(), BAR_BASE_MARGIN_DP) + bottom;
      if (flp.bottomMargin == target) {
        return;
      }
      flp.bottomMargin = target;
      bar.setLayoutParams(flp);
    }
  }

  /** Full-width distribution: zero width plus an equal share of the leftover space. */
  private static LinearLayout.LayoutParams stretch(float weight) {
    return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
  }

  /**
   * Converts a dp value to pixels. Takes a Context (not an Activity) so it
   * can also be called with a View's context, e.g. while resolving the
   * bottom-bar insets; every Activity caller passes through unchanged.
   */
  private static int dp(@NonNull Context context, int value) {
    return (int)
        android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.getResources().getDisplayMetrics());
  }
}
