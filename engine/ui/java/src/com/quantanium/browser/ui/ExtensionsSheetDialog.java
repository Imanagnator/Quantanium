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
    title.setText("Desktop Extensions");
    title.setTextColor(t.textMain);
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
    title.setSingleLine(true);
    title.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams titleLp =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    titleLp.rightMargin = UiPrefs.dp(activity, 8);
    title.setLayoutParams(titleLp);
    header.addView(title);

    Button installBtn =
        UiPrefs.makePill(
            activity, "+ Install CRX / ZIP", t.secondary, t.secondaryFg, Color.TRANSPARENT);
    header.addView(installBtn);
    root.addView(header);

    HorizontalScrollView storeScroller = new HorizontalScrollView(activity);
    storeScroller.setHorizontalScrollBarEnabled(false);
    LinearLayout storeRow = new LinearLayout(activity);
    storeRow.setOrientation(LinearLayout.HORIZONTAL);
    storeRow.setPadding(0, UiPrefs.dp(activity, 10), 0, UiPrefs.dp(activity, 10));
    Button cwsBtn = UiPrefs.makePill(activity, "Chrome Store", t.surfaceAlt, t.textMain, t.stroke);
    Button operaBtn =
        UiPrefs.makePill(activity, "Opera Add-ons", t.surfaceAlt, t.textMain, t.stroke);
    Button edgeBtn =
        UiPrefs.makePill(activity, "Edge Add-ons", t.surfaceAlt, t.textMain, t.stroke);
    storeRow.addView(cwsBtn);
    storeRow.addView(UiPrefs.spacer(activity, 6));
    storeRow.addView(operaBtn);
    storeRow.addView(UiPrefs.spacer(activity, 6));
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
    scroll.setMinimumHeight(UiPrefs.dp(activity, 200));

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
            empty.setTextColor(t.textSub);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            empty.setPadding(0, UiPrefs.dp(activity, 16), 0, UiPrefs.dp(activity, 16));
            listBox.addView(empty);
            return;
          }
          for (ExtensionInfo ext : items) {
            listBox.addView(buildExtensionCard(activity, core, t, ext, dialog));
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
      @NonNull UiPrefs.Theme t,
      @NonNull ExtensionInfo ext,
      @NonNull AlertDialog dialog) {
    LinearLayout card = new LinearLayout(activity);
    card.setOrientation(LinearLayout.VERTICAL);
    int p = UiPrefs.dp(activity, 12);
    card.setPadding(p, p, p, p);
    LinearLayout.LayoutParams lp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    lp.bottomMargin = UiPrefs.dp(activity, 8);
    card.setLayoutParams(lp);

    GradientDrawable bg = new GradientDrawable();
    bg.setColor(t.surface);
    bg.setCornerRadius(UiPrefs.dp(activity, 14));
    bg.setStroke(UiPrefs.dp(activity, 1), t.stroke);
    card.setBackground(bg);

    LinearLayout top = new LinearLayout(activity);
    top.setOrientation(LinearLayout.HORIZONTAL);
    top.setGravity(Gravity.CENTER_VERTICAL);

    LinearLayout info = new LinearLayout(activity);
    info.setOrientation(LinearLayout.VERTICAL);
    info.setMinimumHeight(UiPrefs.dp(activity, 48));
    info.setGravity(Gravity.CENTER_VERTICAL);
    info.setLayoutParams(
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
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
    name.setTextColor(t.textMain);
    name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
    info.addView(name);

    TextView ver = new TextView(activity);
    ver.setText(
        ext.enabled
            ? ("v" + ext.version + " \u2022 Tap to open popup / action")
            : ("v" + ext.version + " \u2022 Disabled"));
    ver.setTextColor(t.textSub);
    ver.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    info.addView(ver);
    top.addView(info);

    SwitchCompat toggle = new SwitchCompat(activity);
    toggle.setChecked(ext.enabled);
    toggle.setMinimumWidth(UiPrefs.dp(activity, 48));
    toggle.setMinimumHeight(UiPrefs.dp(activity, 48));
    toggle.setContentDescription("Toggle " + ext.name);
    toggle.setOnCheckedChangeListener(
        (btn, checked) -> core.extensions().setEnabled(ext.id, checked));
    top.addView(toggle);
    card.addView(top);

    HorizontalScrollView actionsScroller = new HorizontalScrollView(activity);
    actionsScroller.setHorizontalScrollBarEnabled(false);
    LinearLayout actions = new LinearLayout(activity);
    actions.setOrientation(LinearLayout.HORIZONTAL);
    actions.setPadding(0, UiPrefs.dp(activity, 8), 0, 0);

    Button pinBtn =
        UiPrefs.makePill(
            activity,
            ext.pinned ? "Unpin" : "Pin",
            ext.pinned ? t.secondary : t.surfaceAlt,
            ext.pinned ? t.secondaryFg : t.textMain,
            ext.pinned ? Color.TRANSPARENT : t.stroke);
    pinBtn.setOnClickListener(v -> core.extensions().setPinned(ext.id, !ext.pinned));
    actions.addView(pinBtn);
    actions.addView(UiPrefs.spacer(activity, 6));

    Button incogBtn =
        UiPrefs.makePill(
            activity,
            ext.incognitoAllowed ? "Incognito: ON" : "Incognito: OFF",
            t.surfaceAlt,
            t.textMain,
            t.stroke);
    incogBtn.setOnClickListener(
        v -> core.extensions().setAllowedInIncognito(ext.id, !ext.incognitoAllowed));
    actions.addView(incogBtn);

    if (ext.hasOptions) {
      actions.addView(UiPrefs.spacer(activity, 6));
      Button optsBtn =
          UiPrefs.makePill(activity, "Options", t.surfaceAlt, t.textMain, t.stroke);
      optsBtn.setOnClickListener(
          v -> {
            core.extensions().openOptions(ext.id);
            dialog.dismiss();
          });
      actions.addView(optsBtn);
    }

    actions.addView(UiPrefs.spacer(activity, 6));
    Button removeBtn =
        UiPrefs.makePill(activity, "Remove", t.dangerBg, t.dangerFg, Color.TRANSPARENT);
    removeBtn.setOnClickListener(v -> core.extensions().remove(ext.id));
    actions.addView(removeBtn);

    actionsScroller.addView(actions);
    card.addView(actionsScroller);
    return card;
  }
}
