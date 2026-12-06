// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge;

import android.app.Activity;
import com.quantanium.browser.api.QuantaniumCore;
import com.quantanium.browser.api.UiProvider;

public final class Quantanium {
  private static volatile QuantaniumCore sCore;
  private static volatile UiProvider sUiProvider;

  private Quantanium() {}

  public static QuantaniumCore core() {
    if (sCore == null) {
      synchronized (Quantanium.class) {
        if (sCore == null) {
          sCore = new CoreImpl();
        }
      }
    }
    return sCore;
  }

  public static void registerUi(UiProvider provider) {
    sUiProvider = provider;
    if (provider != null) {
      provider.onCoreReady(core());
    }
  }

  public static void notifyActivityStarted(Activity activity) {
    UiProvider provider = sUiProvider;
    if (provider != null && activity != null) {
      provider.onActivityStarted(activity);
    }
  }
}
