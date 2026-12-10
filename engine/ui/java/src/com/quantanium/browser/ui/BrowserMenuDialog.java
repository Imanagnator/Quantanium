// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import com.quantanium.browser.api.QuantaniumCore;

final class BrowserMenuDialog {
  private BrowserMenuDialog() {}

  static void show(
      @NonNull Activity activity,
      @NonNull QuantaniumCore core,
      @Nullable Runnable onThemeChanged) {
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

    TextView badge = new TextView(activity);
    badge.setText("Q");
    badge.setTextColor(t.accentFg);
    badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
    badge.setGravity(Gravity.CENTER);
    int badgeSize = UiPrefs.dp(activity, 34);
    LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(badgeSize, badgeSize);
    badgeLp.rightMargin = UiPrefs.dp(activity, 10);
    badge.setLayoutParams(badgeLp);
    GradientDrawable badgeBg = new GradientDrawable();
    badgeBg.setColor(t.accent);
    badgeBg.setCornerRadius(UiPrefs.dp(activity, 17));
    badge.setBackground(badgeBg);
    header.addView(badge);

    LinearLayout titleCol = new LinearLayout(activity);
    titleCol.setOrientation(LinearLayout.VERTICAL);
    titleCol.setLayoutParams(
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    TextView heading = new TextView(activity);
    heading.setText("Quantanium Hub");
    heading.setTextColor(t.textMain);
    heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
    titleCol.addView(heading);

    String currentUrl = core.navigation().currentUrl();
    String currentTitle = core.navigation().currentTitle();
    TextView securitySub = new TextView(activity);
    securitySub.setText(describePageStatus(currentUrl));
    securitySub.setTextColor(t.textSub);
    securitySub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    securitySub.setSingleLine(true);
    securitySub.setEllipsize(TextUtils.TruncateAt.END);
    titleCol.addView(securitySub);
    header.addView(titleCol);
    root.addView(header);

    ScrollView bodyScroll = new ScrollView(activity);
    LinearLayout body = new LinearLayout(activity);
    body.setOrientation(LinearLayout.VERTICAL);
    body.setPadding(0, UiPrefs.dp(activity, 12), 0, 0);
    bodyScroll.addView(body);
    LinearLayout.LayoutParams scrollLp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    root.addView(bodyScroll, scrollLp);

    AlertDialog dialog = new AlertDialog.Builder(activity).setView(root).create();
    Window window = dialog.getWindow();
    if (window != null) {
      window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    }

    // Row 1: Quick Page Actions
    LinearLayout quickRow1 = new LinearLayout(activity);
    quickRow1.setOrientation(LinearLayout.HORIZONTAL);
    boolean isBookmarked = BookmarkStore.contains(activity, currentUrl);
    Button bookmarkBtn =
        UiPrefs.makePill(
            activity,
            isBookmarked ? "\u2605 Bookmarked" : "\u2606 Bookmark",
            isBookmarked ? t.secondary : t.surfaceAlt,
            isBookmarked ? t.secondaryFg : t.textMain,
            isBookmarked ? Color.TRANSPARENT : t.stroke);
    Button shareBtn = UiPrefs.makePill(activity, "Share Page", t.surfaceAlt, t.textMain, t.stroke);
    Button reloadBtn = UiPrefs.makePill(activity, "Reload", t.surfaceAlt, t.textMain, t.stroke);
    addEqualRow(activity, quickRow1, bookmarkBtn, shareBtn, reloadBtn);
    body.addView(quickRow1);

    // Row 2: Private & Extensions
    LinearLayout quickRow2 = new LinearLayout(activity);
    quickRow2.setOrientation(LinearLayout.HORIZONTAL);
    quickRow2.setPadding(0, UiPrefs.dp(activity, 8), 0, 0);
    Button privateBtn =
        UiPrefs.makePill(activity, "+ Private Tab", t.privateBg, t.privateFg, Color.TRANSPARENT);
    Button extBtn =
        UiPrefs.makePill(activity, "Extensions", t.accent, t.accentFg, Color.TRANSPARENT);
    addEqualRow(activity, quickRow2, privateBtn, extBtn);
    body.addView(quickRow2);

    // Chromium Native Screens
    TextView libraryLabel = sectionLabel(activity, t, "Browser Tools");
    body.addView(libraryLabel);

    LinearLayout libRow1 = new LinearLayout(activity);
    libRow1.setOrientation(LinearLayout.HORIZONTAL);
    Button savedBookmarksBtn =
        UiPrefs.makePill(activity, "Bookmarks", t.surface, t.textMain, t.stroke);
    Button historyBtn = UiPrefs.makePill(activity, "History", t.surface, t.textMain, t.stroke);
    addEqualRow(activity, libRow1, savedBookmarksBtn, historyBtn);
    body.addView(libRow1);

    LinearLayout libRow2 = new LinearLayout(activity);
    libRow2.setOrientation(LinearLayout.HORIZONTAL);
    libRow2.setPadding(0, UiPrefs.dp(activity, 8), 0, 0);
    Button downloadsBtn = UiPrefs.makePill(activity, "Downloads", t.surface, t.textMain, t.stroke);
    Button settingsBtn =
        UiPrefs.makePill(activity, "Chrome Settings", t.surface, t.textMain, t.stroke);
    addEqualRow(activity, libRow2, downloadsBtn, settingsBtn);
    body.addView(libRow2);

    // Appearance Theme Switcher
    body.addView(sectionLabel(activity, t, "Opera Dock & Dialog Theme"));
    LinearLayout themeRow = new LinearLayout(activity);
    themeRow.setOrientation(LinearLayout.HORIZONTAL);
    Button[] themeBtns = new Button[UiPrefs.THEME_IDS.length];
    for (int i = 0; i < UiPrefs.THEME_IDS.length; i++) {
      String id = UiPrefs.THEME_IDS[i];
      String label = UiPrefs.THEME_LABELS[i];
      boolean selected = id.equals(t.id);
      themeBtns[i] =
          UiPrefs.makePill(
              activity,
              label,
              selected ? t.accent : t.surface,
              selected ? t.accentFg : t.textMain,
              selected ? Color.TRANSPARENT : t.stroke);
      themeBtns[i].setOnClickListener(
          v -> {
            UiPrefs.setThemeId(activity, id);
            if (onThemeChanged != null) {
              onThemeChanged.run();
            }
            dialog.dismiss();
            show(activity, core, onThemeChanged);
          });
    }
    addEqualRow(activity, themeRow, themeBtns);
    body.addView(themeRow);

    // Default Search Engine Switcher
    body.addView(sectionLabel(activity, t, "Default Search Engine"));
    HorizontalScrollView engScroll = new HorizontalScrollView(activity);
    engScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout engRow = new LinearLayout(activity);
    engRow.setOrientation(LinearLayout.HORIZONTAL);
    String activeEngine = UiPrefs.getSearchEngineId(activity);
    for (int i = 0; i < UiPrefs.ENGINE_IDS.length; i++) {
      String id = UiPrefs.ENGINE_IDS[i];
      String label = UiPrefs.ENGINE_LABELS[i];
      boolean selected = id.equals(activeEngine);
      Button eb =
          UiPrefs.makePill(
              activity,
              label,
              selected ? t.secondary : t.surface,
              selected ? t.secondaryFg : t.textMain,
              selected ? Color.TRANSPARENT : t.stroke);
      eb.setOnClickListener(
          v -> {
            UiPrefs.setSearchEngineId(activity, id);
            Toast.makeText(activity, "Search engine: " + label, Toast.LENGTH_SHORT).show();
            dialog.dismiss();
            show(activity, core, onThemeChanged);
          });
      engRow.addView(eb);
      if (i + 1 < UiPrefs.ENGINE_IDS.length) {
        engRow.addView(UiPrefs.spacer(activity, 6));
      }
    }
    engScroll.addView(engRow);
    body.addView(engScroll);

    TextView attribution = new TextView(activity);
    attribution.setText("Quantanium \u2022 \u00a9 2026 Tamal Mitra \u2022 GPL-3.0-only");
    attribution.setTextColor(t.textSub);
    attribution.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    attribution.setGravity(Gravity.CENTER_HORIZONTAL);
    attribution.setPadding(0, UiPrefs.dp(activity, 14), 0, 0);
    body.addView(attribution);

    bookmarkBtn.setOnClickListener(
        v -> {
          if (currentUrl == null || currentUrl.trim().isEmpty()) {
            Toast.makeText(activity, "Open a webpage first", Toast.LENGTH_SHORT).show();
            return;
          }
          boolean saved = BookmarkStore.toggle(activity, currentTitle, currentUrl);
          Toast.makeText(
                  activity,
                  saved ? "Bookmark saved" : "Bookmark removed",
                  Toast.LENGTH_SHORT)
              .show();
          dialog.dismiss();
          show(activity, core, onThemeChanged);
        });

    shareBtn.setOnClickListener(
        v -> {
          if (currentUrl == null || currentUrl.trim().isEmpty()) {
            Toast.makeText(activity, "Nothing to share on this tab", Toast.LENGTH_SHORT).show();
            return;
          }
          Intent share = new Intent(Intent.ACTION_SEND);
          share.setType("text/plain");
          if (currentTitle != null && !currentTitle.trim().isEmpty()) {
            share.putExtra(Intent.EXTRA_SUBJECT, currentTitle.trim());
          }
          share.putExtra(Intent.EXTRA_TEXT, currentUrl.trim());
          activity.startActivity(Intent.createChooser(share, "Share link"));
          dialog.dismiss();
        });

    reloadBtn.setOnClickListener(
        v -> {
          core.navigation().reload();
          dialog.dismiss();
        });

    privateBtn.setOnClickListener(
        v -> {
          core.tabs().openNew("chrome://newtab", true);
          dialog.dismiss();
        });

    extBtn.setOnClickListener(
        v -> {
          dialog.dismiss();
          ExtensionsSheetDialog.show(activity, core);
        });

    savedBookmarksBtn.setOnClickListener(
        v -> {
          dialog.dismiss();
          BookmarksDialog.show(activity, core);
        });

    historyBtn.setOnClickListener(
        v -> {
          core.tabs().openNew("chrome://history", false);
          dialog.dismiss();
        });

    downloadsBtn.setOnClickListener(
        v -> {
          core.tabs().openNew("chrome://downloads", false);
          dialog.dismiss();
        });

    settingsBtn.setOnClickListener(
        v -> {
          core.tabs().openNew("chrome://settings", false);
          dialog.dismiss();
        });

    dialog.show();
  }

  private static String describePageStatus(@Nullable String url) {
    if (url == null || url.trim().isEmpty()) {
      return "Chromium 159 \u2022 Ready";
    }
    try {
      Uri u = Uri.parse(url.trim());
      String scheme = u.getScheme();
      String host = u.getHost();
      if ("https".equalsIgnoreCase(scheme) && host != null) {
        return "HTTPS Verified \u2022 " + host;
      }
      if ("http".equalsIgnoreCase(scheme) && host != null) {
        return "HTTP (Unencrypted) \u2022 " + host;
      }
      if (scheme != null) {
        return scheme.toUpperCase(java.util.Locale.ROOT) + " \u2022 " + url;
      }
    } catch (Exception ignored) {
    }
    return url;
  }

  private static TextView sectionLabel(
      @NonNull Activity activity, @NonNull UiPrefs.Theme t, @NonNull String label) {
    TextView tv = new TextView(activity);
    tv.setText(label);
    tv.setTextColor(t.textSub);
    tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    tv.setPadding(0, UiPrefs.dp(activity, 14), 0, UiPrefs.dp(activity, 6));
    return tv;
  }

  private static void addEqualRow(
      @NonNull Activity activity, @NonNull LinearLayout row, @NonNull Button... buttons) {
    for (int i = 0; i < buttons.length; i++) {
      Button b = buttons[i];
      LinearLayout.LayoutParams lp =
          new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
      if (i > 0) {
        lp.leftMargin = UiPrefs.dp(activity, 6);
      }
      b.setLayoutParams(lp);
      row.addView(b);
    }
  }
}
