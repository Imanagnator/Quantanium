// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.ui;

import android.content.Context;
import android.content.SharedPreferences;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

final class BookmarkStore {
  private static final String KEY_BOOKMARKS = "ui_bookmarks";

  static final class Item {
    final String title;
    final String url;
    final long timestamp;

    Item(@NonNull String title, @NonNull String url, long timestamp) {
      this.title = title;
      this.url = url;
      this.timestamp = timestamp;
    }
  }

  private BookmarkStore() {}

  static synchronized List<Item> all(@NonNull Context context) {
    String raw = UiPrefs.prefs(context).getString(KEY_BOOKMARKS, "[]");
    List<Item> out = new ArrayList<>();
    try {
      JSONArray arr = new JSONArray(raw);
      for (int i = 0; i < arr.length(); i++) {
        JSONObject obj = arr.optJSONObject(i);
        if (obj == null) {
          continue;
        }
        String url = obj.optString("url", "").trim();
        if (url.isEmpty()) {
          continue;
        }
        String title = obj.optString("title", "").trim();
        long ts = obj.optLong("ts", 0L);
        out.add(new Item(title.isEmpty() ? url : title, url, ts));
      }
    } catch (Exception ignored) {
    }
    return out;
  }

  static synchronized boolean contains(@NonNull Context context, @Nullable String url) {
    if (url == null || url.trim().isEmpty()) {
      return false;
    }
    String clean = url.trim();
    for (Item item : all(context)) {
      if (item.url.equals(clean)) {
        return true;
      }
    }
    return false;
  }

  static synchronized void add(
      @NonNull Context context, @Nullable String title, @Nullable String url) {
    if (url == null || url.trim().isEmpty()) {
      return;
    }
    String cleanUrl = url.trim();
    if (contains(context, cleanUrl)) {
      return;
    }
    String cleanTitle = title == null ? "" : title.trim();
    if (cleanTitle.isEmpty()) {
      cleanTitle = cleanUrl;
    }
    List<Item> items = all(context);
    items.add(0, new Item(cleanTitle, cleanUrl, System.currentTimeMillis()));
    save(context, items);
  }

  static synchronized void remove(@NonNull Context context, @Nullable String url) {
    if (url == null || url.trim().isEmpty()) {
      return;
    }
    String cleanUrl = url.trim();
    List<Item> items = all(context);
    Iterator<Item> it = items.iterator();
    while (it.hasNext()) {
      if (it.next().url.equals(cleanUrl)) {
        it.remove();
      }
    }
    save(context, items);
  }

  static synchronized boolean toggle(
      @NonNull Context context, @Nullable String title, @Nullable String url) {
    if (contains(context, url)) {
      remove(context, url);
      return false;
    }
    add(context, title, url);
    return true;
  }

  static String toNetscapeHtml(@NonNull Context context) {
    List<Item> items = all(context);
    SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
    StringBuilder sb = new StringBuilder();
    sb.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n");
    sb.append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n");
    sb.append("<TITLE>Quantanium Bookmarks</TITLE>\n");
    sb.append("<H1>Quantanium Bookmarks</H1>\n<DL><p>\n");
    for (Item item : items) {
      long ts = item.timestamp > 0 ? item.timestamp : System.currentTimeMillis();
      String safeUrl = item.url.replace("&", "&amp;").replace("\"", "%22");
      String safeTitle =
          item.title.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
      sb.append("<DT><A HREF=\"")
          .append(safeUrl)
          .append("\" ADD_DATE=\"")
          .append(ts / 1000L)
          .append("\" LAST_MODIFIED=\"")
          .append(iso.format(new Date(ts)))
          .append("\">")
          .append(safeTitle)
          .append("</A>\n");
    }
    sb.append("</DL><p>\n");
    return sb.toString();
  }

  private static void save(@NonNull Context context, @NonNull List<Item> items) {
    JSONArray arr = new JSONArray();
    for (Item item : items) {
      try {
        JSONObject obj = new JSONObject();
        obj.put("title", item.title);
        obj.put("url", item.url);
        obj.put("ts", item.timestamp);
        arr.put(obj);
      } catch (Exception ignored) {
      }
    }
    SharedPreferences.Editor editor = UiPrefs.prefs(context).edit();
    editor.putString(KEY_BOOKMARKS, arr.toString());
    editor.apply();
  }
}
