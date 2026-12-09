// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge;

import android.app.Activity;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import com.quantanium.browser.api.ExtensionInfo;
import com.quantanium.browser.api.ExtensionsApi;
import com.quantanium.browser.api.Subscription;
import org.chromium.base.ActivityState;
import org.chromium.base.ApplicationStatus;
import org.chromium.base.Callback;
import org.chromium.base.task.PostTask;
import org.chromium.base.task.TaskTraits;
import org.chromium.chrome.R;
import org.chromium.chrome.browser.app.ChromeActivity;
import org.chromium.chrome.browser.profiles.Profile;
import org.chromium.chrome.browser.profiles.ProfileManager;
import org.chromium.chrome.browser.toolbar.ToolbarManager;
import org.chromium.chrome.browser.toolbar.extensions.ExtensionsToolbarCoordinator;
import org.chromium.components.prefs.PrefChangeRegistrar;
import org.chromium.components.user_prefs.UserPrefs;
import org.jni_zero.CalledByNative;
import org.jni_zero.JniType;
import org.jni_zero.NativeMethods;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

final class ExtensionsImpl implements ExtensionsApi {
  private static final String SETTINGS_PREF = "extensions.settings";
  private static final String PINNED_PREF = "extensions.pinned_extensions";
  private static final int FIELD_COUNT = 7;

  @Override
  public List<ExtensionInfo> list() {
    Profile profile = regularProfileOrNull();
    if (profile == null) {
      return new ArrayList<>();
    }
    String[] fields = ExtensionsImplJni.get().list(profile);
    List<ExtensionInfo> items = new ArrayList<>();
    if (fields == null) {
      return items;
    }
    for (int i = 0; i + FIELD_COUNT <= fields.length; i += FIELD_COUNT) {
      items.add(
          new ExtensionInfo(
              fields[i],
              fields[i + 1],
              fields[i + 2],
              isTrue(fields[i + 3]),
              isTrue(fields[i + 4]),
              isTrue(fields[i + 5]),
              isTrue(fields[i + 6])));
    }
    return items;
  }

  @Override
  public void setEnabled(String id, boolean enabled) {
    Profile profile = regularProfileOrNull();
    if (profile == null || id == null || id.isEmpty()) {
      return;
    }
    ExtensionsImplJni.get().setEnabled(profile, id, enabled);
  }

  @Override
  public void setAllowedInIncognito(String id, boolean allowed) {
    Profile profile = regularProfileOrNull();
    if (profile == null || id == null || id.isEmpty()) {
      return;
    }
    ExtensionsImplJni.get().setAllowedInIncognito(profile, id, allowed);
  }

  @Override
  public void setPinned(String id, boolean pinned) {
    Profile profile = regularProfileOrNull();
    if (profile == null || id == null || id.isEmpty()) {
      return;
    }
    ExtensionsImplJni.get().setPinned(profile, id, pinned);
  }

  @Override
  public void remove(String id) {
    Profile profile = regularProfileOrNull();
    if (profile == null || id == null || id.isEmpty()) {
      return;
    }
    ExtensionsImplJni.get().remove(profile, id);
  }

  @Override
  public void openOptions(String id) {
    Profile profile = regularProfileOrNull();
    if (profile == null || id == null || id.isEmpty()) {
      return;
    }
    String url = ExtensionsImplJni.get().optionsUrl(profile, id);
    if (url != null && !url.isEmpty()) {
      Quantanium.core().tabs().openNew(url, false);
    }
  }

  @Override
  public boolean openPopup(Activity activity, String id) {
    if (!(activity instanceof ChromeActivity chrome)
        || chrome.isFinishing()
        || chrome.isDestroyed()) {
      return false;
    }
    ToolbarManager toolbar = chrome.getToolbarManager();
    ExtensionsToolbarCoordinator coordinator =
        toolbar == null ? null : toolbar.getExtensionsToolbarCoordinator();
    if (coordinator == null) {
      return false;
    }
    if (id != null && !id.isEmpty()) {
      Profile profile = regularProfileOrNull();
      if (profile == null || !ExtensionsImplJni.get().hasAction(profile, id)) {
        return false;
      }
      coordinator.runAction(id);
    } else {
      coordinator.showExtensionsMenu();
    }
    return true;
  }

  @Override
  public void install(Activity activity, File packageFile, Consumer<Integer> done) {
    Profile profile = regularProfileOrNull();
    if (profile == null
        || activity == null
        || activity.isFinishing()
        || activity.isDestroyed()
        || packageFile == null
        || !packageFile.isFile()) {
      if (done != null) {
        done.accept(RESULT_FAILED);
      }
      return;
    }
    Callback<Integer> callback =
        result -> {
          if (done != null) {
            done.accept(result);
          }
        };
    ExtensionsImplJni.get()
        .install(profile, activity, packageFile.getAbsolutePath(), callback);
  }

