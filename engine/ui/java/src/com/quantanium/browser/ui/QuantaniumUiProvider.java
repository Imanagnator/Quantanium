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

  @Override
  public void onActivityStarted(@NonNull Activity activity) {
    // Quantanium now uses Chromium's native Android UI directly without
    // injecting a floating dock or altering system navigation bar insets.
  }
}
