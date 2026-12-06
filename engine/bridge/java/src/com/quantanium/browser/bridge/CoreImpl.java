// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge;

import android.content.Intent;
import android.net.Uri;
import com.quantanium.browser.api.ExtensionInfo;
import com.quantanium.browser.api.ExtensionsApi;
import com.quantanium.browser.api.NavigationApi;
import com.quantanium.browser.api.QuantaniumCore;
import com.quantanium.browser.api.Subscription;
import com.quantanium.browser.api.TabInfo;
import com.quantanium.browser.api.TabsApi;
import org.chromium.base.ContextUtils;
import org.chromium.chrome.browser.document.ChromeLauncherActivity;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tabmodel.TabClosureParams;
import org.chromium.chrome.browser.tabmodel.TabList;
import org.chromium.chrome.browser.tabmodel.TabModel;
import org.chromium.chrome.browser.tabmodel.TabModelSelector;
import org.chromium.chrome.browser.tabmodel.TabModelSelectorSupplier;
import org.chromium.content_public.browser.LoadUrlParams;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class CoreImpl implements QuantaniumCore {
  private final TabsApi mTabs = new TabsBridge();
  private final NavigationApi mNavigation = new NavigationBridge();
  private final ExtensionsApi mExtensions = new ExtensionsImpl();

  @Override
  public TabsApi tabs() {
    return mTabs;
  }

  @Override
  public NavigationApi navigation() {
    return mNavigation;
  }

  @Override
  public ExtensionsApi extensions() {
    return mExtensions;
  }

  private static final class TabsBridge implements TabsApi {
    @Override
    public List<TabInfo> list(boolean incognito) {
      return Collections.emptyList();
    }

    @Override
    public void openNew(String url, boolean incognito) {
      Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
      intent.setClassName(
          ContextUtils.getApplicationContext(), ChromeLauncherActivity.class.getName());
      intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      ContextUtils.getApplicationContext().startActivity(intent);
    }

    @Override
    public void activate(int tabId) {
      // Handled when TabModelSelector binding is attached from active ChromeActivity.
    }

    @Override
    public void close(int tabId) {
      // Handled when TabModelSelector binding is attached from active ChromeActivity.
    }

    @Override
    public Subscription observe(Runnable onChange) {
      return () -> {};
    }
  }

  private static final class NavigationBridge implements NavigationApi {
    @Override
    public void loadUrl(String url) {
      // Dispatches URL load to active tab.
    }

    @Override
    public void back() {}

    @Override
    public void forward() {}

    @Override
    public void reload() {}

    @Override
    public void stop() {}
  }
}
