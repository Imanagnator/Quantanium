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
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import androidx.fragment.app.FragmentActivity;
import com.quantanium.browser.api.ExtensionInfo;
import com.quantanium.browser.api.ExtensionsApi;
import com.quantanium.browser.api.QuantaniumCore;
import com.quantanium.browser.api.Subscription;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

final class ExtensionsSheetDialog {
  private ExtensionsSheetDialog() {}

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
    title.setText("Desktop Extensions");
    title.setTextColor(Color.parseColor("#E8EEFF"));
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
    title.setSingleLine(true);
    title.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams titleLp =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    titleLp.rightMargin = dp(activity, 8);
    title.setLayoutParams(titleLp);
    header.addView(title);

    Button installBtn = makePillButton(activity, "+ Install CRX / ZIP", "#00E5FF", "#061326");
    header.addView(installBtn);
    root.addView(header);

    HorizontalScrollView storeScroller = new HorizontalScrollView(activity);
    storeScroller.setHorizontalScrollBarEnabled(false);
    LinearLayout storeRow = new LinearLayout(activity);
    storeRow.setOrientation(LinearLayout.HORIZONTAL);
    storeRow.setPadding(0, dp(activity, 10), 0, dp(activity, 10));
    Button cwsBtn = makePillButton(activity, "Chrome Store", "#182346", "#CFE2FF");
    Button operaBtn = makePillButton(activity, "Opera Add-ons", "#182346", "#CFE2FF");
    Button edgeBtn = makePillButton(activity, "Edge Add-ons", "#182346", "#CFE2FF");
    storeRow.addView(cwsBtn);
    storeRow.addView(spacer(activity, 6));
    storeRow.addView(operaBtn);
    storeRow.addView(spacer(activity, 6));
    storeRow.addView(edgeBtn);
    storeScroller.addView(storeRow);
    root.addView(storeScroller);

    ScrollView scroll = new ScrollView(activity);
    LinearLayout listBox = new LinearLayout(activity);
    listBox.setOrientation(LinearLayout.VERTICAL);
    scroll.addView(listBox);
    LinearLayout.LayoutParams scrollLp =
        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
    root.addView(scroll, scrollLp);
    scroll.setMinimumHeight(dp(activity, 200));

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

    Runnable renderList =
        () -> {
          if (closed.get() || activity.isFinishing() || activity.isDestroyed()) {
            return;
          }
          listBox.removeAllViews();
          List<ExtensionInfo> items = core.extensions().list();
          if (items.isEmpty()) {
            TextView empty = new TextView(activity);
            empty.setText(
                "No desktop extensions installed yet.\nOpen Chrome Web Store, Opera Add-ons, or tap + Install CRX / ZIP.");
            empty.setTextColor(Color.parseColor("#9BA8C7"));
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            empty.setPadding(0, dp(activity, 16), 0, dp(activity, 16));
            listBox.addView(empty);
            return;
          }
          for (ExtensionInfo ext : items) {
            listBox.addView(buildExtensionCard(activity, core, ext, dialog));
          }
        };

    Subscription sub = core.extensions().observe(renderList);
    dialog.setOnDismissListener(
        d -> {
          closed.set(true);
          sub.dispose();
        });

    cwsBtn.setOnClickListener(
        v -> {
          core.tabs().openNew("https://chromewebstore.google.com/", false);
          dialog.dismiss();
        });
    operaBtn.setOnClickListener(
        v -> {
          core.tabs().openNew("https://addons.opera.com/", false);
          dialog.dismiss();
        });
    edgeBtn.setOnClickListener(
        v -> {
          core.tabs().openNew("https://microsoftedge.microsoft.com/addons/", false);
          dialog.dismiss();
        });

    installBtn.setOnClickListener(
        v -> {
          if (activity.isFinishing() || activity.isDestroyed()) {
            return;
          }
          if (activity instanceof FragmentActivity fa) {
            ExtensionFilePickerFragment.pickPackage(
                fa,
                file ->
                    core.extensions()
                        .install(
                            activity,
                            file,
                            code -> {
                              // Delete staged temp file once install completes or fails.
                              //noinspection ResultOfMethodCallIgnored
                              file.delete();
                              if (activity.isFinishing() || activity.isDestroyed()) {
                                return;
                              }
                              String msg =
                                  code == ExtensionsApi.RESULT_INSTALLED
                                      ? "Extension installed"
                                      : (code == ExtensionsApi.RESULT_CANCELED
                                          ? "Extension install canceled"
                                          : "Extension install failed");
                              Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show();
                            }));
          } else {
            Toast.makeText(activity, "Open browser window to install", Toast.LENGTH_SHORT).show();
          }
        });

