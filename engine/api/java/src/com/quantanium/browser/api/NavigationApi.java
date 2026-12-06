// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.api;

public interface NavigationApi {
  void loadUrl(String url);

  void back();

  void forward();

  void reload();

  void stop();

  boolean canGoBack();

  boolean canGoForward();

  String currentUrl();

  String currentTitle();
}
