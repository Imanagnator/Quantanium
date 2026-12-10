// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.ui;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

final class UiPrefs {
  static final String PREFS_FILE = "quantanium_ui_prefs";
  static final String KEY_THEME = "ui_theme";
  static final String KEY_SEARCH_ENGINE = "ui_search_engine";
  private static final String KEY_SPEED_DIAL = "ui_speed_dial";

  static final String THEME_DARK = "dark";
  static final String THEME_AMOLED = "amoled";
  static final String THEME_LIGHT = "light";

  static final String[] THEME_IDS = {THEME_DARK, THEME_AMOLED, THEME_LIGHT};
  static final String[] THEME_LABELS = {"Dark", "AMOLED", "Light"};

  static final String[] ENGINE_IDS = {
    "duckduckgo", "google", "brave", "startpage", "bing", "wikipedia", "github"
  };
  static final String[] ENGINE_LABELS = {
    "DuckDuckGo", "Google", "Brave", "Startpage", "Bing", "Wikipedia", "GitHub"
  };

  static final class Theme {
    final String id;
    final int dockBg;
    final int dialogBg;
    final int surface;
    final int surfaceAlt;
    final int stroke;
    final int accent;
    final int accentFg;
    final int secondary;
    final int secondaryFg;
    final int textMain;
    final int textSub;
    final int privateBg;
    final int privateFg;
    final int dangerBg;
    final int dangerFg;
    final int inputBg;

    Theme(
        String id,
        int dockBg,
        int dialogBg,
        int surface,
        int surfaceAlt,
        int stroke,
        int accent,
        int accentFg,
        int secondary,
        int secondaryFg,
        int textMain,
        int textSub,
        int privateBg,
        int privateFg,
        int dangerBg,
        int dangerFg,
        int inputBg) {
      this.id = id;
      this.dockBg = dockBg;
      this.dialogBg = dialogBg;
      this.surface = surface;
      this.surfaceAlt = surfaceAlt;
      this.stroke = stroke;
      this.accent = accent;
      this.accentFg = accentFg;
      this.secondary = secondary;
      this.secondaryFg = secondaryFg;
      this.textMain = textMain;
      this.textSub = textSub;
      this.privateBg = privateBg;
      this.privateFg = privateFg;
      this.dangerBg = dangerBg;
      this.dangerFg = dangerFg;
      this.inputBg = inputBg;
    }
  }

  static final class DialItem {
    final String title;
    final String url;

    DialItem(@NonNull String title, @NonNull String url) {
      this.title = title;
      this.url = url;
    }
  }

  private UiPrefs() {}

