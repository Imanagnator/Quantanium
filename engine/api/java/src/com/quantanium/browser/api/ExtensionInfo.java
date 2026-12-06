// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.api;

public final class ExtensionInfo {
  public final String id;
  public final String name;
  public final String version;
  public final boolean enabled;
  public final boolean incognitoAllowed;
  public final boolean pinned;
  public final boolean hasOptions;

  public ExtensionInfo(
      String id,
      String name,
      String version,
      boolean enabled,
      boolean incognitoAllowed,
      boolean pinned,
      boolean hasOptions) {
    this.id = id;
    this.name = name;
    this.version = version;
    this.enabled = enabled;
    this.incognitoAllowed = incognitoAllowed;
    this.pinned = pinned;
    this.hasOptions = hasOptions;
  }
}
