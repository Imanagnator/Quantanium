// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import com.quantanium.browser.api.QuantaniumCore;
import java.util.List;

final class QuickJumpDialog {
  private QuickJumpDialog() {}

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

    LinearLayout topRow = new LinearLayout(activity);
    topRow.setOrientation(LinearLayout.HORIZONTAL);
    topRow.setGravity(Gravity.CENTER_VERTICAL);

    TextView heading = new TextView(activity);
    heading.setText("Speed Dial & Search");
    heading.setTextColor(t.textMain);
    heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
    heading.setSingleLine(true);
    heading.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams headingLp =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    headingLp.rightMargin = UiPrefs.dp(activity, 8);
    heading.setLayoutParams(headingLp);
    topRow.addView(heading);

    Button engineChip =
        UiPrefs.makePill(
            activity,
            UiPrefs.getSearchEngineLabel(activity),
            t.surfaceAlt,
            t.secondary,
            t.stroke);
    engineChip.setContentDescription("Cycle search engine");
    topRow.addView(engineChip);
    root.addView(topRow);

    String currentUrl = core.navigation().currentUrl();
    EditText urlInput = new EditText(activity);
    urlInput.setText(currentUrl);
    urlInput.setSelectAllOnFocus(true);
    urlInput.setSingleLine(true);
    urlInput.setMinHeight(UiPrefs.dp(activity, 48));
    urlInput.setMinimumHeight(UiPrefs.dp(activity, 48));
    urlInput.setHint("Search " + UiPrefs.getSearchEngineLabel(activity) + " or enter URL");
    urlInput.setTextColor(t.textMain);
    urlInput.setHintTextColor(t.textSub);
    urlInput.setImeOptions(EditorInfo.IME_ACTION_GO);
    int inputPad = UiPrefs.dp(activity, 12);
    urlInput.setPadding(inputPad, inputPad, inputPad, inputPad);
    GradientDrawable inputBg = new GradientDrawable();
    inputBg.setColor(t.inputBg);
    inputBg.setCornerRadius(UiPrefs.dp(activity, 14));
    inputBg.setStroke(UiPrefs.dp(activity, 1), t.secondary);
    urlInput.setBackground(inputBg);
    LinearLayout.LayoutParams inputLp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    inputLp.topMargin = UiPrefs.dp(activity, 12);
    inputLp.bottomMargin = UiPrefs.dp(activity, 10);
    root.addView(urlInput, inputLp);

    AlertDialog dialog = new AlertDialog.Builder(activity).setView(root).create();
    Window window = dialog.getWindow();
    if (window != null) {
      window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    }

    engineChip.setOnClickListener(
        v -> {
          String cur = UiPrefs.getSearchEngineId(activity);
          int nextIdx = 0;
          for (int i = 0; i < UiPrefs.ENGINE_IDS.length; i++) {
            if (UiPrefs.ENGINE_IDS[i].equals(cur)) {
              nextIdx = (i + 1) % UiPrefs.ENGINE_IDS.length;
              break;
            }
          }
          UiPrefs.setSearchEngineId(activity, UiPrefs.ENGINE_IDS[nextIdx]);
          String label = UiPrefs.ENGINE_LABELS[nextIdx];
          engineChip.setText(label);
          urlInput.setHint("Search " + label + " or enter URL");
        });

