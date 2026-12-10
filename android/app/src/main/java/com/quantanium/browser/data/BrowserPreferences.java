package com.quantanium.browser.data;

import android.content.Context;
import android.content.SharedPreferences;

/** Typed wrapper around Quantanium's on-device settings. Zero telemetry: nothing leaves the device. */
public final class BrowserPreferences {
    public static final String FILE = "quantanium_prefs";

    private final SharedPreferences sp;

    public BrowserPreferences(Context c) {
        sp = store(c);
    }

    /** Raw settings file handle. Shared with androidx.preference via
     *  SettingsActivity.AppPrefStore so the preference UI and this wrapper
     *  always read and write the same on-device store. */
    public static SharedPreferences store(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public String theme() { return sp.getString("pref_theme", "system"); }
    public String engine() { return sp.getString("pref_engine", "duckduckgo"); }
    public boolean adblock() { return sp.getBoolean("pref_adblock", true); }
    public boolean webNight() { return sp.getBoolean("pref_web_night", false); }
    public boolean suggestions() { return sp.getBoolean("pref_suggestions", false); }
    public boolean httpsUpgrade() { return sp.getBoolean("pref_https_upgrade", false); }
    public boolean desktopDefault() { return sp.getBoolean("pref_desktop_default", false); }
    public boolean autoHide() { return sp.getBoolean("pref_autohide", true); }
    public boolean pullRefresh() { return sp.getBoolean("pref_pull_refresh", true); }
    public String galleryLayout() { return sp.getString("gallery_layout", "grid"); }

    /** True when navigations should be handed off to the installed Quantanium
     *  engine (full Chromium) instead of rendering in the built-in WebView. */
    public boolean engineMode() { return sp.getBoolean("pref_engine_mode", false); }
    public void setEngineMode(boolean v) { sp.edit().putBoolean("pref_engine_mode", v).apply(); }

    public int zoom() {
        try {
            return Integer.parseInt(sp.getString("pref_zoom", "100"));
        } catch (Exception e) {
            return 100;
        }
    }

    public int blockedCount() { return sp.getInt("blocked_count", 0); }
    public void setBlockedCount(int v) { sp.edit().putInt("blocked_count", v).apply(); }

    public void setAdblock(boolean v) { sp.edit().putBoolean("pref_adblock", v).apply(); }
    public void setWebNight(boolean v) { sp.edit().putBoolean("pref_web_night", v).apply(); }
    public void setZoom(int v) { sp.edit().putString("pref_zoom", String.valueOf(v)).apply(); }
    public void setGalleryLayout(String v) { sp.edit().putString("gallery_layout", v).apply(); }

    public String rememberedPermission(String host, String type) {
        return sp.getString("perm_" + host + "_" + type, null);
    }

    public void rememberPermission(String host, String type, String decision) {
        sp.edit().putString("perm_" + host + "_" + type, decision).apply();
    }

    public boolean notificationsAsked() { return sp.getBoolean("notif_asked", false); }
    public void setNotificationsAsked() { sp.edit().putBoolean("notif_asked", true).apply(); }
}
