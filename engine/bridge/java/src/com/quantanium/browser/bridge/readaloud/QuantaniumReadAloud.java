// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge.readaloud;

import android.content.Context;
import android.media.AudioManager;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;
import org.chromium.chrome.browser.app.ChromeActivity;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.content_public.browser.JavaScriptCallback;
import org.chromium.content_public.browser.WebContents;

/**
 * Facade for Quantanium's "Listen to this page" (Read Aloud) feature.
 *
 * <p>Extracts the readable text of the current tab through the renderer,
 * hands it to {@link QuantaniumReadAloudSession} and keeps the foreground
 * {@link QuantaniumReadAloudService} running so playback survives
 * backgrounding. Voices come from {@link QuantaniumVoiceStore}: the default
 * male/female pair is registered on first setup and any further Microsoft
 * neural voice can be added from the Quantanium hub.
 */
@NullMarked
public final class QuantaniumReadAloud {
  /** Extracts the visible page text as one string. */
  private static final String EXTRACT_TEXT_JS =
      "(function(){"
          + "var skip='SCRIPT,STYLE,NOSCRIPT,TEXTAREA,SVG,CANVAS';"
          + "function clean(t){return (t||'').replace(/\\s+/g,' ').trim();}"
          + "var out='';"
          + "var els=document.querySelectorAll('h1,h2,h3,h4,h5,h6,p,li,dd,dt,blockquote,figcaption,td,th,article section p');"
          + "for (var i=0;i<els.length;i++){"
          + "  var el=els[i];"
          + "  if (el.closest && (el.closest(skip) || el.closest('[aria-hidden=\"true\"]'))) continue;"
          + "  var t=clean(el.innerText||el.textContent);"
          + "  if (t.length>1 && t.length<3000) out+=t+'\\n';"
          + "}"
          + "if (out.length<40) out=clean(document.body&&document.body.innerText);"
          + "return out;"
          + "})()";

  private QuantaniumReadAloud() {}

  /**
   * Starts Read Aloud for the given tab with the selected Microsoft voice.
   *
   * @return false when there is no usable tab or the activity is going away;
   *     the caller can then fall back to Chromium's own Read Aloud flow.
   */
  public static boolean startForTab(ChromeActivity activity, @Nullable Tab tab) {
    if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
      return false;
    }
    Context context = activity.getApplicationContext();
    QuantaniumVoiceStore.get(context).ensureFirstSetup();
    if (tab == null || tab.isDestroyed()) {
      return false;
    }
    WebContents webContents = tab.getWebContents();
    if (webContents == null) {
      return false;
    }
    String title = tab.getTitle() == null ? "" : tab.getTitle();
    webContents.evaluateJavaScript(
        EXTRACT_TEXT_JS,
        (JavaScriptCallback)
            jsonResult -> {
              if (activity.isFinishing() || activity.isDestroyed()) {
                return;
              }
              String text = decodeJsString(jsonResult);
              if (text == null || text.trim().length() < 2) {
                android.widget.Toast.makeText(
                        context, "Nothing to read on this page", android.widget.Toast.LENGTH_SHORT)
                    .show();
                return;
              }
              QuantaniumReadAloudSession.get().start(context, text, title);
              QuantaniumReadAloudService.start(context);
            });
    return true;
  }

  /** Toggles playback; starts nothing when no page is loaded. */
  public static void toggle(Context context) {
    QuantaniumReadAloudSession session = QuantaniumReadAloudSession.get();
    if (session.getState() == QuantaniumReadAloudSession.State.IDLE) {
      return;
    }
    session.toggle();
  }

  /** Stops playback and the foreground service. */
  public static void stop(Context context) {
    QuantaniumReadAloudSession.get().stop();
    QuantaniumReadAloudService.stop(context);
  }

  /** @return true when a page is currently being read. */
  public static boolean isRunning() {
    return QuantaniumReadAloudSession.get().getState()
        != QuantaniumReadAloudSession.State.IDLE;
  }

  /** Mutes playback when a system audio-focus loss is forwarded by the app. */
  public static void duckForRoutedAudio(AudioManager manager) {
    // Reserved for future ducking; the service already holds real focus.
  }

  private static @Nullable String decodeJsString(@Nullable String jsonResult) {
    if (jsonResult == null || jsonResult.equals("null") || jsonResult.isEmpty()) {
      return null;
    }
    try {
      Object value = new org.json.JSONTokener(jsonResult).nextValue();
      if (value instanceof String text) {
        return text;
      }
    } catch (org.json.JSONException ignored) {
      // Not a JSON string; fall through.
    }
    return jsonResult;
  }
}
