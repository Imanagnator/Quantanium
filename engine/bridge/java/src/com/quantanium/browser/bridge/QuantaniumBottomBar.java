// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import androidx.annotation.ColorInt;
import androidx.appcompat.widget.TooltipCompat;
import androidx.core.widget.ImageViewCompat;
import org.chromium.base.Callback;
import org.chromium.base.CallbackController;
import org.chromium.base.supplier.MonotonicObservableSupplier;
import org.chromium.base.supplier.NonNullObservableSupplier;
import org.chromium.base.supplier.ObservableSuppliers;
import org.chromium.base.supplier.OneshotSupplier;
import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.browser.ActivityTabProvider;
import org.chromium.chrome.browser.incognito.IncognitoUtils;
import org.chromium.chrome.browser.browser_controls.BottomControlsStacker.LayerScrollBehavior;
import org.chromium.chrome.browser.layouts.LayoutStateProvider;
import org.chromium.chrome.browser.layouts.LayoutType;
import org.chromium.chrome.browser.tab.CurrentTabObserver;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tab.TabObserver;
import org.chromium.chrome.browser.tabmodel.TabModel;
import org.chromium.chrome.browser.tabmodel.TabModelSelector;
import com.quantanium.browser.bridge.readaloud.QuantaniumHub;
import org.chromium.chrome.browser.profiles.Profile;
import org.chromium.chrome.browser.theme.ThemeColorProvider;
import org.chromium.chrome.browser.toolbar.R;
import org.chromium.chrome.browser.toolbar.ToolbarTabController;
import org.chromium.chrome.browser.toolbar.bottom.BottomControlsContentDelegate;
import org.chromium.chrome.browser.toolbar.bottom.BottomControlsCoordinator.BottomControlsVisibilityController;
import org.chromium.chrome.browser.ui.android.bars_common.TabSwitcherDrawable;
import org.chromium.chrome.browser.ui.appmenu.AppMenuCoordinator;
import org.chromium.chrome.browser.ui.theme.BrandedColorScheme;
import org.chromium.components.browser_ui.styles.ChromeColors;
import org.chromium.components.browser_ui.widget.gesture.BackPressHandler.BackPressResult;
import org.chromium.ui.widget.ChromeImageButton;
import org.chromium.url.GURL;

/**
 * Native Chromium {@link BottomControlsContentDelegate} for Quantanium's bottom
 * navigation bar (Back, Forward, Home, Tabs, Menu).
 *
 * <p>Hosted inside {@code R.id.bottom_app_bar_container_stub} ({@code
 * BottomControlsCoordinator}) by {@code ToolbarManager}, so Chromium's own
 * compositor scene layer, {@code BottomControlsStacker}, {@code
 * EdgeToEdgeBottomChin}, top hairline shadow, fullscreen/IME/Hub hiding, and
 * {@code BottomUiThemeColorProvider} drive layout, scroll-off, and theming
 * directly without a window overlay.
 */
