// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import com.quantanium.browser.api.QuantaniumCore;
import com.quantanium.browser.api.Subscription;
import com.quantanium.browser.api.TabInfo;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

final class TabSwitcherDialog {
  private static final int FILTER_ALL = 0;
  private static final int FILTER_REGULAR = 1;
  private static final int FILTER_PRIVATE = 2;

  private TabSwitcherDialog() {}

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

    TextView title = new TextView(activity);
    title.setText("Tabs");
    title.setTextColor(t.textMain);
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
    title.setSingleLine(true);
    title.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams titleLp =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    titleLp.rightMargin = UiPrefs.dp(activity, 8);
    title.setLayoutParams(titleLp);
    header.addView(title);

    Button newTabBtn =
        UiPrefs.makePill(activity, "+ New Tab", t.secondary, t.secondaryFg, Color.TRANSPARENT);
    Button incogBtn =
        UiPrefs.makePill(activity, "+ Private", t.privateBg, t.privateFg, Color.TRANSPARENT);
    header.addView(newTabBtn);
    header.addView(UiPrefs.spacer(activity, 6));
    header.addView(incogBtn);
    root.addView(header);

    // Segmented Regular / Private Filter Bar
    LinearLayout filterRow = new LinearLayout(activity);
    filterRow.setOrientation(LinearLayout.HORIZONTAL);
    filterRow.setPadding(0, UiPrefs.dp(activity, 10), 0, UiPrefs.dp(activity, 6));
    Button allPill = UiPrefs.makePill(activity, "All", t.accent, t.accentFg, Color.TRANSPARENT);
    Button regPill = UiPrefs.makePill(activity, "Regular", t.surface, t.textMain, t.stroke);
    Button privPill = UiPrefs.makePill(activity, "Private", t.surface, t.textMain, t.stroke);
    LinearLayout.LayoutParams allLp =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    LinearLayout.LayoutParams regLp =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    regLp.leftMargin = UiPrefs.dp(activity, 6);
    LinearLayout.LayoutParams privLp =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    privLp.leftMargin = UiPrefs.dp(activity, 6);
    allPill.setLayoutParams(allLp);
    regPill.setLayoutParams(regLp);
    privPill.setLayoutParams(privLp);
    filterRow.addView(allPill);
    filterRow.addView(regPill);
    filterRow.addView(privPill);
    root.addView(filterRow);

    ScrollView scroll = new ScrollView(activity);
    LinearLayout listBox = new LinearLayout(activity);
    listBox.setOrientation(LinearLayout.VERTICAL);
    listBox.setPadding(0, UiPrefs.dp(activity, 6), 0, 0);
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
    final AtomicBoolean closed = new AtomicBoolean(false);
    final int[] filterHolder = {FILTER_ALL};

    Runnable renderTabs =
        () -> {
          if (closed.get() || activity.isFinishing() || activity.isDestroyed()) {
            return;
          }
          List<TabInfo> regular = core.tabs().list(false);
          List<TabInfo> incognito = core.tabs().list(true);
          int total = regular.size() + incognito.size();
          allPill.setText("All (" + total + ")");
          regPill.setText("Regular (" + regular.size() + ")");
          privPill.setText("Private (" + incognito.size() + ")");

          styleFilterPill(activity, allPill, filterHolder[0] == FILTER_ALL, false, t);
          styleFilterPill(activity, regPill, filterHolder[0] == FILTER_REGULAR, false, t);
          styleFilterPill(activity, privPill, filterHolder[0] == FILTER_PRIVATE, true, t);

          listBox.removeAllViews();
          int shown = 0;
          if (filterHolder[0] != FILTER_PRIVATE) {
            for (TabInfo tab : regular) {
              listBox.addView(buildTabCard(activity, core, t, tab, dialog));
              shown++;
            }
          }
          if (filterHolder[0] != FILTER_REGULAR) {
            for (TabInfo tab : incognito) {
              listBox.addView(buildTabCard(activity, core, t, tab, dialog));
              shown++;
            }
          }
          if (shown == 0) {
            TextView empty = new TextView(activity);
            empty.setText(
                filterHolder[0] == FILTER_PRIVATE
                    ? "No private tabs open. Tap + Private to start one."
                    : "No active tabs in this view.");
            empty.setTextColor(t.textSub);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            empty.setPadding(0, UiPrefs.dp(activity, 16), 0, UiPrefs.dp(activity, 16));
            listBox.addView(empty);
          }
        };

