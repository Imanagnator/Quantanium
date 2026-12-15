// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge.readaloud;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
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
import org.chromium.chrome.R;
import org.chromium.chrome.browser.app.ChromeActivity;
import org.chromium.chrome.browser.tab.TabLaunchType;
import org.chromium.chrome.browser.tabmodel.TabModelSelector;
import org.chromium.components.embedder_support.util.UrlConstants;
import org.chromium.content_public.browser.LoadUrlParams;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Quantanium hub: the panel that opens when the Quantanium logo button on
 * the bottom bar is tapped. It carries the browser's own special functions —
 * Read Aloud with Microsoft neural voices, voice downloads, page translation,
 * the extension installer, extensions manager, settings, and About — while
 * Chromium's own three-dot menu keeps serving the stock Chromium settings.
 *
 * <p>The panel is built entirely from code with Chromium's own widgets and
 * colors, so it follows the browser theme without any new layout resources.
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

    panel.addView(
        buildRow(
            activity,
            R.string.menu_listen_to_this_page,
            R.drawable.ic_play_circle,
            () -> buildReadAloudRow(activity)));

    panel.addView(
        buildTextRow(
            activity,
            "Read Aloud voices",
            0,
            () -> showVoicePicker(activity)));

    panel.addView(
        buildRow(
            activity,
            R.string.menu_translate,
            R.drawable.ic_translate,
            () -> {
              var tab = activity.getActivityTab();
              if (tab != null) {
                org.chromium.chrome.browser.translate.TranslateBridge.translateTabWhenReady(tab);
              }
            }));

    panel.addView(
        buildRow(
            activity,
            R.string.extensions_menu_install_package,
            R.drawable.chrome_extension,
            () -> com.quantanium.browser.api.QuantaniumHooks.promptInstallExtensionPackage(activity)));

    panel.addView(
        buildRow(
            activity,
            R.string.menu_manage_extensions,
            0,
            () -> openUrl(activity, UrlConstants.CHROME_EXTENSIONS_URL)));

    panel.addView(
        buildRow(
            activity,
            R.string.menu_settings,
            0,
            () -> openUrl(activity, UrlConstants.SETTINGS_URL)));

    panel.addView(
        buildRow(
            activity,
            R.string.quantanium_about_title,
            0,
            () -> showAbout(activity)));

    ScrollView scroller = new ScrollView(activity);
    scroller.addView(panel);

    new AlertDialog.Builder(activity)
        .setView(scroller)
        .setTitle(R.string.app_name)
        .setPositiveButton(android.R.string.ok, null)
        .show();
  }

  private static void openUrl(ChromeActivity activity, String url) {
    TabModelSelector selector = activity.getTabModelSelectorSupplier().get();
    var tab = activity.getActivityTab();
    if (selector != null) {
      selector.openNewTab(
          new LoadUrlParams(url),
          TabLaunchType.FROM_CHROME_UI,
          tab != null && tab.isIncognitoBranded() ? null : tab,
          /* incognito= */ false);
    }
  }

  private static View buildHeader(ChromeActivity activity) {
    LinearLayout header = new LinearLayout(activity);
    header.setOrientation(LinearLayout.HORIZONTAL);
    header.setGravity(Gravity.CENTER_VERTICAL);
    int spacing = dp(activity, 12);
    header.setPadding(spacing, spacing, spacing, spacing);

    android.widget.ImageView logo = new android.widget.ImageView(activity);
    logo.setImageResource(R.drawable.chrome_logo_24dp);
    header.addView(logo, new LinearLayout.LayoutParams(dp(activity, 28), dp(activity, 28)));

    TextView title = new TextView(activity);
    title.setText(R.string.app_name);
    title.setTypeface(Typeface.DEFAULT_BOLD);
    title.setTextSize(18);
    LinearLayout.LayoutParams titleLp =
        new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    titleLp.setMarginStart(spacing);
    header.addView(title, titleLp);

    TextView version = new TextView(activity);
    version.setText(versionName(activity));
    version.setAlpha(0.7f);
    header.addView(
        version,
        new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    return header;
  }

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
    String speedLabel =
        String.format(Locale.US, "Playback speed (%.2fx)", session.getSpeed())
            .replace(".00x", ".0x");
    CharSequence[] options = {
      session.getState() == QuantaniumReadAloudSession.State.PLAYING
          ? "Pause reading"
          : "Resume reading",
      "Next part",
      "Previous part",
      speedLabel,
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
                case 3 -> showSpeedPicker(activity);
                case 4 -> showVoicePicker(activity);
                case 5 -> QuantaniumReadAloud.stop(activity);
                default -> {}
              }
            })
        .show();
  }

  private static void showSpeedPicker(ChromeActivity activity) {
    QuantaniumReadAloudSession session = QuantaniumReadAloudSession.get();
    float[] speeds = {0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f};
    CharSequence[] labels = {"0.75x", "1.0x", "1.25x", "1.5x", "1.75x", "2.0x"};
    int checked = 1;
    float current = session.getSpeed();
    for (int i = 0; i < speeds.length; i++) {
      if (Math.abs(speeds[i] - current) < 0.05f) {
        checked = i;
        break;
      }
    }
    new AlertDialog.Builder(activity)
        .setTitle("Playback speed")
        .setSingleChoiceItems(
            labels,
            checked,
            (dialog, which) -> {
              session.setSpeed(speeds[which]);
              dialog.dismiss();
              Toast.makeText(activity, "Speed set to " + labels[which], Toast.LENGTH_SHORT).show();
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  /** Radio list of the registered voices with a catalog browser button. */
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
        .setTitle("Voice (online streaming)")
        .setSingleChoiceItems(
            labels,
            checked,
            (dialog, which) -> {
              store.selectVoice(voices.get(which).shortName);
              dialog.dismiss();
              Toast.makeText(
                      activity,
                      "Voice set to " + voices.get(which).label(),
                      Toast.LENGTH_SHORT)
                  .show();
            })
        .setPositiveButton("More voices…", (dialog, which) -> showVoiceDownload(activity))
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  /** Fetches the live Microsoft catalog and lets the user filter by language. */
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
                showLanguageFilterDialog(activity, voices);
              }

              @Override
              public void onError(@Nullable String message) {
                if (activity.isFinishing() || activity.isDestroyed()) {
                  return;
                }
                Toast.makeText(
                        activity, "Voice catalog failed: " + message, Toast.LENGTH_LONG)
                    .show();
              }
            });
  }

  private static void showLanguageFilterDialog(
      ChromeActivity activity, List<QuantaniumEdgeTtsClient.VoiceInfo> allVoices) {
    if (allVoices.isEmpty()) {
      Toast.makeText(activity, "No voices returned by catalog", Toast.LENGTH_SHORT).show();
      return;
    }
    Map<String, List<QuantaniumEdgeTtsClient.VoiceInfo>> byLanguage = new LinkedHashMap<>();
    for (QuantaniumEdgeTtsClient.VoiceInfo voice : allVoices) {
      String langKey = languageCode(voice);
      byLanguage.computeIfAbsent(langKey, k -> new ArrayList<>()).add(voice);
    }

    List<List<QuantaniumEdgeTtsClient.VoiceInfo>> groups = new ArrayList<>();
    List<String> labels = new ArrayList<>();
    groups.add(allVoices);
    labels.add("All voices (" + allVoices.size() + ")");

    for (Map.Entry<String, List<QuantaniumEdgeTtsClient.VoiceInfo>> entry : byLanguage.entrySet()) {
      String code = entry.getKey();
      String displayName = Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault());
      if (displayName.isEmpty() || displayName.equalsIgnoreCase(code)) {
        displayName = code.toUpperCase(Locale.US);
      }
      labels.add(displayName + " [" + code + "] (" + entry.getValue().size() + ")");
      groups.add(entry.getValue());
    }

    CharSequence[] itemLabels = labels.toArray(new CharSequence[0]);
    new AlertDialog.Builder(activity)
        .setTitle("Choose voice language")
        .setItems(
            itemLabels,
            (dialog, which) -> showFilteredVoiceList(activity, labels.get(which), groups.get(which)))
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private static void showFilteredVoiceList(
      ChromeActivity activity, String title, List<QuantaniumEdgeTtsClient.VoiceInfo> voices) {
    CharSequence[] labels = new CharSequence[voices.size()];
    for (int i = 0; i < voices.size(); i++) {
      labels[i] = voices.get(i).friendlyName;
    }
    QuantaniumVoiceStore store = QuantaniumVoiceStore.get(activity);
    new AlertDialog.Builder(activity)
        .setTitle(title)
        .setItems(
            labels,
            (dialog, which) -> {
              QuantaniumEdgeTtsClient.VoiceInfo picked = voices.get(which);
              store.addVoice(picked);
              store.selectVoice(picked.shortName);
              Toast.makeText(
                      activity,
                      "Selected " + picked.friendlyName,
                      Toast.LENGTH_SHORT)
                  .show();
              showVoicePicker(activity);
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  private static String languageCode(QuantaniumEdgeTtsClient.VoiceInfo voice) {
    String source = !voice.locale.isEmpty() ? voice.locale : voice.shortName;
    int dash = source.indexOf('-');
    return dash > 0 ? source.substring(0, dash).toLowerCase(Locale.US) : source.toLowerCase(Locale.US);
  }

  private static void showAbout(ChromeActivity activity) {
    String message =
        "Quantanium — a browser built on Chromium.\n\n"
            + "Version "
            + versionName(activity)
            + "\n\n"
            + "Read Aloud voices are Microsoft Edge neural voices served online by "
            + "Microsoft's free read-aloud service. Page translation uses "
            + "Google Translate. Chromium code is licensed under BSD; "
            + "Quantanium's own code under GPL-3.0.";
    new AlertDialog.Builder(activity)
        .setTitle(R.string.quantanium_about_title)
        .setMessage(message)
        .setPositiveButton(android.R.string.ok, null)
        .show();
  }

  private static View buildRow(
      Activity activity, int labelRes, int iconRes, Runnable action) {
    return buildTextRow(activity, activity.getString(labelRes), iconRes, action);
  }

  @SuppressWarnings("SetTextI18n")
  private static View buildTextRow(
      Activity activity, String labelText, int iconRes, Runnable action) {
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
          LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) view.getLayoutParams();
          lp.setMarginEnd(dp(activity, 16));
          view.setLayoutParams(lp);
        }
      } catch (android.content.res.Resources.NotFoundException ignored) {
        // Icon missing in this build: the row stays text-only.
      }
    }
    TextView label = new TextView(activity);
    label.setText(labelText);
    label.setTextSize(16);
    row.addView(
        label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    return row;
  }

  private static String versionName(Activity activity) {
    try {
      PackageInfo info =
          activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
      return info.versionName != null ? info.versionName : "";
    } catch (PackageManager.NameNotFoundException ignored) {
      return "";
    }
  }

  private static int dp(Activity activity, int value) {
    return Math.round(value * activity.getResources().getDisplayMetrics().density);
  }
}
