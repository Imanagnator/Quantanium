// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.ui;

import android.app.Activity;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentActivity;
import com.quantanium.browser.api.ExtensionsApi;
import com.quantanium.browser.api.QuantaniumCore;
import com.quantanium.browser.api.QuantaniumHooks;
import com.quantanium.browser.api.UiProvider;

/**
 * Quantanium's UI provider. The bottom navigation bar moved to
 * {@code com.quantanium.browser.bridge.QuantaniumBottomBar} (chrome_java) so
 * it can use Chromium's real toolbar icons, colors and the native
 * TabSwitcherDrawable; this provider keeps the UI-independent pieces that
 * need a FragmentActivity — the CRX/ZIP extension install picker.
 */
public final class QuantaniumUiProvider implements UiProvider {
  private volatile QuantaniumCore mCore;

  @Override
  public void onCoreReady(@NonNull QuantaniumCore core) {
    mCore = core;
    QuantaniumHooks.setExtensionPackageInstaller(
        activity -> {
          QuantaniumCore currentCore = mCore;
          if (currentCore == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
          }
          if (!(activity instanceof FragmentActivity fa)) {
            Toast.makeText(
                    activity,
                    "Open a browser window to install CRX or ZIP extensions",
                    Toast.LENGTH_SHORT)
                .show();
            return;
          }
          ExtensionFilePickerFragment.pickPackage(
              fa,
              (liveActivity, file) ->
                  currentCore
                      .extensions()
                      .install(
                          liveActivity,
                          file,
                          code -> {
                            //noinspection ResultOfMethodCallIgnored
                            file.delete();
                            if (liveActivity.isFinishing() || liveActivity.isDestroyed()) {
                              return;
                            }
                            String msg =
                                code == ExtensionsApi.RESULT_INSTALLED
                                    ? "Extension installed"
                                    : (code == ExtensionsApi.RESULT_CANCELED
                                        ? "Extension install canceled"
                                        : "Extension install failed");
                            liveActivity.runOnUiThread(
                                () -> {
                                  if (!liveActivity.isFinishing() && !liveActivity.isDestroyed()) {
                                    Toast.makeText(liveActivity, msg, Toast.LENGTH_SHORT).show();
                                  }
                                });
                          }));
        });
  }

  /**
   * No-op: the bottom navigation bar is attached by the bridge
   * (QuantaniumBottomBar) directly from chrome_java, which has access to
   * Chromium's native toolbar resources. This class deliberately keeps no
   * view-building code.
   */
  @Override
  public void onActivityStarted(@NonNull Activity activity) {}
}
