// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.api;

import java.util.List;

public interface TabsApi {
  List<TabInfo> list(boolean incognito);

  void openNew(String url, boolean incognito);

  void activate(int tabId);

  void close(int tabId);

  /** Opens Chromium's native tab switcher (the same view the toolbar button opens). */
  void showTabSwitcher();

  Subscription observe(Runnable onChange);
}
