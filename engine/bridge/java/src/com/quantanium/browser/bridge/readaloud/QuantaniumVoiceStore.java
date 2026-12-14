// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge.readaloud;

import android.content.Context;
import android.content.SharedPreferences;

import org.chromium.build.annotations.NullMarked;
import org.chromium.build.annotations.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Persistent store of the Microsoft neural voices the user has added for
 * Read Aloud.
 *
 * <p>On first browser setup exactly two voices are registered — one female
 * ({@code en-US-EmmaMultilingualNeural}) and one male
 * ({@code en-US-GuyNeural}) — so Read Aloud works out of the box. The user can
 * add any further voice from the live Microsoft catalog at any time through
 * the Quantanium hub; every addition is persisted in
 * {@link SharedPreferences} and survives updates.
 */
@NullMarked
public final class QuantaniumVoiceStore {
  private static final String PREFS_FILE = "quantanium_readaloud";
  private static final String KEY_VOICES = "voices";
  private static final String KEY_SELECTED = "selected_voice";
  private static final String KEY_FIRST_SETUP_DONE = "first_setup_done";

  /** Female voice registered automatically on first setup. */
  public static final String DEFAULT_FEMALE_VOICE = "en-US-EmmaMultilingualNeural";
  /** Male voice registered automatically on first setup. */
  public static final String DEFAULT_MALE_VOICE = "en-US-GuyNeural";

  private static volatile QuantaniumVoiceStore sInstance;

  private final SharedPreferences mPrefs;

  public static QuantaniumVoiceStore get(Context context) {
    if (sInstance == null) {
      synchronized (QuantaniumVoiceStore.class) {
        if (sInstance == null) {
          sInstance = new QuantaniumVoiceStore(
              context.getApplicationContext().getSharedPreferences(PREFS_FILE, 0));
        }
      }
    }
    return sInstance;
  }

  QuantaniumVoiceStore(SharedPreferences prefs) {
    mPrefs = prefs;
  }

  /** Registers the default male/female pair on the very first setup. */
  public void ensureFirstSetup() {
    if (mPrefs.getBoolean(KEY_FIRST_SETUP_DONE, false)) {
      return;
    }
    List<StoredVoice> voices = new ArrayList<>(getVoices());
    addIfMissing(voices, DEFAULT_FEMALE_VOICE);
    addIfMissing(voices, DEFAULT_MALE_VOICE);
    saveVoices(voices);
    if (getSelectedVoice().isEmpty()) {
      mPrefs.edit().putString(KEY_SELECTED, DEFAULT_FEMALE_VOICE).apply();
    }
    mPrefs.edit().putBoolean(KEY_FIRST_SETUP_DONE, true).apply();
  }

  private static void addIfMissing(List<StoredVoice> voices, String shortName) {
    for (StoredVoice voice : voices) {
      if (voice.shortName.equals(shortName)) {
        return;
      }
    }
    voices.add(new StoredVoice(shortName, QuantaniumEdgeTtsClient.fullVoiceName(shortName)));
  }

  /** @return The list of registered voices, in insertion order. */
  public List<StoredVoice> getVoices() {
    List<StoredVoice> voices = new ArrayList<>();
    String raw = mPrefs.getString(KEY_VOICES, null);
    if (raw == null) {
      return voices;
    }
    try {
      JSONArray array = new JSONArray(raw);
      for (int i = 0; i < array.length(); i++) {
        JSONObject entry = array.getJSONObject(i);
        voices.add(
            new StoredVoice(entry.getString("short"), entry.optString("full", "")));
      }
    } catch (JSONException ignored) {
      // Corrupt payload: start from an empty list rather than crash.
    }
    return voices;
  }

  /** Adds a voice from the catalog if it is not registered yet. */
  public void addVoice(QuantaniumEdgeTtsClient.VoiceInfo info) {
    List<StoredVoice> voices = new ArrayList<>(getVoices());
    for (StoredVoice voice : voices) {
      if (voice.shortName.equals(info.shortName)) {
        return;
      }
    }
    voices.add(new StoredVoice(info.shortName, info.fullName));
    saveVoices(voices);
  }

  /** Removes a voice; the selection moves to the first remaining voice. */
  public void removeVoice(String shortName) {
    List<StoredVoice> voices = new ArrayList<>(getVoices());
    List<StoredVoice> remaining = new ArrayList<>();
    for (StoredVoice voice : voices) {
      if (!voice.shortName.equals(shortName)) {
        remaining.add(voice);
      }
    }
    saveVoices(remaining);
    if (getSelectedVoice().equals(shortName)) {
      String next = remaining.isEmpty() ? "" : remaining.get(0).shortName;
      mPrefs.edit().putString(KEY_SELECTED, next).apply();
    }
  }

  /** @return The currently selected voice short name, or "" when none. */
  public String getSelectedVoice() {
    return mPrefs.getString(KEY_SELECTED, "");
  }

  /** Selects the voice used for every new Read Aloud playback. */
  public void selectVoice(String shortName) {
    mPrefs.edit().putString(KEY_SELECTED, shortName).apply();
  }

  private void saveVoices(List<StoredVoice> voices) {
    JSONArray array = new JSONArray();
    for (StoredVoice voice : voices) {
      try {
        JSONObject entry = new JSONObject();
        entry.put("short", voice.shortName);
        entry.put("full", voice.fullName);
        array.put(entry);
      } catch (JSONException ignored) {
        // Field values are plain ASCII strings; cannot fail.
      }
    }
    mPrefs.edit().putString(KEY_VOICES, array.toString()).apply();
  }

  /** A persisted voice entry. */
  public static final class StoredVoice {
    public final String shortName;
    public final String fullName;

    StoredVoice(String shortName, String fullName) {
      this.shortName = shortName;
      this.fullName = fullName;
    }

    /** @return The long SSML voice identity for synthesis requests. */
    public String ssmlVoiceName() {
      return fullName.isEmpty()
          ? QuantaniumEdgeTtsClient.fullVoiceName(shortName)
          : fullName;
    }

    /** @return A human-readable label like "Emma (English, United States)". */
    public String label() {
      String name = shortName;
      int firstDash = name.indexOf('-');
      int secondDash = name.indexOf('-', firstDash + 1);
      if (firstDash < 0 || secondDash < 0) {
        return name;
      }
      String locale = name.substring(0, secondDash);
      String voice = name.substring(secondDash + 1).replace("Neural", "").replace("Multilingual", " (multi)");
      return voice + " — " + locale.replace('-', '_');
    }
  }
}
