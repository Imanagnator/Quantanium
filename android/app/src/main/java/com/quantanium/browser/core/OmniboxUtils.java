package com.quantanium.browser.core;

import android.net.Uri;

import com.quantanium.browser.data.SearchEngines;

/** Omnibox input classification: URL vs search query, display formatting, HTTPS upgrades. */
public final class OmniboxUtils {

    private OmniboxUtils() { }

    public static boolean isProbablyUrl(String s) {
        if (s == null) return false;
        s = s.trim();
        if (s.isEmpty() || s.contains(" ")) return false;
        if (s.startsWith("http://") || s.startsWith("https://") || s.startsWith("file://") || s.startsWith("about:")) return true;
        int i = s.indexOf('.');
        return i > 0 && i < s.length() - 1 && !s.endsWith(".");
    }

    public static String normalize(String input, String engineId) {
        if (input == null) return null;
        String t = input.trim();
        if (t.isEmpty()) return null;
        if (isProbablyUrl(t)) {
            if (t.contains("://") || t.startsWith("about:")) return t;
            return "https://" + t;
        }
        return SearchEngines.queryUrl(engineId, t);
    }

    /** What the collapsed omnibox shows: bare host for HTTPS, full URL otherwise. */
    public static String displayUrl(String url) {
        if (url == null || url.isEmpty()) return "";
        Uri u = Uri.parse(url);
        if ("https".equals(u.getScheme()) && u.getHost() != null) return u.getHost();
        return url;
    }

    public static boolean isSecure(String url) {
        return url != null && "https".equals(Uri.parse(url).getScheme());
    }

    /** Plain http addresses on public hosts can be upgraded to https; local/LAN addresses never are. */
    public static boolean upgradeable(String url) {
        if (url == null) return false;
        Uri u = Uri.parse(url);
        String h = u.getHost();
        if (h == null || !"http".equals(u.getScheme())) return false;
        if (!h.contains(".") || h.equals("localhost")) return false;
        return !(h.startsWith("127.") || h.startsWith("10.") || h.startsWith("192.168.")
                || h.startsWith("172.16.") || h.startsWith("172.17.") || h.startsWith("172.18.")
                || h.startsWith("172.19.") || h.startsWith("172.2") || h.startsWith("172.30.") || h.startsWith("172.31."));
    }
}
