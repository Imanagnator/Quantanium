// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;
import com.quantanium.browser.api.QuantaniumCore;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

final class BookmarksDialog {
  private BookmarksDialog() {}

  static void show(@NonNull Activity activity, @NonNull QuantaniumCore core) {
    if (activity.isFinishing() || activity.isDestroyed()) {
      return;
    }

    UiPrefs.Theme t = UiPrefs.theme(activity);
    int pad = UiPrefs.dp(activity, 16);
    LinearLayout root = new LinearLayout(activity);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(pad, pad, pad, pad);
    GradientDrawable rootBg = new GradientDrawable();
    rootBg.setColor(t.dialogBg);
    rootBg.setCornerRadius(UiPrefs.dp(activity, 20));
    rootBg.setStroke(UiPrefs.dp(activity, 1), t.stroke);
    root.setBackground(rootBg);

    LinearLayout header = new LinearLayout(activity);
    header.setOrientation(LinearLayout.HORIZONTAL);
    header.setGravity(Gravity.CENTER_VERTICAL);

    TextView heading = new TextView(activity);
    heading.setText("Bookmarks");
    heading.setTextColor(t.textMain);
    heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
    heading.setSingleLine(true);
    heading.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams titleLp =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    titleLp.rightMargin = UiPrefs.dp(activity, 8);
    heading.setLayoutParams(titleLp);
    header.addView(heading);

    String currentUrl = core.navigation().currentUrl();
    boolean alreadySaved = BookmarkStore.contains(activity, currentUrl);
    Button saveBtn =
        UiPrefs.makePill(
            activity,
            alreadySaved ? "\u2605 Saved" : "+ Bookmark Page",
            alreadySaved ? t.secondary : t.accent,
            alreadySaved ? t.secondaryFg : t.accentFg,
            Color.TRANSPARENT);
    header.addView(saveBtn);
    root.addView(header);

    EditText searchInput = new EditText(activity);
    searchInput.setSingleLine(true);
    searchInput.setMinHeight(UiPrefs.dp(activity, 48));
    searchInput.setMinimumHeight(UiPrefs.dp(activity, 48));
    searchInput.setHint("Filter bookmarks...");
    searchInput.setTextColor(t.textMain);
    searchInput.setHintTextColor(t.textSub);
    int inputPad = UiPrefs.dp(activity, 12);
    searchInput.setPadding(inputPad, inputPad, inputPad, inputPad);
    GradientDrawable inputBg = new GradientDrawable();
    inputBg.setColor(t.inputBg);
    inputBg.setCornerRadius(UiPrefs.dp(activity, 14));
    inputBg.setStroke(UiPrefs.dp(activity, 1), t.stroke);
    searchInput.setBackground(inputBg);
    LinearLayout.LayoutParams inputLp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    inputLp.topMargin = UiPrefs.dp(activity, 10);
    inputLp.bottomMargin = UiPrefs.dp(activity, 10);
    root.addView(searchInput, inputLp);

    HorizontalScrollView toolsScroller = new HorizontalScrollView(activity);
    toolsScroller.setHorizontalScrollBarEnabled(false);
    LinearLayout toolsRow = new LinearLayout(activity);
    toolsRow.setOrientation(LinearLayout.HORIZONTAL);
    toolsRow.setPadding(0, 0, 0, UiPrefs.dp(activity, 10));
    Button exportBtn =
        UiPrefs.makePill(activity, "Export HTML", t.surfaceAlt, t.textMain, t.stroke);
    Button chromeBookmarksBtn =
        UiPrefs.makePill(activity, "Chrome Bookmarks", t.surfaceAlt, t.textMain, t.stroke);
    toolsRow.addView(exportBtn);
    toolsRow.addView(UiPrefs.spacer(activity, 6));
    toolsRow.addView(chromeBookmarksBtn);
    toolsScroller.addView(toolsRow);
    root.addView(toolsScroller);

    ScrollView scroll = new ScrollView(activity);
    LinearLayout listBox = new LinearLayout(activity);
    listBox.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(listBox);
    LinearLayout.LayoutParams scrollLp =
        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
    scroll.setMinimumHeight(UiPrefs.dp(activity, 200));
    root.addView(scroll, scrollLp);

    TextView attribution = new TextView(activity);
    attribution.setText("Quantanium \u2022 \u00a9 2026 Tamal Mitra \u2022 GPL-3.0-only");
    attribution.setTextColor(t.textSub);
    attribution.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    attribution.setGravity(Gravity.CENTER_HORIZONTAL);
    attribution.setPadding(0, UiPrefs.dp(activity, 10), 0, 0);
    root.addView(attribution);

    AlertDialog dialog = new AlertDialog.Builder(activity).setView(root).create();
    Window window = dialog.getWindow();
    if (window != null) {
      window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    }

    Runnable[] renderHolder = new Runnable[1];
    Runnable render =
        () -> {
          if (activity.isFinishing() || activity.isDestroyed()) {
            return;
          }
          listBox.removeAllViews();
          CharSequence rawFilter = searchInput.getText();
          String filter =
              rawFilter == null ? "" : rawFilter.toString().trim().toLowerCase(Locale.ROOT);
          List<BookmarkStore.Item> items = BookmarkStore.all(activity);
          int shown = 0;
          for (BookmarkStore.Item item : items) {
            if (!filter.isEmpty()
                && !item.title.toLowerCase(Locale.ROOT).contains(filter)
                && !item.url.toLowerCase(Locale.ROOT).contains(filter)) {
              continue;
            }
            shown++;
            listBox.addView(
                buildBookmarkRow(activity, core, t, item, dialog, renderHolder[0]));
          }
          if (shown == 0) {
            TextView empty = new TextView(activity);
            empty.setText(
                items.isEmpty()
                    ? "No bookmarks yet. Tap + Bookmark Page above while browsing."
                    : "No bookmarks match \"" + filter + "\".");
            empty.setTextColor(t.textSub);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            empty.setPadding(0, UiPrefs.dp(activity, 16), 0, UiPrefs.dp(activity, 16));
            listBox.addView(empty);
          }
        };
    renderHolder[0] = render;

    saveBtn.setOnClickListener(
        v -> {
          String url = core.navigation().currentUrl();
          if (url == null || url.trim().isEmpty()) {
            Toast.makeText(activity, "Open a webpage first to bookmark it", Toast.LENGTH_SHORT)
                .show();
            return;
          }
          boolean saved =
              BookmarkStore.toggle(activity, core.navigation().currentTitle(), url);
          saveBtn.setText(saved ? "\u2605 Saved" : "+ Bookmark Page");
          GradientDrawable bg = new GradientDrawable();
          bg.setColor(saved ? t.secondary : t.accent);
          bg.setCornerRadius(UiPrefs.dp(activity, 20));
          saveBtn.setBackground(bg);
          saveBtn.setTextColor(saved ? t.secondaryFg : t.accentFg);
          Toast.makeText(
                  activity,
                  saved ? "Bookmark saved" : "Bookmark removed",
                  Toast.LENGTH_SHORT)
              .show();
          render.run();
        });

    exportBtn.setOnClickListener(
        v -> {
          List<BookmarkStore.Item> items = BookmarkStore.all(activity);
          if (items.isEmpty()) {
            Toast.makeText(activity, "Add at least one bookmark to export", Toast.LENGTH_SHORT)
                .show();
            return;
          }
          if (activity instanceof FragmentActivity fa) {
            String filename = "quantanium-bookmarks-" + System.currentTimeMillis() + ".html";
            ExtensionFilePickerFragment.createDocument(
                fa,
                "text/html",
                filename,
                uri -> writeExport(activity, uri, BookmarkStore.toNetscapeHtml(activity)));
          } else {
            Toast.makeText(activity, "Open browser window to export", Toast.LENGTH_SHORT).show();
          }
        });

    chromeBookmarksBtn.setOnClickListener(
        v -> {
          core.tabs().openNew("chrome://bookmarks", false);
          dialog.dismiss();
        });

    searchInput.addTextChangedListener(
        new TextWatcher() {
          @Override
          public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

          @Override
          public void onTextChanged(CharSequence s, int start, int before, int count) {
            render.run();
          }

          @Override
          public void afterTextChanged(Editable s) {}
        });

    render.run();
    dialog.show();
  }