@NullMarked
public final class QuantaniumBottomBar
    implements BottomControlsContentDelegate,
        ThemeColorProvider.ThemeColorObserver,
        ThemeColorProvider.TintObserver {
  private static final String BAR_TAG = "quantanium_bottom_bar";

  private final Activity mActivity;
  private final ViewGroup mContainer;
  private final ThemeColorProvider mThemeColorProvider;
  private final ToolbarTabController mToolbarTabController;
  private final OneshotSupplier<AppMenuCoordinator> mAppMenuCoordinatorSupplier;
  private final OneshotSupplier<LayoutStateProvider> mLayoutStateProviderSupplier;
  private final MonotonicObservableSupplier<TabModelSelector> mTabModelSelectorSupplier;
  private final NonNullObservableSupplier<Boolean> mOmniboxFocusStateSupplier;
  private final Runnable mOpenTabSwitcherHandler;

  private final LinearLayout mBar;
  private final ChromeImageButton mHomeButton;
  private final ChromeImageButton mLogoButton;
  private final ChromeImageButton mIncognitoButton;
  private final ChromeImageButton mTabsButton;
  private final ChromeImageButton mNewTabButton;
  private final QuantaniumPlusDrawable mPlusDrawable;
  private final TabSwitcherDrawable mTabSwitcherDrawable;

  private final CallbackController mCallbackController = new CallbackController();
  private final CurrentTabObserver mCurrentTabObserver;
  private final LayoutStateProvider.LayoutStateObserver mLayoutStateObserver;
  private final Callback<Boolean> mOmniboxFocusObserver;
  private final Callback<Integer> mTabCountObserver;
  private final Callback<TabModel> mCurrentTabModelObserver;
  // Not final on purpose: the callback below removes itself from the supplier
  // inside its own initializer lambda. Reading a blank FINAL field there is a
  // definite-assignment violation javac rejects every single time
  // ("variable mTabModelSelectorReadyObserver might not have been initialized"
  // - runs 49058282063/49060820808/49062836897/49065245708), and no restart
  // can ever fix it. A non-final field is read at invocation time instead.
  private Callback<TabModelSelector> mTabModelSelectorReadyObserver;

  private @Nullable LayoutStateProvider mLayoutStateProvider;
  private @Nullable TabModelSelector mTabModelSelector;
  private @Nullable BottomControlsVisibilityController mVisibilityController;
  private @Nullable Callback<Object> mOnModelTokenChange;
  private boolean mObservingTabModelSelector;

  private @ColorInt int mBackgroundColor;
  private @BrandedColorScheme int mBrandedColorScheme;
  private @Nullable ColorStateList mIconTint;
  private boolean mIsInHub;
  private boolean mIsToolbarSwipe;
  private boolean mIsOmniboxFocused;
  private boolean mIsIncognito;
  private int mTabCount = 1;
  private boolean mDestroyed;

  public QuantaniumBottomBar(
      Activity activity,
      ViewGroup container,
      ThemeColorProvider themeColorProvider,
      ActivityTabProvider activityTabProvider,
      MonotonicObservableSupplier<TabModelSelector> tabModelSelectorSupplier,
      ToolbarTabController toolbarTabController,
      OneshotSupplier<AppMenuCoordinator> appMenuCoordinatorSupplier,
      OneshotSupplier<LayoutStateProvider> layoutStateProviderSupplier,
      NonNullObservableSupplier<Boolean> omniboxFocusStateSupplier,
      Runnable openTabSwitcherHandler) {
    mActivity = activity;
    mContainer = container;
    mThemeColorProvider = themeColorProvider;
    mTabModelSelectorSupplier = tabModelSelectorSupplier;
    mToolbarTabController = toolbarTabController;
    mAppMenuCoordinatorSupplier = appMenuCoordinatorSupplier;
    mLayoutStateProviderSupplier = layoutStateProviderSupplier;
    mOmniboxFocusStateSupplier = omniboxFocusStateSupplier;
    mOpenTabSwitcherHandler = openTabSwitcherHandler;

    mBar = new LinearLayout(activity);
    mBar.setTag(BAR_TAG);
    mBar.setOrientation(LinearLayout.HORIZONTAL);
    mBar.setGravity(Gravity.CENTER_VERTICAL);
    mBar.setBaselineAligned(false);

    mHomeButton =
        createIconButton(
            activity,
            R.drawable.ic_home_24dp,
            activity.getString(org.chromium.chrome.R.string.accessibility_toolbar_btn_home));
    mLogoButton =
        createIconButton(
            activity,
            R.drawable.chrome_logo_24dp,
            activity.getString(org.chromium.chrome.R.string.app_name));
    mIncognitoButton =
        createIconButton(
            activity,
            R.drawable.ic_incognito,
            activity.getString(org.chromium.chrome.R.string.accessibility_toolbar_btn_new_incognito_tab));
    mTabsButton = createIconButton(activity, 0, "");
    mNewTabButton = createIconButton(activity, 0, "");
    mPlusDrawable = new QuantaniumPlusDrawable();
    mNewTabButton.setImageDrawable(mPlusDrawable);
    mNewTabButton.setContentDescription(
        activity.getString(org.chromium.chrome.R.string.accessibility_toolbar_btn_new_tab));
    TooltipCompat.setTooltipText(
        mNewTabButton,
        activity.getString(org.chromium.chrome.R.string.accessibility_toolbar_btn_new_tab));

    mTabSwitcherDrawable =
        TabSwitcherDrawable.createTabSwitcherDrawable(
            activity,
            BrandedColorScheme.APP_DEFAULT,
            TabSwitcherDrawable.TabSwitcherDrawableLocation.TAB_TOOLBAR);
    mTabsButton.setImageDrawable(mTabSwitcherDrawable);

    // The Quantanium design: Home, the Quantanium logo (this hub), a direct
    // incognito option, the tab switcher with its live count, and new tab.
    mBar.addView(mHomeButton, stretchParams());
    mBar.addView(mLogoButton, stretchParams());
    mBar.addView(mIncognitoButton, stretchParams());
    mBar.addView(mTabsButton, stretchParams());
    mBar.addView(mNewTabButton, stretchParams());

    ViewGroup.LayoutParams slotLp =
        new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    mContainer.addView(mBar, slotLp);

    mHomeButton.setOnClickListener(v -> mToolbarTabController.openHomepage());
    mLogoButton.setOnClickListener(v -> QuantaniumHub.show(mActivity));
    mIncognitoButton.setOnClickListener(v -> openIncognitoTab());
    mTabsButton.setOnClickListener(v -> mOpenTabSwitcherHandler.run());
    mNewTabButton.setOnClickListener(v -> openNewTab(false));

    mBrandedColorScheme = themeColorProvider.getBrandedColorScheme();
    mIsIncognito = mBrandedColorScheme == BrandedColorScheme.INCOGNITO;
    @ColorInt int initialColor = themeColorProvider.getThemeColor();
    mBackgroundColor =
        initialColor != 0
            ? initialColor
            : ChromeColors.getDefaultThemeColor(activity, mIsIncognito);
    mBar.setBackgroundColor(mBackgroundColor);

    ColorStateList initialTint = themeColorProvider.getTint();
    if (initialTint == null) {
      initialTint = ChromeColors.getPrimaryIconTint(activity, mIsIncognito);
    }
    applyTint(initialTint, mBrandedColorScheme);

    mThemeColorProvider.addThemeColorObserver(this);
    mThemeColorProvider.addTintObserver(this);

    mTabCountObserver =
        count -> {
          if (mDestroyed) {
            return;
          }
          mTabCount = Math.max(0, count);
          syncTabSwitcherDrawable();
        };
    mCurrentTabModelObserver =
        tabModel -> {
          if (mDestroyed) {
            return;
          }
          mIsIncognito = tabModel.isIncognitoBranded();
          mTabCount = Math.max(0, tabModel.getCount());
          syncTabSwitcherDrawable();
        };
    mTabModelSelectorReadyObserver =
        selector -> {
          if (mDestroyed || mTabModelSelector != null) {
            return;
          }
          if (mObservingTabModelSelector) {
            mObservingTabModelSelector = false;
            mTabModelSelectorSupplier.removeObserver(mTabModelSelectorReadyObserver);
          }
          attachTabModelSelector(selector);
        };
    TabModelSelector existingSelector = mTabModelSelectorSupplier.get();
    if (existingSelector != null) {
      attachTabModelSelector(existingSelector);
    } else {
      mObservingTabModelSelector = true;
      mTabModelSelectorSupplier.addSyncObserverAndPostIfNonNull(mTabModelSelectorReadyObserver);
    }

    mCurrentTabObserver =
        new CurrentTabObserver(
            activityTabProvider.asObservable(),
            new TabObserver() {
              @Override
              public void onUrlUpdated(Tab tab) {
                updateNavigationState(tab);
              }

              @Override
              public void onNavigationStateChanged() {
                updateNavigationState(activityTabProvider.get());
              }

              @Override
              public void onPageLoadStarted(Tab tab, GURL url) {
                updateNavigationState(tab);
              }

              @Override
              public void onPageLoadFinished(Tab tab, GURL url) {
                updateNavigationState(tab);
              }

              @Override
              public void onLoadStopped(Tab tab, boolean toDifferentDocument) {
                updateNavigationState(tab);
              }

              @Override
              public void onNavigationEntriesAppended(Tab tab) {
                updateNavigationState(tab);
              }

              @Override
              public void onNavigationEntriesDeleted(Tab tab) {
                updateNavigationState(tab);
              }

              @Override
              public void onContentChanged(Tab tab) {
                updateNavigationState(tab);
              }

              @Override
              public void onCrash(Tab tab) {
                updateNavigationState(tab);
              }
            },
            this::updateNavigationState);

    mLayoutStateObserver =
        new LayoutStateProvider.LayoutStateObserver() {
          @Override
          public void onStartedShowing(@LayoutType int layoutType) {
            if (layoutType == LayoutType.HUB) {
              mIsInHub = true;
            } else if (layoutType == LayoutType.TOOLBAR_SWIPE) {
              mIsToolbarSwipe = true;
            } else if (layoutType == LayoutType.BROWSING) {
              mIsInHub = false;
              mIsToolbarSwipe = false;
            }
            updateVisibility();
          }

          @Override
          public void onFinishedHiding(@LayoutType int layoutType) {
            if (layoutType == LayoutType.HUB) {
              mIsInHub = false;
            } else if (layoutType == LayoutType.TOOLBAR_SWIPE) {
              mIsToolbarSwipe = false;
            }
            updateVisibility();
          }
        };
    mLayoutStateProviderSupplier.onAvailable(
        mCallbackController.makeCancelable(this::attachLayoutStateProvider));

    mOmniboxFocusObserver =
        focused -> {
          mIsOmniboxFocused = Boolean.TRUE.equals(focused);
          updateVisibility();
        };
    mIsOmniboxFocused = Boolean.TRUE.equals(mOmniboxFocusStateSupplier.get());
    mOmniboxFocusStateSupplier.addSyncObserverAndPostIfNonNull(mOmniboxFocusObserver);

    updateNavigationState(activityTabProvider.get());
    syncTabSwitcherDrawable();
  }

  @Override
  public void initializeWithNative(
      BottomControlsVisibilityController visibilityController,
      Callback<Object> onModelTokenChange) {
    if (mDestroyed) {
      return;
    }
    mVisibilityController = visibilityController;
    mOnModelTokenChange = onModelTokenChange;
    updateNavigationState(null);
    syncTabSwitcherDrawable();
    updateVisibility();
    notifyModelTokenChanged();
  }

  @Override
  public void destroy() {
    if (mDestroyed) {
      return;
    }
    mDestroyed = true;
    mCallbackController.destroy();
    mThemeColorProvider.removeThemeColorObserver(this);
    mThemeColorProvider.removeTintObserver(this);
    mCurrentTabObserver.destroy();
    if (mObservingTabModelSelector) {
      mObservingTabModelSelector = false;
      mTabModelSelectorSupplier.removeObserver(mTabModelSelectorReadyObserver);
    }
    if (mTabModelSelector != null) {
      mTabModelSelector.getCurrentModelTabCountSupplier().removeObserver(mTabCountObserver);
      mTabModelSelector.getCurrentTabModelSupplier().removeObserver(mCurrentTabModelObserver);
      mTabModelSelector = null;
    }
    if (mLayoutStateProvider != null) {
      mLayoutStateProvider.removeObserver(mLayoutStateObserver);
      mLayoutStateProvider = null;
    }
    mOmniboxFocusStateSupplier.removeObserver(mOmniboxFocusObserver);
    mContainer.removeView(mBar);
  }

  @Override
  public @LayerScrollBehavior int getScrollBehavior() {
    return LayerScrollBehavior.DEFAULT_SCROLL_OFF;
  }

  @Override
  public @Nullable @ColorInt Integer getBackgroundColor() {
    return mBackgroundColor;
  }

  @Override
  public @BackPressResult int handleBackPress() {
    return BackPressResult.FAILURE;
  }

  @Override
  public NonNullObservableSupplier<Boolean> getHandleBackPressChangedSupplier() {
    return ObservableSuppliers.alwaysFalse();
  }

  @Override
  public void onThemeColorChanged(@ColorInt int color, boolean shouldAnimate) {
    if (mDestroyed) {
      return;
    }
    @ColorInt int resolved =
        color != 0 ? color : ChromeColors.getDefaultThemeColor(mActivity, mIsIncognito);
    if (resolved == mBackgroundColor) {
      return;
    }
    mBackgroundColor = resolved;
    mBar.setBackgroundColor(resolved);
    notifyModelTokenChanged();
  }

  @Override
  public void onTintChanged(
      @Nullable ColorStateList tint,
      @Nullable ColorStateList activityFocusTint,
      @BrandedColorScheme int brandedColorScheme) {
    if (mDestroyed) {
      return;
    }
    boolean incognitoScheme = brandedColorScheme == BrandedColorScheme.INCOGNITO;
    ColorStateList resolved =
        tint != null ? tint : ChromeColors.getPrimaryIconTint(mActivity, incognitoScheme);
    applyTint(resolved, brandedColorScheme);
    notifyModelTokenChanged();
  }

  private void attachTabModelSelector(TabModelSelector selector) {
    if (mDestroyed) {
      return;
    }
    mTabModelSelector = selector;
    selector.getCurrentModelTabCountSupplier().addSyncObserverAndPostIfNonNull(mTabCountObserver);
    selector.getCurrentTabModelSupplier().addSyncObserverAndPostIfNonNull(mCurrentTabModelObserver);
  }

  private void attachLayoutStateProvider(LayoutStateProvider provider) {
    if (mDestroyed) {
      return;
    }
    mLayoutStateProvider = provider;
    mIsInHub = provider.isLayoutVisible(LayoutType.HUB);
    mIsToolbarSwipe = provider.isLayoutVisible(LayoutType.TOOLBAR_SWIPE);
    provider.addObserver(mLayoutStateObserver);
    updateVisibility();
  }

  private void updateVisibility() {
    if (mDestroyed || mVisibilityController == null) {
      return;
    }
    boolean visible = !mIsInHub && !mIsToolbarSwipe && !mIsOmniboxFocused;
    mVisibilityController.setBottomControlsVisible(visible);
  }

  private void updateNavigationState(@Nullable Tab tab) {
    if (mDestroyed) {
      return;
    }
    Tab active = tab;
    if (active == null && mTabModelSelector != null) {
      active = mTabModelSelector.getCurrentTab();
    }
    notifyModelTokenChanged();
  }

  private void applyTint(
      ColorStateList tint, @BrandedColorScheme int brandedColorScheme) {
    mIconTint = tint;
    mBrandedColorScheme = brandedColorScheme;
    int bgRes =
        (brandedColorScheme == BrandedColorScheme.INCOGNITO
                || brandedColorScheme == BrandedColorScheme.DARK_BRANDED_THEME)
            ? R.drawable.default_icon_background_baseline
            : R.drawable.default_icon_background;

    for (ChromeImageButton button :
        new ChromeImageButton[] {mHomeButton, mIncognitoButton, mNewTabButton}) {
      ImageViewCompat.setImageTintList(button, tint);
      button.setBackgroundResource(bgRes);
    }
    // Preserve the Quantanium gradient swirl logo colors instead of painting
    // a solid monochrome tint over R.drawable.chrome_logo_24dp.
    ImageViewCompat.setImageTintList(mLogoButton, null);
    mLogoButton.setBackgroundResource(bgRes);

    mTabsButton.setBackgroundResource(bgRes);
    mPlusDrawable.setTintListFromBar(tint);
    mTabSwitcherDrawable.setTint(tint);
    mTabSwitcherDrawable.setNotificationBackground(brandedColorScheme);
  }

  private void syncTabSwitcherDrawable() {
    if (mDestroyed) {
      return;
    }
    mTabSwitcherDrawable.updateForTabCount(mTabCount, mIsIncognito);
    String desc =
        mActivity
            .getResources()
            .getQuantityString(
                R.plurals.accessibility_toolbar_btn_tabswitcher_toggle_default,
                mTabCount,
                mTabCount);
    mTabsButton.setContentDescription(desc);
    TooltipCompat.setTooltipText(mTabsButton, desc);
    if (mIconTint != null) {
      mTabSwitcherDrawable.setTint(mIconTint);
    }
    mTabSwitcherDrawable.setNotificationBackground(mBrandedColorScheme);
    notifyModelTokenChanged();
  }

  /**
   * Opens a fresh tab in the requested model. Incognito availability is
   * checked through Chromium's own gate; when the user disabled incognito the
   * button falls back to a regular new tab so it never dead-ends.
   */
  private void openIncognitoTab() {
    TabModelSelector selector = mTabModelSelector;
    if (selector != null) {
      Profile profile = selector.getModel(false).getProfile();
      if (profile != null && !IncognitoUtils.isIncognitoModeEnabled(profile)) {
        // Incognito is disabled (profile gate): fall back to a normal tab so
        // the control never dead-ends.
        openNewTab(false);
        return;
      }
    }
    openNewTab(true);
  }

  private void openNewTab(boolean incognito) {
    Quantanium.core().tabs().openNew("chrome://newtab", incognito);
  }

  private void notifyModelTokenChanged() {
    if (!mDestroyed && mOnModelTokenChange != null) {
      mOnModelTokenChange.onResult(new Object());
    }
  }

  private static ChromeImageButton createIconButton(
      Activity activity, int drawableRes, String description) {
    ChromeImageButton button = new ChromeImageButton(activity);
    if (drawableRes != 0) {
      button.setImageResource(drawableRes);
    }
    if (!description.isEmpty()) {
      button.setContentDescription(description);
      TooltipCompat.setTooltipText(button, description);
    }
    button.setScaleType(ImageView.ScaleType.CENTER);
    button.setBackgroundResource(R.drawable.default_icon_background);
    int touch = activity.getResources().getDimensionPixelSize(R.dimen.toolbar_button_width);
    button.setMinimumWidth(touch);
    button.setMinimumHeight(touch);
    return button;
  }

  private static LinearLayout.LayoutParams stretchParams() {
    return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
  }
}
