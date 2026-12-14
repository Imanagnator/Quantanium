// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge.readaloud;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.browser.app.ChromeActivity;
import org.chromium.chrome.browser.tabmodel.TabModelSelector;
import org.chromium.chrome.R;

import java.util.List;

/**
 * The Quantanium hub: the panel that opens when the Quantanium logo button on
 * the bottom bar is tapped. It carries the browser's own special functions —
 * Read Aloud with the Microsoft voices, voice downloads, the extension
 * installer and the About panel — while Chromium's own three-dot menu keeps
 * serving the stock Chromium settings.
 *
 * <p>The panel is built entirely from code with Chromium's own widgets and
 * colors, so it follows the browser theme without any new resources.
 */
@NullMarked
public final class QuantaniumHub {
  private QuantaniumHub() {}

  /** Opens the hub for the given browser activity. */
  public static void show(Activity rawActivity) {
    if (!(rawActivity instanceof ChromeActivity activity)) {
      return;
    }
    if (activity.isFinishing() || activity.isDestroyed()) {
      return;
    }
    QuantaniumVoiceStore.get(activity).ensureFirstSetup();

    LinearLayout panel = new LinearLayout(activity);
    panel.setOrientation(LinearLayout.VERTICAL);
    int pad = dp(activity, 16);
    panel.setPadding(pad, dp(activity, 8), pad, pad);

    panel.addView(buildHeader(activity));

    panel.addView(buildRow(activity, R.string.menu_listen_to_this_page, R.drawable.ic_play_circle,
        () -> buildReadAloudRow(activity)));

    panel.addView(buildRow(activity, R.string.menu_translate, R.drawable.ic_translate,
        () -> {
          // Hands the page to Chromium's own translate flow (restored keyless
          // pipeline) through the same menu path the three-dot item uses.
          var tab = activity.getActivityTab();
          if (tab != null) {
            org.chromium.chrome.browser.translate.TranslateBridge.translateTabWhenReady(tab);
          }
        }));

    panel.addView(buildRow(activity, R.string.extensions_menu_install_package, R.drawable.chrome_extension,
        () -> {
          com.quantanium.browser.api.QuantaniumHooks.promptInstallExtensionPackage(activity);
        }));

    panel.addView(buildRow(activity, R.string.menu_manage_extensions, 0,
        () -> {
          var tab = activity.getActivityTab();
          org.chromium.chrome.browser.tabmodel.TabModelSelector selector =
              activity.getTabModelSelectorSupplier().get();
          if (tab != null && selector != null) {
            selector.openNewTab(
                new org.chromium.content_public.browser.LoadUrlParams(
                    org.chromium.components.embedder_support.util.UrlConstants.CHROME_EXTENSIONS_URL),
                org.chromium.chrome.browser.tab.TabLaunchType.FROM_CHROME_UI,
                tab.isIncognitoBranded() ? null : tab,
                /* incognito= */ false);
          }
        }));

    panel.addView(
        buildRow(
            activity,
            R.string.menu_settings,
            0,
            () -> {
              org.chromium.chrome.browser.tabmodel.TabModelSelector selector =
                  activity.getTabModelSelectorSupplier().get();
              var tab = activity.getActivityTab();
              if (selector != null) {
                selector.openNewTab(
                    new org.chromium.content_public.browser.LoadUrlParams(
                        org.chromium.components.embedder_support.util.UrlConstants
                            .CHROME_SETTINGS_URL),
                    org.chromium.chrome.browser.tab.TabLaunchType.FROM_CHROME_UI,
                    tab != null && tab.isIncognitoBranded() ? null : tab,
                    /* incognito= */ false);
              }
            }));

    panel.addView(buildRow(activity, R.string.quantanium_about_title, 0,
        () -> showAbout(activity)));

    ScrollView scroller = new ScrollView(activity);
    scroller.addView(panel);

    new AlertDialog.Builder(activity)
        .setView(scroller)
        .setTitle("Quantanium")
        .setPositiveButton(android.R.string.ok, null)
        .show();
  }

