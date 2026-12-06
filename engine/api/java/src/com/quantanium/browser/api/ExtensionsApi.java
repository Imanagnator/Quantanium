// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.api;

import android.app.Activity;
import java.io.File;
import java.util.List;
import java.util.function.Consumer;

public interface ExtensionsApi {
  int RESULT_INSTALLED = 0;
  int RESULT_CANCELED = 1;
  int RESULT_FAILED = 2;

  List<ExtensionInfo> list();

  void setEnabled(String id, boolean enabled);

  void setAllowedInIncognito(String id, boolean allowed);

  void setPinned(String id, boolean pinned);

  void remove(String id);

  void openOptions(String id);

  boolean openPopup(Activity activity, String id);

  void install(Activity activity, File packageFile, Consumer<Integer> done);

  Subscription observe(Runnable onChange);
}
