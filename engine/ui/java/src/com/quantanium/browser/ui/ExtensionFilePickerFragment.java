// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.ui;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.Locale;
import java.util.function.BiConsumer;

public final class ExtensionFilePickerFragment extends Fragment {
  private static final String TAG = "QuantaniumExtPicker";
  private static final String KEY_LAUNCHED = "quantanium_picker_launched";
  private static final String CACHE_PREFIX = "quantanium_ext_install_";

  // Application-scoped handler avoids leaking an Activity across configuration changes
  // and keeps installs working even if Android recreates the host Activity while picking.
  private static volatile @Nullable BiConsumer<Activity, File> sOnPicked;

  private ActivityResultLauncher<Intent> mLauncher;
  private boolean mLaunched;

  public static void pickPackage(
      @NonNull FragmentActivity activity, @NonNull BiConsumer<Activity, File> onPicked) {
    if (activity.isFinishing() || activity.isDestroyed()) {
      return;
    }
    FragmentManager fm = activity.getSupportFragmentManager();
    if (fm.isDestroyed()) {
      return;
    }
    Fragment existing = fm.findFragmentByTag(TAG);
    if (existing != null) {
      fm.beginTransaction().remove(existing).commitNowAllowingStateLoss();
    }
    sOnPicked = onPicked;
    ExtensionFilePickerFragment fragment = new ExtensionFilePickerFragment();
    fm.beginTransaction().add(fragment, TAG).commitNowAllowingStateLoss();
  }

  @Override
  public void onCreate(@Nullable Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    if (savedInstanceState != null) {
      mLaunched = savedInstanceState.getBoolean(KEY_LAUNCHED, false);
    }
    mLauncher =
        registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
              Activity host = getActivity();
              boolean ok = result.getResultCode() == Activity.RESULT_OK && result.getData() != null;
              Uri uri = ok ? result.getData().getData() : null;
              File staged = (host != null && uri != null) ? stageToCache(host, uri) : null;
              BiConsumer<Activity, File> cb = sOnPicked;
              sOnPicked = null;
              detachSelf();
              if (uri != null && staged == null && host != null && !host.isFinishing()) {
                Toast.makeText(
                        host, "Could not read selected extension file", Toast.LENGTH_SHORT)
                    .show();
              }
              if (cb != null && host != null && staged != null) {
                cb.accept(host, staged);
              } else if (staged != null) {
                //noinspection ResultOfMethodCallIgnored
                staged.delete();
              }
            });
  }

  private void detachSelf() {
    if (isAdded() && !getParentFragmentManager().isDestroyed()) {
      getParentFragmentManager().beginTransaction().remove(this).commitAllowingStateLoss();
    }
  }

  @Override
  public void onSaveInstanceState(@NonNull Bundle outState) {
    super.onSaveInstanceState(outState);
    outState.putBoolean(KEY_LAUNCHED, mLaunched);
  }

  @Override
  public void onResume() {
    super.onResume();
    if (sOnPicked == null) {
      detachSelf();
      return;
    }
    if (!mLaunched) {
      mLaunched = true;
      Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
      intent.addCategory(Intent.CATEGORY_OPENABLE);
      intent.setType("*/*");
      intent.putExtra(
          Intent.EXTRA_MIME_TYPES,
          new String[] {
            "application/zip",
            "application/x-zip-compressed",
            "application/x-chrome-extension",
            "application/x-crx",
            "application/octet-stream",
          });
      mLauncher.launch(intent);
    }
  }

  private static @Nullable File stageToCache(@NonNull Activity activity, @NonNull Uri uri) {
    File cacheDir = activity.getCacheDir();
    File[] oldFiles = cacheDir.listFiles();
    if (oldFiles != null) {
      for (File f : oldFiles) {
        if (f.getName().startsWith(CACHE_PREFIX)) {
          //noinspection ResultOfMethodCallIgnored
          f.delete();
        }
      }
    }
    String fileName = queryDisplayName(activity, uri);
    String ext = fileName.toLowerCase(Locale.ROOT).endsWith(".zip") ? ".zip" : ".crx";
    File out = new File(cacheDir, CACHE_PREFIX + System.currentTimeMillis() + ext);
    try (InputStream in = activity.getContentResolver().openInputStream(uri);
        FileOutputStream fos = new FileOutputStream(out)) {
      if (in == null) {
        //noinspection ResultOfMethodCallIgnored
        out.delete();
        return null;
      }
      byte[] buf = new byte[8192];
      int read;
      while ((read = in.read(buf)) != -1) {
        fos.write(buf, 0, read);
      }
      fos.flush();
      return out;
    } catch (Exception e) {
      //noinspection ResultOfMethodCallIgnored
      out.delete();
      return null;
    }
  }

  private static String queryDisplayName(@NonNull Activity activity, @NonNull Uri uri) {
    try (Cursor c = activity.getContentResolver().query(uri, null, null, null, null)) {
      if (c != null && c.moveToFirst()) {
        int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
        if (idx >= 0) {
          String name = c.getString(idx);
          if (name != null) {
            return name;
          }
        }
      }
    } catch (Exception ignored) {
    }
    String last = uri.getLastPathSegment();
    return last == null ? "" : last;
  }
}