  private static View buildHeader(ChromeActivity activity) {
    LinearLayout header = new LinearLayout(activity);
    header.setOrientation(LinearLayout.HORIZONTAL);
    header.setGravity(Gravity.CENTER_VERTICAL);
    int pad = dp(activity, 8);
    header.setPadding(pad, pad, pad, pad);

    android.widget.ImageView logo = new android.widget.ImageView(activity);
    logo.setImageResource(R.drawable.chrome_logo_24dp);
    header.addView(
        logo,
        new LinearLayout.LayoutParams(dp(activity, 28), dp(activity, 28)));

    TextView title = new TextView(activity);
    title.setText("Quantanium");
    title.setTypeface(Typeface.DEFAULT_BOLD);
    title.setTextSize(18);
    int spacing = dp(activity, 12);
    header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

    TextView version = new TextView(activity);
    version.setText(versionName(activity));
    version.setAlpha(0.7f);
    header.addView(version, new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    header.setPadding(spacing, spacing, spacing, spacing);
    return header;
  }

  /**
   * The Read Aloud row is dynamic: it shows start/stop depending on the
   * current session state, so it is rebuilt when the hub is opened.
   */
  private static void buildReadAloudRow(ChromeActivity activity) {
    if (QuantaniumReadAloud.isRunning()) {
      showReadAloudControls(activity);
    } else {
      var tab = activity.getActivityTab();
      if (tab == null) {
        Toast.makeText(activity, "Open a page to listen to it", Toast.LENGTH_SHORT).show();
        return;
      }
      if (!QuantaniumReadAloud.startForTab(activity, tab)) {
        Toast.makeText(activity, "Could not start Read Aloud", Toast.LENGTH_SHORT).show();
      }
    }
  }

  private static void showReadAloudControls(ChromeActivity activity) {
    QuantaniumReadAloudSession session = QuantaniumReadAloudSession.get();
    CharSequence[] options = {
      session.getState() == QuantaniumReadAloudSession.State.PLAYING
          ? "Pause reading"
          : "Resume reading",
      "Next part",
      "Previous part",
      "Change voice",
      "Stop reading",
    };
    new AlertDialog.Builder(activity)
        .setTitle("Read aloud")
        .setItems(
            options,
            (dialog, which) -> {
              switch (which) {
                case 0 -> QuantaniumReadAloud.toggle(activity);
                case 1 -> session.skipForward();
                case 2 -> session.skipBackward();
                case 3 -> showVoicePicker(activity);
                case 4 -> QuantaniumReadAloud.stop(activity);
                default -> {}
              }
            })
        .show();
  }

  /** Radio list of the registered voices with a download-more entry. */
  private static void showVoicePicker(ChromeActivity activity) {
    QuantaniumVoiceStore store = QuantaniumVoiceStore.get(activity);
    List<QuantaniumVoiceStore.StoredVoice> voices = store.getVoices();
    String selected = store.getSelectedVoice();
    CharSequence[] labels = new CharSequence[voices.size()];
    int checked = 0;
    for (int i = 0; i < voices.size(); i++) {
      labels[i] = voices.get(i).label();
      if (voices.get(i).shortName.equals(selected)) {
        checked = i;
      }
    }
    new AlertDialog.Builder(activity)
        .setTitle("Voice")
        .setSingleChoiceItems(
            labels,
            checked,
            (dialog, which) -> {
              store.selectVoice(voices.get(which).shortName);
              dialog.dismiss();
              Toast.makeText(activity, "Voice set to " + voices.get(which).label(),
                  Toast.LENGTH_SHORT).show();
            })
        .setPositiveButton("More voices…", (dialog, which) -> showVoiceDownload(activity))
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  /** Downloads voices from the live Microsoft catalog into the store. */
  private static void showVoiceDownload(ChromeActivity activity) {
    Toast.makeText(activity, "Fetching voice catalog…", Toast.LENGTH_SHORT).show();
    new QuantaniumEdgeTtsClient()
        .fetchVoices(
            new QuantaniumEdgeTtsClient.VoiceListListener() {
              @Override
              public void onVoices(List<QuantaniumEdgeTtsClient.VoiceInfo> voices) {
                if (activity.isFinishing() || activity.isDestroyed()) {
                  return;
                }
                CharSequence[] labels = new CharSequence[voices.size()];
                for (int i = 0; i < voices.size(); i++) {
                  labels[i] = voices.get(i).friendlyName;
                }
                QuantaniumVoiceStore store = QuantaniumVoiceStore.get(activity);
                new AlertDialog.Builder(activity)
                    .setTitle("Download voices")
                    .setItems(
                        labels,
                        (dialog, which) -> {
                          store.addVoice(voices.get(which));
                          Toast.makeText(
                                  activity,
                                  "Added " + voices.get(which).friendlyName,
                                  Toast.LENGTH_SHORT)
                              .show();
                          showVoicePicker(activity);
                        })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
              }

              @Override
              public void onError(@Nullable String message) {
                if (activity.isFinishing() || activity.isDestroyed()) {
                  return;
                }
                Toast.makeText(activity, "Voice catalog failed: " + message,
                    Toast.LENGTH_LONG).show();
              }
            });
  }

  private static void showAbout(ChromeActivity activity) {
    String message =
        "Quantanium — a browser built on Chromium.\n\n"
            + "Version " + versionName(activity) + "\n\n"
            + "Read Aloud voices are Microsoft Edge neural voices served by "
            + "Microsoft's free read-aloud service. Page translation uses "
            + "Google Translate. Chromium code is licensed under BSD; "
            + "Quantanium's own code under GPL-3.0.";
    new AlertDialog.Builder(activity)
        .setTitle("About Quantanium")
        .setMessage(message)
        .setPositiveButton(android.R.string.ok, null)
        .show();
  }

  private static View buildRow(
      Activity activity, int labelRes, int iconRes, Runnable action) {
    LinearLayout row = new LinearLayout(activity);
    row.setOrientation(LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setClickable(true);
    row.setFocusable(true);
    int pad = dp(activity, 12);
    row.setPadding(pad, pad, pad, pad);
    row.setOnClickListener(v -> action.run());

    if (iconRes != 0) {
      try {
        Drawable icon = activity.getDrawable(iconRes);
        if (icon != null) {
          android.widget.ImageView view = new android.widget.ImageView(activity);
          view.setImageDrawable(icon);
          view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
          row.addView(view, new LinearLayout.LayoutParams(dp(activity, 24), dp(activity, 24)));
          LinearLayout.LayoutParams lp =
              (LinearLayout.LayoutParams) view.getLayoutParams();
          lp.setMarginEnd(dp(activity, 16));
          view.setLayoutParams(lp);
        }
      } catch (android.content.res.Resources.NotFoundException ignored) {
        // Icon missing in this build: the row stays text-only.
      }
    }

    TextView label = new TextView(activity);
    label.setText(labelRes);
    label.setTextSize(16);
    row.addView(
        label,
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    return row;
  }

  private static String versionName(Activity activity) {
    try {
      PackageInfo info =
          activity.getPackageManager()
              .getPackageInfo(activity.getPackageName(), 0);
      return info.versionName;
    } catch (PackageManager.NameNotFoundException ignored) {
      return "";
    }
  }

  private static int dp(Activity activity, int value) {
    return Math.round(
        value * activity.getResources().getDisplayMetrics().density);
  }
}
