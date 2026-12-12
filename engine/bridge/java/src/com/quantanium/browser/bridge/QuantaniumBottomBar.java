// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.quantanium.browser.api.QuantaniumCore;
import com.quantanium.browser.api.Subscription;

import org.chromium.chrome.browser.toolbar.R;
import org.chromium.chrome.browser.ui.android.bars_common.TabSwitcherDrawable;
import org.chromium.chrome.browser.ui.theme.BrandedColorScheme;
import org.chromium.components.browser_ui.styles.ChromeColors;
import org.chromium.ui.widget.ChromeImageButton;

/**
 * Quantanium's bottom navigation bar, built natively inside chrome_java so
 * it uses Chromium's own toolbar resources instead of hand-drawn stand-ins:
 *
 * <ul>
 *   <li>Real toolbar icons ({@code btn_back}, {@code btn_forward},
 *       {@code ic_home_24dp}, {@code ic_more_vert_24dp}) and the real
 *       {@link TabSwitcherDrawable} that draws the stacked-cards glyph with
 *       the live tab count badge, exactly like the top toolbar.</li>
 *   <li>Real toolbar colors: the surface from
 *       {@link ChromeColors#getDefaultThemeColor} and the icon tint from
 *       {@link ChromeColors#getPrimaryIconTint}, switching with incognito.</li>
 *   <li>Native toolbar metrics: the exact toolbar height and the borderless
 *       ripple background the toolbar buttons use.</li>
 * </ul>
 *
 * <p>The bar is a flat, full-width surface flush with the screen bottom; the
 * system navigation-bar inset is absorbed as bottom padding (the same surface
 * color continues behind the system buttons), exactly like a native bottom
 * toolbar. The OS navigation bar is never hidden — the bar coexists with it.
 */
public final class QuantaniumBottomBar {
  private static final String BAR_TAG = "quantanium_bottom_bar";
  private static final float DISABLED_ALPHA = 0.4f;

  private QuantaniumBottomBar() {}

