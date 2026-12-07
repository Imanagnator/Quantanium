// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.ui;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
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
import java.util.function.Consumer;

public final class ExtensionFilePickerFragment extends Fragment {
  private static final String TAG = "QuantaniumExtPicker";
  private Consumer<File> mOnPicked;
  private ActivityResultLauncher<Intent> mLauncher;
  private boolean mLaunched;

  public static void pickPackage(
      @NonNull FragmentActivity activity, @NonNull Consumer<File> onPicked) {
    FragmentManager fm = activity.getSupportFragmentManager();
    Fragment existing = fm.findFragmentByTag(TAG);
    if (existing != null) {
      fm.beginTransaction().remove(existing).commitNowAllowingStateLoss();
    }
    ExtensionFilePickerFragment fragment = new ExtensionFilePickerFragment();
    fragment.mOnPicked = onPicked;
    fm.beginTransaction().add(fragment, TAG).commitNowAllowingStateLoss();
  }

  @Override
  public void onCreate(@Nullable Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);
    mLauncher =
        registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
              Activity host = getActivity();
              Uri uri =
                  (result.getResultCode() == Activity.RESULT_OK && result.getData() != null)
                      ? result.getData().getData()
                      : null;
              File staged = (host != null && uri != null) ? stageToCache(host, uri) : null;
              Consumer<File> cb = mOnPicked;
              mOnPicked = null;
              if (isAdded()) {
                getParentFragmentManager().beginTransaction().remove(this).commitAllowingStateLoss();
              }
              if (cb != null && staged != null) {
                cb.accept(staged);
              }
            });
  }

  @Override
  public void onResume() {
    super.onResume();
    if (!mLaunched) {
      mLaunched = true;
      Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
      intent.addCategory(Intent.CATEGORY_OPENABLE);
      intent.setType("*/*");
      intent.putExtra(
          Intent.EXTRA_MIME_TYPES,
          new String[] {
            "application/zip",
            "application/x-chrome-extension",
            "application/octet-stream",
          });
      mLauncher.launch(intent);
    }
  }

  private static @Nullable File stageToCache(@NonNull Activity activity, @NonNull Uri uri) {
    String fileName = queryDisplayName(activity, uri);
    String ext =
        fileName.toLowerCase(Locale.ROOT).endsWith(".zip") ? ".zip" : ".crx";
    File out = new File(activity.getCacheDir(), "quantanium_ext_install" + ext);
    if (out.exists()) {
      //noinspection ResultOfMethodCallIgnored
      out.delete();
    }
    try (InputStream in = activity.getContentResolver().openInputStream(uri);
        FileOutputStream fos = new FileOutputStream(out)) {
      if (in == null) {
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