  private static void writeExport(
      @NonNull Activity activity, @NonNull Uri uri, @NonNull String html) {
    try (OutputStream out = activity.getContentResolver().openOutputStream(uri)) {
      if (out == null) {
        Toast.makeText(activity, "Could not write bookmarks file", Toast.LENGTH_SHORT).show();
        return;
      }
      out.write(html.getBytes(StandardCharsets.UTF_8));
      out.flush();
      Toast.makeText(activity, "Bookmarks exported as HTML", Toast.LENGTH_SHORT).show();
    } catch (Exception e) {
      Toast.makeText(activity, "Export failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
    }
  }

  private static LinearLayout buildBookmarkRow(
      @NonNull Activity activity,
      @NonNull QuantaniumCore core,
      @NonNull UiPrefs.Theme t,
      @NonNull BookmarkStore.Item item,
      @NonNull AlertDialog dialog,
      @NonNull Runnable onRefresh) {
    LinearLayout row = new LinearLayout(activity);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    int p = UiPrefs.dp(activity, 12);
    row.setPadding(p, p, p, p);
    LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.bottomMargin = UiPrefs.dp(activity, 8);
    row.setLayoutParams(lp);

    GradientDrawable bg = new GradientDrawable();
    bg.setColor(t.surface);
    bg.setCornerRadius(UiPrefs.dp(activity, 14));
    bg.setStroke(UiPrefs.dp(activity, 1), t.stroke);
    row.setBackground(bg);

    LinearLayout meta = new LinearLayout(activity);
    meta.setOrientation(LinearLayout.VERTICAL);
    meta.setMinimumHeight(UiPrefs.dp(activity, 48));
    meta.setGravity(Gravity.CENTER_VERTICAL);
    meta.setLayoutParams(
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    meta.setOnClickListener(
        v -> {
          core.navigation().loadUrl(item.url);
          dialog.dismiss();
        });

    TextView title = new TextView(activity);
    title.setText(item.title);
    title.setTextColor(t.textMain);
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
    title.setSingleLine(true);
    title.setEllipsize(TextUtils.TruncateAt.END);
    meta.addView(title);

    TextView url = new TextView(activity);
    url.setText(item.url);
    url.setTextColor(t.textSub);
    url.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    url.setSingleLine(true);
    url.setEllipsize(TextUtils.TruncateAt.END);
    meta.addView(url);
    row.addView(meta);

    Button newTabBtn = UiPrefs.makePill(activity, "+Tab", t.surfaceAlt, t.textMain, t.stroke);
    newTabBtn.setContentDescription("Open bookmark in new tab");
    newTabBtn.setOnClickListener(
        v -> {
          core.tabs().openNew(item.url, false);
          dialog.dismiss();
        });
    row.addView(UiPrefs.spacer(activity, 6));
    row.addView(newTabBtn);

    Button deleteBtn =
        UiPrefs.makePill(activity, "\u00d7", t.dangerBg, t.dangerFg, Color.TRANSPARENT);
    deleteBtn.setContentDescription("Delete bookmark " + item.title);
    deleteBtn.setOnClickListener(
        v -> {
          BookmarkStore.remove(activity, item.url);
          onRefresh.run();
        });
    row.addView(UiPrefs.spacer(activity, 6));
    row.addView(deleteBtn);
    return row;
  }
}
