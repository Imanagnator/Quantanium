package com.quantanium.browser;

import android.app.Activity;
import android.app.Application;
import android.os.Build;

import androidx.appcompat.app.AppCompatDelegate;

import com.quantanium.browser.core.AdblockEngine;
import com.quantanium.browser.data.BrowserPreferences;

public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        AdblockEngine.get(this).initAsync();
    }

    public static BrowserPreferences prefs(Activity a) {
        return new BrowserPreferences(a);
    }

    /** Must be called in each activity's onCreate() before super.onCreate(). */
    public static void applyTheme(Activity a) {
        String t = prefs(a).theme();
        switch (t) {
            case "light":
                a.setTheme(R.style.Theme_Quantanium_Light);
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
                break;
            case "dark":
                a.setTheme(R.style.Theme_Quantanium_Dark);
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                break;
            case "amoled":
                a.setTheme(R.style.Theme_Quantanium_Amoled);
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES);
                break;
            default:
                a.setTheme(R.style.Theme_Quantanium);
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM);
                break;
        }
    }

    public static boolean isAtLeast(int api) {
        return Build.VERSION.SDK_INT >= api;
    }
}