  /** Builds and attaches the bar if this activity does not already have one. */
  public static void attach(@NonNull Activity activity, @NonNull QuantaniumCore core) {
    if (activity.isFinishing() || activity.isDestroyed()) {
      return;
    }
    ViewGroup content = activity.findViewById(android.R.id.content);
    if (content == null || content.findViewWithTag(BAR_TAG) != null) {
      return;
    }

    int toolbarHeight =
        activity.getResources().getDimensionPixelSize(R.dimen.toolbar_height_no_shadow);

    ChromeImageButton back = iconButton(activity, R.drawable.btn_back,
        activity.getString(org.chromium.chrome.R.string.accessibility_toolbar_btn_back));
    ChromeImageButton forward = iconButton(activity, R.drawable.btn_forward,
        activity.getString(org.chromium.chrome.R.string.accessibility_toolbar_btn_forward));
    ChromeImageButton home = iconButton(activity, R.drawable.ic_home_24dp,
        activity.getString(org.chromium.chrome.R.string.accessibility_toolbar_btn_home));
    ChromeImageButton menu = iconButton(activity, R.drawable.ic_more_vert_24dp,
        activity.getString(org.chromium.chrome.R.string.accessibility_toolbar_btn_menu));

    TabSwitcherDrawable[] tabHolder =
        {createTabDrawable(activity, core.isIncognitoSelected())};
    ChromeImageButton tabs = new ChromeImageButton(activity);
    tabs.setImageDrawable(tabHolder[0]);
    tabs.setContentDescription("Tabs");

    LinearLayout bar = new LinearLayout(activity);
    bar.setTag(BAR_TAG);
    bar.setOrientation(LinearLayout.HORIZONTAL);
    bar.setGravity(Gravity.CENTER_VERTICAL);
    bar.addView(back, stretch());
    bar.addView(forward, stretch());
    bar.addView(home, stretch());
    bar.addView(tabs, stretch());
    bar.addView(menu, stretch());

    back.setOnClickListener(v -> core.navigation().back());
    forward.setOnClickListener(v -> core.navigation().forward());
    home.setOnClickListener(v -> core.navigation().home());
    tabs.setOnClickListener(v -> core.tabs().showTabSwitcher());
    menu.setOnClickListener(v -> core.showAppMenu());

    // Drive the tab count and back/forward availability on every tabs
    // notification; re-tint everything when the incognito state flips.
    boolean[] incognitoState = {core.isIncognitoSelected()};
    Runnable update =
        () -> {
          if (activity.isFinishing() || activity.isDestroyed() || !bar.isAttachedToWindow()) {
            return;
          }
          boolean incognito = core.isIncognitoSelected();
          if (incognito != incognitoState[0]) {
            incognitoState[0] = incognito;
            bar.setBackgroundColor(ChromeColors.getDefaultThemeColor(activity, incognito));
            ColorStateList tint = ChromeColors.getPrimaryIconTint(activity, incognito);
            back.setImageTintList(tint);
            forward.setImageTintList(tint);
            home.setImageTintList(tint);
            menu.setImageTintList(tint);
            tabHolder[0] = createTabDrawable(activity, incognito);
            tabs.setImageDrawable(tabHolder[0]);
          }
          int total = core.tabs().list(false).size() + core.tabs().list(true).size();
          tabHolder[0].updateForTabCount(Math.max(1, total), incognito);
          back.setAlpha(core.navigation().canGoBack() ? 1f : DISABLED_ALPHA);
          forward.setAlpha(core.navigation().canGoForward() ? 1f : DISABLED_ALPHA);
        };

    // The bar absorbs the system navigation-bar inset as bottom padding so
    // its surface continues behind the system buttons. Dispatched insets can
    // be all zeros because Chromium's own root view consumes them first, so
    // cross-check the authoritative window-root insets.
    ViewCompat.setOnApplyWindowInsetsListener(
        bar,
        (v, insets) -> {
          int bottom = insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom;
          WindowInsetsCompat root = ViewCompat.getRootWindowInsets(v);
          if (root != null) {
            bottom = Math.max(bottom, root.getInsets(WindowInsetsCompat.Type.systemBars()).bottom);
          }
          int height = toolbarHeight + bottom;
          v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), bottom);
          ViewGroup.LayoutParams lp = v.getLayoutParams();
          if (lp != null && lp.height != height) {
            lp.height = height;
            v.setLayoutParams(lp);
          }
          return insets;
        });

    bar.addOnAttachStateChangeListener(
        new View.OnAttachStateChangeListener() {
          private Subscription mSubscription;

          @Override
          public void onViewAttachedToWindow(@NonNull View v) {
            if (mSubscription != null) {
              mSubscription.dispose();
            }
            mSubscription = core.tabs().observe(update);
            update.run();
            ViewCompat.requestApplyInsets(v);
          }

          @Override
          public void onViewDetachedFromWindow(@NonNull View v) {
            if (mSubscription != null) {
              mSubscription.dispose();
              mSubscription = null;
            }
          }
        });

    android.widget.FrameLayout.LayoutParams lp =
        new android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, toolbarHeight);
    lp.gravity = Gravity.BOTTOM;
    content.addView(bar, lp);
    ViewCompat.requestApplyInsets(bar);
  }

  /**
   * Creates the real tab-switcher drawable the toolbar uses — the
   * stacked-cards glyph with the count badge — tinted with Chromium's
   * themed toolbar icon tint for the current branding.
   */
  private static TabSwitcherDrawable createTabDrawable(Activity activity, boolean incognito) {
    int scheme = incognito ? BrandedColorScheme.INCOGNITO : BrandedColorScheme.APP_DEFAULT;
    return TabSwitcherDrawable.createTabSwitcherDrawable(
        activity, scheme, TabSwitcherDrawable.TabSwitcherDrawableLocation.TAB_TOOLBAR);
  }

  /** One toolbar-style icon button: native drawable, ripple, 48dp touch target. */
  private static ChromeImageButton iconButton(
      @NonNull Activity activity, int drawableRes, @NonNull String description) {
    ChromeImageButton button = new ChromeImageButton(activity);
    button.setImageResource(drawableRes);
    button.setContentDescription(description);
    button.setScaleType(ImageView.ScaleType.CENTER);
    TypedValue value = new TypedValue();
    activity.getTheme().resolveAttribute(
        android.R.attr.selectableItemBackgroundBorderless, value, true);
    button.setBackgroundResource(value.resourceId);
    int touch = (int) (48 * activity.getResources().getDisplayMetrics().density);
    button.setMinimumWidth(touch);
    button.setMinimumHeight(touch);
    return button;
  }

  /** Even distribution across the full bar width. */
  private static LinearLayout.LayoutParams stretch() {
    return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
  }
}