    Runnable submit =
        () -> {
          CharSequence raw = urlInput.getText();
          String resolved =
              UiPrefs.resolveInput(activity, raw == null ? "" : raw.toString());
          core.navigation().loadUrl(resolved);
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

    Button goBtn = UiPrefs.makePill(activity, "Go", t.secondary, t.secondaryFg, Color.TRANSPARENT);
    navActions.addView(goBtn);

    String clipText = readClipboardText(activity);
    if (clipText != null && !clipText.isEmpty()) {
      navActions.addView(UiPrefs.spacer(activity, 6));
      Button pasteGoBtn =
          UiPrefs.makePill(activity, "Paste & Go", t.accent, t.accentFg, Color.TRANSPARENT);
      pasteGoBtn.setOnClickListener(
          v -> {
            core.navigation().loadUrl(UiPrefs.resolveInput(activity, clipText));
            dialog.dismiss();
          });
      navActions.addView(pasteGoBtn);
    }

    navActions.addView(UiPrefs.spacer(activity, 6));
    Button reloadBtn = UiPrefs.makePill(activity, "Reload", t.surfaceAlt, t.textMain, t.stroke);
    navActions.addView(reloadBtn);

    navActions.addView(UiPrefs.spacer(activity, 6));
    Button newTabBtn = UiPrefs.makePill(activity, "+ Tab", t.surfaceAlt, t.textMain, t.stroke);
    navActions.addView(newTabBtn);

    navActions.addView(UiPrefs.spacer(activity, 6));
    Button incogBtn =
        UiPrefs.makePill(activity, "+ Private", t.privateBg, t.privateFg, Color.TRANSPARENT);
    navActions.addView(incogBtn);

    boolean bookmarked = BookmarkStore.contains(activity, currentUrl);
    navActions.addView(UiPrefs.spacer(activity, 6));
    Button bookmarkBtn =
        UiPrefs.makePill(
            activity,
            bookmarked ? "\u2605 Saved" : "\u2606 Save",
            t.surfaceAlt,
            bookmarked ? t.secondary : t.textMain,
            t.stroke);
    navActions.addView(bookmarkBtn);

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
    bookmarkBtn.setOnClickListener(
        v -> {
          if (currentUrl == null || currentUrl.trim().isEmpty()) {
            Toast.makeText(activity, "Open a webpage first to save", Toast.LENGTH_SHORT).show();
            return;
          }
          boolean saved =
              BookmarkStore.toggle(activity, core.navigation().currentTitle(), currentUrl);
          bookmarkBtn.setText(saved ? "\u2605 Saved" : "\u2606 Save");
          bookmarkBtn.setTextColor(saved ? t.secondary : t.textMain);
          Toast.makeText(
                  activity,
                  saved ? "Bookmark saved" : "Bookmark removed",
                  Toast.LENGTH_SHORT)
              .show();
        });

    navScroller.addView(navActions);
    root.addView(navScroller);

    LinearLayout dialHeader = new LinearLayout(activity);
    dialHeader.setOrientation(LinearLayout.HORIZONTAL);
    dialHeader.setGravity(Gravity.CENTER_VERTICAL);
    dialHeader.setPadding(0, UiPrefs.dp(activity, 12), 0, UiPrefs.dp(activity, 6));

    TextView dialsLabel = new TextView(activity);
    dialsLabel.setText("Speed Dial (long-press tile to remove)");
    dialsLabel.setTextColor(t.textSub);
    dialsLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
    dialsLabel.setLayoutParams(
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    dialHeader.addView(dialsLabel);

    Button addDialBtn = UiPrefs.makePill(activity, "+ Add Dial", t.surfaceAlt, t.textMain, t.stroke);
    dialHeader.addView(addDialBtn);
    root.addView(dialHeader);

    ScrollView dialScroll = new ScrollView(activity);
    LinearLayout dialGrid = new LinearLayout(activity);
    dialGrid.setOrientation(LinearLayout.VERTICAL);
    dialScroll.addView(dialGrid);
    LinearLayout.LayoutParams dialScrollLp =
        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
    dialScroll.setMinimumHeight(UiPrefs.dp(activity, 110));
    root.addView(dialScroll, dialScrollLp);

    Runnable[] renderDialsHolder = new Runnable[1];
    Runnable renderDials =
        () -> {
          if (activity.isFinishing() || activity.isDestroyed()) {
            return;
          }
          dialGrid.removeAllViews();
          List<UiPrefs.DialItem> dials = UiPrefs.getSpeedDials(activity);
          if (dials.isEmpty()) {
            Button resetBtn =
                UiPrefs.makePill(
                    activity, "Restore Default Dials", t.surfaceAlt, t.textMain, t.stroke);
            resetBtn.setOnClickListener(
                v -> {
                  UiPrefs.resetSpeedDials(activity);
                  renderDialsHolder[0].run();
                });
            dialGrid.addView(resetBtn);
            return;
          }
          LinearLayout currentRow = null;
          for (int i = 0; i < dials.size(); i++) {
            if (i % 3 == 0) {
              currentRow = new LinearLayout(activity);
              currentRow.setOrientation(LinearLayout.HORIZONTAL);
              if (i > 0) {
                currentRow.setPadding(0, UiPrefs.dp(activity, 8), 0, 0);
              }
              dialGrid.addView(currentRow);
            }
            UiPrefs.DialItem item = dials.get(i);
            Button b = UiPrefs.makePill(activity, item.title, t.surface, t.textMain, t.stroke);
            LinearLayout.LayoutParams blp =
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i % 3 != 0) {
              blp.leftMargin = UiPrefs.dp(activity, 6);
            }
            b.setLayoutParams(blp);
            b.setOnClickListener(
                v -> {
                  core.navigation().loadUrl(item.url);
                  dialog.dismiss();
                });
            b.setOnLongClickListener(
                v -> {
                  confirmRemoveDial(activity, item, renderDialsHolder[0]);
                  return true;
                });
            if (currentRow != null) {
              currentRow.addView(b);
            }
          }
        };
    renderDialsHolder[0] = renderDials;

    addDialBtn.setOnClickListener(
        v -> showAddDialDialog(activity, t, currentUrl, core.navigation().currentTitle(), renderDials));

    TextView attribution = new TextView(activity);
    attribution.setText("Quantanium \u2022 \u00a9 2026 Tamal Mitra \u2022 GPL-3.0-only");
    attribution.setTextColor(t.textSub);
    attribution.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
    attribution.setGravity(Gravity.CENTER_HORIZONTAL);
    attribution.setPadding(0, UiPrefs.dp(activity, 12), 0, 0);
    root.addView(attribution);

    renderDials.run();
    dialog.show();
  }

