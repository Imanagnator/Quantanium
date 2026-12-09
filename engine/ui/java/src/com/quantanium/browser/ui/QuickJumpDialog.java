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
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import com.quantanium.browser.api.QuantaniumCore;

final class QuickJumpDialog {
  private QuickJumpDialog() {}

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

    TextView heading = new TextView(activity);
    heading.setText("Quantanium Speed Dial");
    heading.setTextColor(Color.parseColor("#E8EEFF"));
    heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
    root.addView(heading);

    EditText urlInput = new EditText(activity);
    urlInput.setText(core.navigation().currentUrl());
    urlInput.setSelectAllOnFocus(true);
    urlInput.setSingleLine(true);
    urlInput.setMinHeight(dp(activity, 48));
    urlInput.setMinimumHeight(dp(activity, 48));
    urlInput.setHint("Search or enter URL");
    urlInput.setTextColor(Color.parseColor("#FFFFFF"));
    urlInput.setHintTextColor(Color.parseColor("#7D8BAE"));
    urlInput.setImeOptions(EditorInfo.IME_ACTION_GO);
    int inputPad = dp(activity, 12);
    urlInput.setPadding(inputPad, inputPad, inputPad, inputPad);
    GradientDrawable inputBg = new GradientDrawable();
    inputBg.setColor(Color.parseColor("#141E3C"));
    inputBg.setCornerRadius(dp(activity, 14));
    inputBg.setStroke(dp(activity, 1), Color.parseColor("#00E5FF"));
    urlInput.setBackground(inputBg);
    LinearLayout.LayoutParams inputLp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    inputLp.topMargin = dp(activity, 12);
    inputLp.bottomMargin = dp(activity, 12);
    root.addView(urlInput, inputLp);

    AlertDialog dialog = new AlertDialog.Builder(activity).setView(root).create();
    Window window = dialog.getWindow();
    if (window != null) {
      window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    }

    Runnable submit =
        () -> {
          CharSequence raw = urlInput.getText();
          core.navigation().loadUrl(raw == null ? "" : raw.toString());
          dialog.dismiss();
        };

    urlInput.setOnEditorActionListener(
        (v, actionId, event) -> {
          if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
            submit.run();
            return true;
          }
          return false;
        });

    HorizontalScrollView navScroller = new HorizontalScrollView(activity);
    navScroller.setHorizontalScrollBarEnabled(false);
    LinearLayout navActions = new LinearLayout(activity);
    navActions.setOrientation(LinearLayout.HORIZONTAL);
    navActions.setGravity(Gravity.CENTER_VERTICAL);
    Button goBtn = pill(activity, "Go", "#00E5FF", "#061326");
    Button reloadBtn = pill(activity, "Reload", "#182346", "#CFE2FF");
    Button newTabBtn = pill(activity, "+ Tab", "#182346", "#CFE2FF");
    Button incogBtn = pill(activity, "+ Private", "#24193E", "#DFC8FF");
    goBtn.setOnClickListener(v -> submit.run());
    reloadBtn.setOnClickListener(
        v -> {
          core.navigation().reload();
          dialog.dismiss();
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
    navActions.addView(goBtn);
    navActions.addView(space(activity, 6));
    navActions.addView(reloadBtn);
    navActions.addView(space(activity, 6));
    navActions.addView(newTabBtn);
    navActions.addView(space(activity, 6));
    navActions.addView(incogBtn);
    navScroller.addView(navActions);
    root.addView(navScroller);

    TextView dialsLabel = new TextView(activity);
    dialsLabel.setText("Quick Speed Dial");
    dialsLabel.setTextColor(Color.parseColor("#9BA8C7"));
    dialsLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
    dialsLabel.setPadding(0, dp(activity, 14), 0, dp(activity, 8));
    root.addView(dialsLabel);

    String[][] dials = {
      {"Chrome Store", "https://chromewebstore.google.com/"},
      {"Opera Add-ons", "https://addons.opera.com/"},
      {"Edge Add-ons", "https://microsoftedge.microsoft.com/addons/"},
      {"DuckDuckGo", "https://duckduckgo.com/"},
      {"Wikipedia", "https://en.wikipedia.org/"},
      {"GitHub", "https://github.com/"},
    };

    LinearLayout row1 = new LinearLayout(activity);
    row1.setOrientation(LinearLayout.HORIZONTAL);
    LinearLayout row2 = new LinearLayout(activity);
    row2.setOrientation(LinearLayout.HORIZONTAL);
    row2.setPadding(0, dp(activity, 8), 0, 0);

    for (int i = 0; i < dials.length; i++) {
      String label = dials[i][0];
      String url = dials[i][1];
      Button b = pill(activity, label, "#131B36", "#E8EEFF");
      b.setSingleLine(true);
      b.setEllipsize(TextUtils.TruncateAt.END);
      LinearLayout.LayoutParams blp =
          new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
      if (i % 3 != 0) blp.leftMargin = dp(activity, 6);
      b.setLayoutParams(blp);
      b.setOnClickListener(
          v -> {
            core.navigation().loadUrl(url);
            dialog.dismiss();
          });
      if (i < 3) {
        row1.addView(b);
      } else {
        row2.addView(b);
      }
    }
    root.addView(row1);
    root.addView(row2);

    TextView attribution = new TextView(activity);
    attribution.setText("Quantanium \u2022 \u00a9 2026 Tamal Mitra \u2022 GPL-3.0-only");
    attribution.setTextColor(Color.parseColor("#7D8BAE"));
    attribution.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    attribution.setGravity(Gravity.CENTER_HORIZONTAL);
    attribution.setPadding(0, dp(activity, 12), 0, 0);
    root.addView(attribution);

    dialog.show();
  }

  private static Button pill(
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
    btn.setPadding(dp(activity, 10), dp(activity, 6), dp(activity, 10), dp(activity, 6));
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
