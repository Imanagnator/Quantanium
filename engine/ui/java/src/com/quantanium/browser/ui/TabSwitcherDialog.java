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
import android.view.View;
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
  private TabSwitcherDialog() {}

  static void show(@NonNull Activity activity, @NonNull QuantaniumCore core) {
    if (activity.isFinishing() || activity.isDestroyed()) {
      return;
    }

    int pad = dp(activity, 16);
    LinearLayout root = new LinearLayout(activity);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(pad, pad, pad, pad);
    GradientDrawable rootBg = new GradientDrawable();
    rootBg.setColor(Color.parseColor("#0B1023"));
    rootBg.setCornerRadius(dp(activity, 18));
    rootBg.setStroke(dp(activity, 1), Color.parseColor("#25345E"));
    root.setBackground(rootBg);

    LinearLayout header = new LinearLayout(activity);
    header.setOrientation(LinearLayout.HORIZONTAL);
    header.setGravity(Gravity.CENTER_VERTICAL);

    TextView title = new TextView(activity);
    title.setText("Tabs");
    title.setTextColor(Color.parseColor("#E8EEFF"));
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
    title.setSingleLine(true);
    title.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams titleLp =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    titleLp.rightMargin = dp(activity, 8);
    title.setLayoutParams(titleLp);
    header.addView(title);

    Button newTabBtn = pill(activity, "+ New Tab", "#00E5FF", "#061326");
    Button incogBtn = pill(activity, "+ Private", "#24193E", "#DFC8FF");
    header.addView(newTabBtn);
    header.addView(space(activity, 6));
    header.addView(incogBtn);
    root.addView(header);

    ScrollView scroll = new ScrollView(activity);
    LinearLayout listBox = new LinearLayout(activity);
    listBox.setOrientation(LinearLayout.VERTICAL);
    listBox.setPadding(0, dp(activity, 12), 0, 0);
    scroll.addView(listBox);
    LinearLayout.LayoutParams scrollLp =
        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
    scroll.setMinimumHeight(dp(activity, 200));
    root.addView(scroll, scrollLp);

    TextView attribution = new TextView(activity);
    attribution.setText("Quantanium \u2022 \u00a9 2026 Tamal Mitra \u2022 GPL-3.0-only");
    attribution.setTextColor(Color.parseColor("#7D8BAE"));
    attribution.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    attribution.setGravity(Gravity.CENTER_HORIZONTAL);
    attribution.setPadding(0, dp(activity, 10), 0, 0);
    root.addView(attribution);

    AlertDialog dialog = new AlertDialog.Builder(activity).setView(root).create();
    Window window = dialog.getWindow();
    if (window != null) {
      window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    }
    final AtomicBoolean closed = new AtomicBoolean(false);

    Runnable renderTabs =
        () -> {
          if (closed.get() || activity.isFinishing() || activity.isDestroyed()) {
            return;
          }
          listBox.removeAllViews();
          List<TabInfo> regular = core.tabs().list(false);
          List<TabInfo> incognito = core.tabs().list(true);
          if (regular.isEmpty() && incognito.isEmpty()) {
            TextView empty = new TextView(activity);
            empty.setText("No active tabs.");
            empty.setTextColor(Color.parseColor("#9BA8C7"));
            empty.setPadding(0, dp(activity, 16), 0, dp(activity, 16));
            listBox.addView(empty);
            return;
          }
          for (TabInfo tab : regular) {
            listBox.addView(buildTabCard(activity, core, tab, dialog));
          }
          for (TabInfo tab : incognito) {
            listBox.addView(buildTabCard(activity, core, tab, dialog));
          }
        };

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

  private static LinearLayout buildTabCard(
      @NonNull Activity activity,
      @NonNull QuantaniumCore core,
      @NonNull TabInfo tab,
      @NonNull AlertDialog dialog) {
    LinearLayout row = new LinearLayout(activity);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    int p = dp(activity, 12);
    row.setPadding(p, p, p, p);
    LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.bottomMargin = dp(activity, 8);
    row.setLayoutParams(lp);

    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor(tab.incognito ? "#1C1433" : "#131B36"));
    bg.setCornerRadius(dp(activity, 14));
    bg.setStroke(
        dp(activity, 1), Color.parseColor(tab.active ? "#00E5FF" : "#25345E"));
    row.setBackground(bg);

    LinearLayout meta = new LinearLayout(activity);
    meta.setOrientation(LinearLayout.VERTICAL);
    meta.setMinimumHeight(dp(activity, 48));
    meta.setGravity(Gravity.CENTER_VERTICAL);
    meta.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    meta.setOnClickListener(
        v -> {
          core.tabs().activate(tab.id);
          dialog.dismiss();
        });

    TextView title = new TextView(activity);
    String displayTitle =
        tab.title == null || tab.title.isEmpty() ? "New Tab" : tab.title;
    title.setText((tab.incognito ? "[Private] " : "") + displayTitle);
    title.setTextColor(Color.parseColor("#FFFFFF"));
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
    title.setSingleLine(true);
    title.setEllipsize(TextUtils.TruncateAt.END);
    meta.addView(title);

    TextView url = new TextView(activity);
    url.setText(tab.url == null ? "" : tab.url);
    url.setTextColor(Color.parseColor("#8CA1C8"));
    url.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    url.setSingleLine(true);
    url.setEllipsize(TextUtils.TruncateAt.END);
    meta.addView(url);
    row.addView(meta);

    Button closeBtn = pill(activity, "\u00d7", "#242D4B", "#DCE7FF");
    closeBtn.setContentDescription("Close tab " + displayTitle);
    closeBtn.setOnClickListener(v -> core.tabs().close(tab.id));
    row.addView(space(activity, 8));
    row.addView(closeBtn);
    return row;
  }

  private static Button pill(
      @NonNull Activity activity, @NonNull String label, String bgHex, String fgHex) {
    Button btn = new Button(activity);
    btn.setText(label);
    btn.setAllCaps(false);
    btn.setTextColor(Color.parseColor(fgHex));
    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
    btn.setMinHeight(dp(activity, 48));
    btn.setMinimumHeight(dp(activity, 48));
    btn.setMinWidth(dp(activity, 48));
    btn.setMinimumWidth(dp(activity, 48));
    btn.setPadding(dp(activity, 12), dp(activity, 6), dp(activity, 12), dp(activity, 6));
    GradientDrawable d = new GradientDrawable();
    d.setColor(Color.parseColor(bgHex));
    d.setCornerRadius(dp(activity, 16));
    btn.setBackground(d);
    return btn;
  }

  private static View space(@NonNull Activity activity, int widthDp) {
    View s = new View(activity);
    s.setLayoutParams(new LinearLayout.LayoutParams(dp(activity, widthDp), 1));
    return s;
  }

  private static int dp(@NonNull Activity activity, int value) {
    return (int)
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, activity.getResources().getDisplayMetrics());
  }
}
