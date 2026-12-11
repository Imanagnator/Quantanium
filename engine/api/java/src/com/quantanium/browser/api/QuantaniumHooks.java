// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.api;

import android.app.Activity;
import androidx.annotation.Nullable;

public final class QuantaniumHooks {
  private static volatile @Nullable ExtensionPackageInstaller sPackageInstaller;

  private QuantaniumHooks() {}

  public static void setExtensionPackageInstaller(
      @Nullable ExtensionPackageInstaller installer) {
    sPackageInstaller = installer;
  }

  public static boolean promptInstallExtensionPackage(@Nullable Activity activity) {
    ExtensionPackageInstaller installer = sPackageInstaller;
    if (installer == null
        || activity == null
        || activity.isFinishing()
        || activity.isDestroyed()) {
      return false;
    }
    installer.promptAndInstall(activity);
    return true;
  }
}
