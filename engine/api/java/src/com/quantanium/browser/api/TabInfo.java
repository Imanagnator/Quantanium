// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.api;

public final class TabInfo {
  public final int id;
  public final String url;
  public final String title;
  public final boolean incognito;
  public final boolean active;

  public TabInfo(int id, String url, String title, boolean incognito, boolean active) {
    this.id = id;
    this.url = url;
    this.title = title;
    this.incognito = incognito;
    this.active = active;
  }
}
