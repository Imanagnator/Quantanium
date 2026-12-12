// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge;

import android.app.Activity;
import com.quantanium.browser.api.QuantaniumCore;
import com.quantanium.browser.api.UiProvider;
import org.chromium.chrome.browser.app.ChromeActivity;

public final class Quantanium {
  private static volatile CoreImpl sCore;
  private static volatile UiProvider sUiProvider;

  private Quantanium() {}

  private static CoreImpl ensureCore() {
    if (sCore == null) {
      synchronized (Quantanium.class) {
        if (sCore == null) {
          sCore = new CoreImpl();
        }
      }
    }
    return sCore;
  }

  public static QuantaniumCore core() {
    return ensureCore();
  }

  public static void registerUi(UiProvider provider) {
    sUiProvider = provider;
    if (provider != null) {
      provider.onCoreReady(ensureCore());
    }
  }

  public static void notifyActivityStarted(Activity activity) {
    CoreImpl core = ensureCore();
    if (activity instanceof ChromeActivity chrome) {
      core.setActiveActivity(chrome);
    }
    if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
      QuantaniumBottomBar.attach(activity, core);
    }
    UiProvider provider = sUiProvider;
    if (provider != null && activity != null) {
      provider.onActivityStarted(activity);
    }
  }
}
