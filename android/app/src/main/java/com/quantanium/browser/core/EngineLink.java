// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.core;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;

import com.quantanium.browser.App;

/**
 * Runtime link between the Quantanium UI shell and the Quantanium engine APK.
 *
 * This shell (applicationId com.quantanium.browser) renders tabs with the
 * platform WebView. The Quantanium engine is a full Chromium 159 fork packaged
 * as com.quantanium.browser.debug (development build, installs side by side
 * with the shell) or com.quantanium.browser (release build, replaces the shell
 * in the same package slot). While an engine build is installed, navigations
 * can be handed off to it with an explicit-package ACTION_VIEW intent; the
 * engine then renders with the desktop Chromium stack, its extension subsystem
 * and the Quantanium dock injected into its own UI.
 *
 * Hand-off contract notes (verified against Chromium source):
 * - chrome_public_apk resolves ACTION_VIEW + BROWSABLE for http/https, so an
 *   explicit-package VIEW intent reaches the engine's tab stack.
 * - The incognito hand-off extra (EXTRA_OPEN_NEW_INCOGNITO_TAB) is deliberately
 *   NOT used: Chromium drops intents carrying it when the sender is not a
 *   first-party app, which would silently kill the navigation.
 */
public final class EngineLink {
    public static final String ENGINE_RELEASE_PKG = "com.quantanium.browser";
    public static final String ENGINE_DEBUG_PKG = "com.quantanium.browser.debug";

    private EngineLink() { }

    /** Everything the shell needs to know about an installed engine build. */
    public static final class Info {
        public final String packageName;
        public final String versionName;
        public final long versionCode;
        public final boolean debugSlot;

        Info(String packageName, String versionName, long versionCode, boolean debugSlot) {
            this.packageName = packageName;
            this.versionName = versionName;
            this.versionCode = versionCode;
            this.debugSlot = debugSlot;
        }
    }

    /** Detects an installed engine build: debug slot first, then the release slot. */
    public static Info detect(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        // Debug slot: an id this shell never uses, so any hit there is a real engine.
        Info debug = probe(pm, ENGINE_DEBUG_PKG, true);
        if (debug != null) return debug;
        // Release slot: same applicationId as this shell. If that id resolves, it
        // resolves to the shell itself (never the engine), so skip it. A future
        // shell build under a different id would probe the release engine here.
        if (ENGINE_RELEASE_PKG.equals(ctx.getPackageName())) return null;
        return probe(pm, ENGINE_RELEASE_PKG, false);
    }

    private static Info probe(PackageManager pm, String pkg, boolean debugSlot) {
        try {
            PackageInfo pi = pm.getPackageInfo(pkg, 0);
            if (pi == null) return null;
            // PackageInfo.longVersionCode is a @hide runtime field; the public
            // SDK surface only exposes getLongVersionCode() (API 28+).
            long code = App.isAtLeast(28) ? pi.getLongVersionCode() : pi.versionCode;
            return new Info(pkg, pi.versionName == null ? "" : pi.versionName, code, debugSlot);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** Human-readable one-liner for the Settings screen: version plus package. */
    public static String describe(Info info) {
        return info.versionName + "  (" + info.packageName + ")";
    }

    /** Launch intent for the engine's own UI (its launcher activity), or null. */
    public static Intent launchIntent(Context ctx, Info info) {
        return ctx.getPackageManager().getLaunchIntentForPackage(info.packageName);
    }

    /** ACTION_VIEW hand-off of a URL to the engine, resolved against its package only. */
    public static Intent openUrl(Info info, String url) {
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        i.setPackage(info.packageName);
        i.addCategory(Intent.CATEGORY_BROWSABLE);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    /** True when the engine package actually resolves a VIEW activity for this URL. */
    public static boolean resolves(Context ctx, Info info, String url) {
        try {
            return ctx.getPackageManager().resolveActivity(openUrl(info, url), 0) != null;
        } catch (Exception e) {
            return false;
        }
    }
}