    allPill.setOnClickListener(
        v -> {
          filterHolder[0] = FILTER_ALL;
          renderTabs.run();
        });
    regPill.setOnClickListener(
        v -> {
          filterHolder[0] = FILTER_REGULAR;
          renderTabs.run();
        });
    privPill.setOnClickListener(
        v -> {
          filterHolder[0] = FILTER_PRIVATE;
          renderTabs.run();
        });

    Subscription sub = core.tabs().observe(renderTabs);
    dialog.setOnDismissListener(
        d -> {
          closed.set(true);
          sub.dispose();
        });

    newTabBtn.setOnClickListener(
        v -> {
          core.tabs().openNew("chrome://newtab", false);
          dialog.dismiss();
        });
    incogBtn.setOnClickListener(
        v -> {
          core.tabs().openNew("chrome://newtab", true);
          dialog.dismiss();
        });

    renderTabs.run();
    dialog.show();
  }

  private static void styleFilterPill(
      @NonNull Activity activity,
      @NonNull Button pill,
      boolean selected,
      boolean isPrivatePill,
      @NonNull UiPrefs.Theme t) {
    GradientDrawable d = new GradientDrawable();
    if (selected) {
      d.setColor(isPrivatePill ? t.privateBg : t.accent);
      pill.setTextColor(isPrivatePill ? t.privateFg : t.accentFg);
    } else {
      d.setColor(t.surface);
      d.setStroke(UiPrefs.dp(activity, 1), t.stroke);
      pill.setTextColor(t.textMain);
    }
    d.setCornerRadius(UiPrefs.dp(activity, 18));
    pill.setBackground(d);
  }

  private static LinearLayout buildTabCard(
      @NonNull Activity activity,
      @NonNull QuantaniumCore core,
      @NonNull UiPrefs.Theme t,
      @NonNull TabInfo tab,
      @NonNull AlertDialog dialog) {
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
    bg.setColor(tab.incognito ? t.privateBg : t.surface);
    bg.setCornerRadius(UiPrefs.dp(activity, 14));
    bg.setStroke(
        UiPrefs.dp(activity, tab.active ? 2 : 1),
        tab.active ? t.secondary : t.stroke);
    row.setBackground(bg);

    LinearLayout meta = new LinearLayout(activity);
    meta.setOrientation(LinearLayout.VERTICAL);
    meta.setMinimumHeight(UiPrefs.dp(activity, 48));
    meta.setGravity(Gravity.CENTER_VERTICAL);
    meta.setLayoutParams(
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    meta.setOnClickListener(
        v -> {
          core.tabs().activate(tab.id);
          dialog.dismiss();
        });

    TextView title = new TextView(activity);
    String displayTitle =
        tab.title == null || tab.title.isEmpty() ? "New Tab" : tab.title;
    String prefix = tab.incognito ? "[Private] " : (tab.active ? "[Active] " : "");
    title.setText(prefix + displayTitle);
    title.setTextColor(tab.incognito ? t.privateFg : t.textMain);
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
    title.setSingleLine(true);
    title.setEllipsize(TextUtils.TruncateAt.END);
    meta.addView(title);

    TextView url = new TextView(activity);
    url.setText(tab.url == null ? "" : tab.url);
    url.setTextColor(t.textSub);
    url.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    url.setSingleLine(true);
    url.setEllipsize(TextUtils.TruncateAt.END);
    meta.addView(url);
    row.addView(meta);

    Button closeBtn =
        UiPrefs.makePill(activity, "\u00d7", t.surfaceAlt, t.textMain, t.stroke);
    closeBtn.setContentDescription("Close tab " + displayTitle);
    closeBtn.setOnClickListener(v -> core.tabs().close(tab.id));
    row.addView(UiPrefs.spacer(activity, 8));
    row.addView(closeBtn);
    return row;
  }
}