  private static void showAddDialDialog(
      @NonNull Activity activity,
      @NonNull UiPrefs.Theme t,
      @Nullable String currentUrl,
      @Nullable String currentTitle,
      @NonNull Runnable onSaved) {
    if (activity.isFinishing() || activity.isDestroyed()) {
      return;
    }
    int pad = UiPrefs.dp(activity, 16);
    LinearLayout box = new LinearLayout(activity);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(pad, pad, pad, pad);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(t.dialogBg);
    bg.setCornerRadius(UiPrefs.dp(activity, 16));
    bg.setStroke(UiPrefs.dp(activity, 1), t.stroke);
    box.setBackground(bg);

    TextView heading = new TextView(activity);
    heading.setText("Add Speed Dial Tile");
    heading.setTextColor(t.textMain);
    heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
    box.addView(heading);

    EditText titleInput = styledField(activity, t, "Title (e.g. GitHub)", currentTitle);
    LinearLayout.LayoutParams tLp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    tLp.topMargin = UiPrefs.dp(activity, 10);
    box.addView(titleInput, tLp);

    EditText urlInput = styledField(activity, t, "URL (e.g. https://github.com)", currentUrl);
    LinearLayout.LayoutParams uLp =
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    uLp.topMargin = UiPrefs.dp(activity, 8);
    uLp.bottomMargin = UiPrefs.dp(activity, 12);
    box.addView(urlInput, uLp);

    LinearLayout btns = new LinearLayout(activity);
    btns.setOrientation(LinearLayout.HORIZONTAL);
    btns.setGravity(Gravity.END);
    Button cancel = UiPrefs.makePill(activity, "Cancel", t.surfaceAlt, t.textMain, t.stroke);
    Button save = UiPrefs.makePill(activity, "Save Tile", t.accent, t.accentFg, Color.TRANSPARENT);
    btns.addView(cancel);
    btns.addView(UiPrefs.spacer(activity, 8));
    btns.addView(save);
    box.addView(btns);

    AlertDialog addDlg = new AlertDialog.Builder(activity).setView(box).create();
    Window w = addDlg.getWindow();
    if (w != null) {
      w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
    }
    cancel.setOnClickListener(v -> addDlg.dismiss());
    save.setOnClickListener(
        v -> {
          String rawUrl = urlInput.getText() == null ? "" : urlInput.getText().toString().trim();
          String rawTitle =
              titleInput.getText() == null ? "" : titleInput.getText().toString().trim();
          if (rawUrl.isEmpty()) {
            Toast.makeText(activity, "Enter a URL for this Speed Dial", Toast.LENGTH_SHORT).show();
            return;
          }
          UiPrefs.addSpeedDial(activity, rawTitle, rawUrl);
          onSaved.run();
          addDlg.dismiss();
        });
    addDlg.show();
  }

  private static void confirmRemoveDial(
      @NonNull Activity activity, @NonNull UiPrefs.DialItem item, @NonNull Runnable onRemoved) {
    if (activity.isFinishing() || activity.isDestroyed()) {
      return;
    }
    new AlertDialog.Builder(activity)
        .setTitle("Remove Speed Dial")
        .setMessage("Remove \"" + item.title + "\" from Speed Dial?")
        .setPositiveButton(
            "Remove",
            (d, which) -> {
              UiPrefs.removeSpeedDial(activity, item.url);
              onRemoved.run();
            })
        .setNegativeButton("Cancel", null)
        .show();
  }

  private static EditText styledField(
      @NonNull Activity activity,
      @NonNull UiPrefs.Theme t,
      @NonNull String hint,
      @Nullable String prefill) {
    EditText et = new EditText(activity);
    if (prefill != null && !prefill.trim().isEmpty()) {
      et.setText(prefill.trim());
    }
    et.setSingleLine(true);
    et.setMinHeight(UiPrefs.dp(activity, 48));
    et.setMinimumHeight(UiPrefs.dp(activity, 48));
    et.setHint(hint);
    et.setTextColor(t.textMain);
    et.setHintTextColor(t.textSub);
    int pad = UiPrefs.dp(activity, 12);
    et.setPadding(pad, pad, pad, pad);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(t.inputBg);
    bg.setCornerRadius(UiPrefs.dp(activity, 12));
    bg.setStroke(UiPrefs.dp(activity, 1), t.stroke);
    et.setBackground(bg);
    return et;
  }

  private static @Nullable String readClipboardText(@NonNull Activity activity) {
    try {
      ClipboardManager cm =
          (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
      if (cm == null || !cm.hasPrimaryClip()) {
        return null;
      }
      ClipData clip = cm.getPrimaryClip();
      if (clip == null || clip.getItemCount() == 0) {
        return null;
      }
      CharSequence seq = clip.getItemAt(0).coerceToText(activity);
      if (seq == null) {
        return null;
      }
      String text = seq.toString().trim();
      return text.isEmpty() ? null : text;
    } catch (Exception ignored) {
      return null;
    }
  }
}