  static SharedPreferences prefs(@NonNull Context context) {
    return context.getApplicationContext().getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE);
  }

  static String getThemeId(@NonNull Context context) {
    String id = prefs(context).getString(KEY_THEME, THEME_DARK);
    if (THEME_AMOLED.equals(id) || THEME_LIGHT.equals(id)) {
      return id;
    }
    return THEME_DARK;
  }

  static void setThemeId(@NonNull Context context, @NonNull String themeId) {
    prefs(context).edit().putString(KEY_THEME, themeId).apply();
  }

  static Theme theme(@NonNull Context context) {
    String id = getThemeId(context);
    if (THEME_AMOLED.equals(id)) {
      return new Theme(
          THEME_AMOLED,
          Color.parseColor("#F2050608"),
          Color.parseColor("#050608"),
          Color.parseColor("#0E1016"),
          Color.parseColor("#181C26"),
          Color.parseColor("#242938"),
          Color.parseColor("#6C4DFF"),
          Color.parseColor("#FFFFFF"),
          Color.parseColor("#19C2D8"),
          Color.parseColor("#04151E"),
          Color.parseColor("#F5F7FF"),
          Color.parseColor("#9DA6BD"),
          Color.parseColor("#1E1336"),
          Color.parseColor("#DFC8FF"),
          Color.parseColor("#3B1722"),
          Color.parseColor("#FFB4C2"),
          Color.parseColor("#10131C"));
    }
    if (THEME_LIGHT.equals(id)) {
      return new Theme(
          THEME_LIGHT,
          Color.parseColor("#F5FFFFFF"),
          Color.parseColor("#F7F7FB"),
          Color.parseColor("#FFFFFF"),
          Color.parseColor("#ECECF4"),
          Color.parseColor("#D5D4E2"),
          Color.parseColor("#6C4DFF"),
          Color.parseColor("#FFFFFF"),
          Color.parseColor("#19C2D8"),
          Color.parseColor("#04151E"),
          Color.parseColor("#14151A"),
          Color.parseColor("#5F6370"),
          Color.parseColor("#EFEAFE"),
          Color.parseColor("#4B2FD4"),
          Color.parseColor("#FDECEF"),
          Color.parseColor("#C22742"),
          Color.parseColor("#FFFFFF"));
    }
    return new Theme(
        THEME_DARK,
        Color.parseColor("#EB0E1019"),
        Color.parseColor("#0E0F13"),
        Color.parseColor("#1A1C22"),
        Color.parseColor("#232630"),
        Color.parseColor("#2E3342"),
        Color.parseColor("#6C4DFF"),
        Color.parseColor("#FFFFFF"),
        Color.parseColor("#19C2D8"),
        Color.parseColor("#04151E"),
        Color.parseColor("#F2F3F7"),
        Color.parseColor("#A3A8B8"),
        Color.parseColor("#24193E"),
        Color.parseColor("#DFC8FF"),
        Color.parseColor("#3B1722"),
        Color.parseColor("#FFB4C2"),
        Color.parseColor("#161922"));
  }

  static String getSearchEngineId(@NonNull Context context) {
    String id = prefs(context).getString(KEY_SEARCH_ENGINE, "duckduckgo");
    for (String valid : ENGINE_IDS) {
      if (valid.equals(id)) {
        return id;
      }
    }
    return "duckduckgo";
  }

  static void setSearchEngineId(@NonNull Context context, @NonNull String engineId) {
    prefs(context).edit().putString(KEY_SEARCH_ENGINE, engineId).apply();
  }

  static String getSearchEngineLabel(@NonNull Context context) {
    String id = getSearchEngineId(context);
    for (int i = 0; i < ENGINE_IDS.length; i++) {
      if (ENGINE_IDS[i].equals(id)) {
        return ENGINE_LABELS[i];
      }
    }
    return "DuckDuckGo";
  }

  static String searchUrl(@NonNull String engineId, @NonNull String query) {
    String q;
    try {
      q = URLEncoder.encode(query, StandardCharsets.UTF_8.name());
    } catch (UnsupportedEncodingException e) {
      q = query;
    }
    switch (engineId) {
      case "google":
        return "https://www.google.com/search?q=" + q;
      case "brave":
        return "https://search.brave.com/search?q=" + q;
      case "startpage":
        return "https://www.startpage.com/sp/search?query=" + q;
      case "bing":
        return "https://www.bing.com/search?q=" + q;
      case "wikipedia":
        return "https://en.wikipedia.org/wiki/Special:Search?search=" + q;
      case "github":
        return "https://github.com/search?q=" + q;
      default:
        return "https://duckduckgo.com/?q=" + q;
    }
  }

  static String resolveInput(@NonNull Context context, @Nullable String input) {
    String trimmed = input == null ? "" : input.trim();
    if (trimmed.isEmpty()) {
      return "chrome://newtab";
    }
    if (trimmed.contains("://")
        || trimmed.startsWith("chrome:")
        || trimmed.startsWith("chrome-extension:")
        || trimmed.startsWith("about:")
        || trimmed.startsWith("data:")
        || trimmed.startsWith("javascript:")
        || trimmed.startsWith("file:")) {
      return trimmed;
    }
    if (!trimmed.contains(" ")
        && trimmed.contains(".")
        && !trimmed.startsWith(".")
        && !trimmed.endsWith(".")) {
      return "https://" + trimmed;
    }
    return searchUrl(getSearchEngineId(context), trimmed);
  }

  static List<DialItem> defaultDials() {
    List<DialItem> items = new ArrayList<>();
    items.add(new DialItem("Chrome Store", "https://chromewebstore.google.com/"));
    items.add(new DialItem("Opera Add-ons", "https://addons.opera.com/"));
    items.add(new DialItem("Edge Add-ons", "https://microsoftedge.microsoft.com/addons/"));
    items.add(new DialItem("DuckDuckGo", "https://duckduckgo.com/"));
    items.add(new DialItem("Wikipedia", "https://en.wikipedia.org/"));
    items.add(new DialItem("GitHub", "https://github.com/"));
    return items;
  }

  static synchronized List<DialItem> getSpeedDials(@NonNull Context context) {
    String raw = prefs(context).getString(KEY_SPEED_DIAL, null);
    if (raw == null) {
      List<DialItem> defaults = defaultDials();
      saveSpeedDials(context, defaults);
      return defaults;
    }
    List<DialItem> parsed = new ArrayList<>();
    try {
      JSONArray arr = new JSONArray(raw);
      for (int i = 0; i < arr.length(); i++) {
        JSONObject obj = arr.optJSONObject(i);
        if (obj == null) {
          continue;
        }
        String title = obj.optString("title", "").trim();
        String url = obj.optString("url", "").trim();
        if (!url.isEmpty()) {
          parsed.add(new DialItem(title.isEmpty() ? url : title, url));
        }
      }
    } catch (Exception ignored) {
      List<DialItem> defaults = defaultDials();
      saveSpeedDials(context, defaults);
      return defaults;
    }
    return parsed;
  }

  static synchronized void addSpeedDial(
      @NonNull Context context, @NonNull String title, @NonNull String url) {
    String normalized = resolveInput(context, url);
    List<DialItem> items = getSpeedDials(context);
    for (DialItem existing : items) {
      if (existing.url.equalsIgnoreCase(normalized)) {
        return;
      }
    }
    String cleanTitle = title.trim();
    if (cleanTitle.isEmpty()) {
      cleanTitle = normalized.replaceFirst("^https?://(www\\.)?", "");
    }
    items.add(new DialItem(cleanTitle, normalized));
    saveSpeedDials(context, items);
  }

  static synchronized void removeSpeedDial(@NonNull Context context, @NonNull String url) {
    List<DialItem> items = getSpeedDials(context);
    List<DialItem> out = new ArrayList<>();
    for (DialItem item : items) {
      if (!item.url.equals(url)) {
        out.add(item);
      }
    }
    saveSpeedDials(context, out);
  }

  static synchronized void resetSpeedDials(@NonNull Context context) {
    saveSpeedDials(context, defaultDials());
  }

  private static void saveSpeedDials(@NonNull Context context, @NonNull List<DialItem> items) {
    JSONArray arr = new JSONArray();
    for (DialItem item : items) {
      try {
        JSONObject obj = new JSONObject();
        obj.put("title", item.title);
        obj.put("url", item.url);
        arr.put(obj);
      } catch (Exception ignored) {
      }
    }
    prefs(context).edit().putString(KEY_SPEED_DIAL, arr.toString()).apply();
  }

  static Button makePill(
      @NonNull Activity activity,
      @NonNull String label,
      int bgColor,
      int fgColor,
      int strokeColor) {
    Button btn = new Button(activity);
    btn.setText(label);
    btn.setAllCaps(false);
    btn.setSingleLine(true);
    btn.setEllipsize(TextUtils.TruncateAt.END);
    btn.setTextColor(fgColor);
    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    int minH = dp(activity, 48);
    btn.setMinHeight(minH);
    btn.setMinimumHeight(minH);
    btn.setMinWidth(minH);
    btn.setMinimumWidth(minH);
    btn.setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6));
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(bgColor);
    bg.setCornerRadius(dp(activity, 20));
    if (strokeColor != Color.TRANSPARENT) {
      bg.setStroke(dp(activity, 1), strokeColor);
    }
    btn.setBackground(bg);
    return btn;
  }

  static View spacer(@NonNull Activity activity, int widthDp) {
    View v = new View(activity);
    v.setLayoutParams(new LinearLayout.LayoutParams(dp(activity, widthDp), 1));
    return v;
  }

  static int dp(@NonNull Activity activity, int value) {
    return (int)
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, activity.getResources().getDisplayMetrics());
  }
}
