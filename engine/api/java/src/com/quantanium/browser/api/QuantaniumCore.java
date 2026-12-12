// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.api;

public interface QuantaniumCore {
  TabsApi tabs();

  NavigationApi navigation();

  ExtensionsApi extensions();

  /** Opens Chromium's native app menu (the same one the toolbar menu button opens). */
  void showAppMenu();

  /**
   * Whether the currently selected tab model is incognito. The bottom bar
   * uses it to follow Chromium's incognito surface and icon colors.
   */
  boolean isIncognitoSelected();
}
