// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.api;

public interface NavigationApi {
  void loadUrl(String url);

  void back();

  void forward();

  /** Loads the user's homepage (or the NTP when none is set) in the active tab. */
  void home();

  void reload();

  void stop();

  boolean canGoBack();

  boolean canGoForward();

  String currentUrl();

  String currentTitle();
}