    renderList.run();
    dialog.show();
  }

  private static LinearLayout buildExtensionCard(
      @NonNull Activity activity,
      @NonNull QuantaniumCore core,
      @NonNull ExtensionInfo ext,
      @NonNull AlertDialog dialog) {
    LinearLayout card = new LinearLayout(activity);
    card.setOrientation(LinearLayout.VERTICAL);
    int p = dp(activity, 12);
    card.setPadding(p, p, p, p);
    LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.bottomMargin = dp(activity, 8);
    card.setLayoutParams(lp);

    GradientDrawable bg = new GradientDrawable();
    bg.setColor(Color.parseColor("#131B36"));
    bg.setCornerRadius(dp(activity, 14));
    bg.setStroke(dp(activity, 1), Color.parseColor("#25345E"));
    card.setBackground(bg);

    LinearLayout top = new LinearLayout(activity);
    top.setOrientation(LinearLayout.HORIZONTAL);
    top.setGravity(Gravity.CENTER_VERTICAL);

    LinearLayout info = new LinearLayout(activity);
    info.setOrientation(LinearLayout.VERTICAL);
    info.setMinimumHeight(dp(activity, 48));
    info.setGravity(Gravity.CENTER_VERTICAL);
    info.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    info.setOnClickListener(
        v -> {
          if (!ext.enabled) {
            Toast.makeText(activity, "Enable extension first to open popup", Toast.LENGTH_SHORT)
                .show();
            return;
          }
          if (core.extensions().openPopup(activity, ext.id)) {
            dialog.dismiss();
          } else {
            Toast.makeText(
                    activity, "This extension has no popup or toolbar action", Toast.LENGTH_SHORT)
                .show();
          }
        });

    TextView name = new TextView(activity);
    name.setText(ext.name);
    name.setTextColor(Color.parseColor("#FFFFFF"));
    name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
    info.addView(name);

    TextView ver = new TextView(activity);
    ver.setText(
        ext.enabled
            ? ("v" + ext.version + " \u2022 Tap to open popup / action")
            : ("v" + ext.version + " \u2022 Disabled"));
    ver.setTextColor(Color.parseColor("#8CA1C8"));
    ver.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    info.addView(ver);
    top.addView(info);

    SwitchCompat toggle = new SwitchCompat(activity);
    toggle.setChecked(ext.enabled);
    toggle.setMinimumWidth(dp(activity, 48));
    toggle.setMinimumHeight(dp(activity, 48));
    toggle.setContentDescription("Toggle " + ext.name);
    toggle.setOnCheckedChangeListener((btn, checked) -> core.extensions().setEnabled(ext.id, checked));
    top.addView(toggle);
    card.addView(top);

    HorizontalScrollView actionsScroller = new HorizontalScrollView(activity);
    actionsScroller.setHorizontalScrollBarEnabled(false);
    LinearLayout actions = new LinearLayout(activity);
    actions.setOrientation(LinearLayout.HORIZONTAL);
    actions.setPadding(0, dp(activity, 8), 0, 0);

    Button pinBtn =
        makePillButton(
            activity,
            ext.pinned ? "Unpin" : "Pin",
            ext.pinned ? "#00E5FF" : "#1C2950",
            ext.pinned ? "#061326" : "#DCE7FF");
    pinBtn.setOnClickListener(v -> core.extensions().setPinned(ext.id, !ext.pinned));
    actions.addView(pinBtn);
    actions.addView(spacer(activity, 6));

    Button incogBtn =
        makePillButton(
            activity,
            ext.incognitoAllowed ? "Incognito: ON" : "Incognito: OFF",
            "#1C2950",
            "#DCE7FF");
    incogBtn.setOnClickListener(
        v -> core.extensions().setAllowedInIncognito(ext.id, !ext.incognitoAllowed));
    actions.addView(incogBtn);

    if (ext.hasOptions) {
      actions.addView(spacer(activity, 6));
      Button optsBtn = makePillButton(activity, "Options", "#1C2950", "#DCE7FF");
      optsBtn.setOnClickListener(
          v -> {
            core.extensions().openOptions(ext.id);
            dialog.dismiss();
          });
      actions.addView(optsBtn);
    }

    actions.addView(spacer(activity, 6));
    Button removeBtn = makePillButton(activity, "Remove", "#3B1722", "#FFB4C2");
    removeBtn.setOnClickListener(v -> core.extensions().remove(ext.id));
    actions.addView(removeBtn);

    actionsScroller.addView(actions);
    card.addView(actionsScroller);
    return card;
  }

  private static Button makePillButton(
      @NonNull Activity activity, @NonNull String label, String bgHex, String fgHex) {
    Button btn = new Button(activity);
    btn.setText(label);
    btn.setAllCaps(false);
    btn.setTextColor(Color.parseColor(fgHex));
    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    btn.setMinHeight(dp(activity, 48));
    btn.setMinimumHeight(dp(activity, 48));
    btn.setMinWidth(dp(activity, 48));
    btn.setMinimumWidth(dp(activity, 48));
    int h = dp(activity, 12);
    int v = dp(activity, 6);
    btn.setPadding(h, v, h, v);
    GradientDrawable d = new GradientDrawable();
    d.setColor(Color.parseColor(bgHex));
    d.setCornerRadius(dp(activity, 20));
    btn.setBackground(d);
    return btn;
  }

  private static View spacer(@NonNull Activity activity, int widthDp) {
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
