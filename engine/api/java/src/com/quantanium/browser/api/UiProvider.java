// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.api;

import android.app.Activity;
import androidx.annotation.NonNull;

public interface UiProvider {
  void onCoreReady(@NonNull QuantaniumCore core);

  void onActivityStarted(@NonNull Activity activity);
}