  @CalledByNative
  private static void promptInstall(
      Activity activity,
      @JniType("std::string") String title,
      @JniType("std::string") String heading,
      @JniType("std::vector<std::string>") String[] permissions,
      @JniType("std::string") String acceptLabel,
      @JniType("std::string") String cancelLabel,
      Callback<Boolean> answer) {
    boolean[] resolved = new boolean[1];
    Callback<Boolean> respondOnce =
        accepted -> {
          if (resolved[0]) return;
          resolved[0] = true;
          if (answer != null) {
            answer.onResult(accepted);
          }
        };
    if (activity == null
        || activity.isFinishing()
        || activity.isDestroyed()
        || ApplicationStatus.getStateForActivity(activity) == ActivityState.DESTROYED) {
      respondOnce.onResult(false);
      return;
    }
    StringBuilder body = new StringBuilder();
    if (permissions != null && permissions.length > 0) {
      body.append(heading == null ? "" : heading);
      for (String permission : permissions) {
        if (permission != null && !permission.isEmpty()) {
          body.append("\n\n\u2022 ").append(permission);
        }
      }
    }
    AlertDialog.Builder builder =
        new AlertDialog.Builder(activity, R.style.ThemeOverlay_BrowserUI_AlertDialog)
            .setTitle(title)
            .setPositiveButton(acceptLabel, (dialog, which) -> respondOnce.onResult(true))
            .setNegativeButton(cancelLabel, (dialog, which) -> respondOnce.onResult(false));
    if (body.length() > 0) {
      builder.setMessage(body.toString());
    }
    AlertDialog dialog = builder.create();
    ApplicationStatus.ActivityStateListener listener =
        (changed, state) -> {
          if (state == ActivityState.DESTROYED && dialog.isShowing()) {
            dialog.dismiss();
          }
        };
    ApplicationStatus.registerStateListenerForActivity(listener, activity);
    dialog.setOnDismissListener(
        closed -> {
          ApplicationStatus.unregisterActivityStateListener(listener);
          respondOnce.onResult(false);
        });
    dialog.show();
  }

  @Override
  public Subscription observe(Runnable onChange) {
    Profile profile = regularProfileOrNull();
    if (profile == null || onChange == null) {
      return () -> {};
    }
    final AtomicBoolean disposed = new AtomicBoolean(false);
    PrefChangeRegistrar registrar = new PrefChangeRegistrar(UserPrefs.get(profile));
    PrefChangeRegistrar.PrefObserver observer =
        () -> {
          if (disposed.get()) return;
          PostTask.postTask(
              TaskTraits.UI_DEFAULT,
              () -> {
                if (!disposed.get()) {
                  onChange.run();
                }
              });
        };
    registrar.addObserver(SETTINGS_PREF, observer);
    registrar.addObserver(PINNED_PREF, observer);
    return () -> {
      if (disposed.compareAndSet(false, true)) {
        registrar.destroy();
      }
    };
  }

  private static boolean isTrue(String value) {
    return "1".equals(value);
  }

  private static @Nullable Profile regularProfileOrNull() {
    if (!ProfileManager.isInitialized()) {
      return null;
    }
    Profile profile = ProfileManager.getLastUsedRegularProfile();
    if (profile == null || profile.shutdownStarted() || !UserPrefs.areNativePrefsLoaded(profile)) {
      return null;
    }
    return profile;
  }

  @NativeMethods
  interface Natives {
    @JniType("std::vector<std::string>")
    String[] list(@JniType("Profile*") Profile profile);

    boolean hasAction(@JniType("Profile*") Profile profile, @JniType("std::string") String id);

    void setEnabled(
        @JniType("Profile*") Profile profile,
        @JniType("std::string") String id,
        boolean enabled);

    void setAllowedInIncognito(
        @JniType("Profile*") Profile profile,
        @JniType("std::string") String id,
        boolean allowed);

    void setPinned(
        @JniType("Profile*") Profile profile,
        @JniType("std::string") String id,
        boolean pinned);

    void remove(@JniType("Profile*") Profile profile, @JniType("std::string") String id);

    @JniType("std::string")
    String optionsUrl(@JniType("Profile*") Profile profile, @JniType("std::string") String id);

    void install(
        @JniType("Profile*") Profile profile,
        Activity activity,
        @JniType("std::string") String path,
        Callback<Integer> done);
  }
}
