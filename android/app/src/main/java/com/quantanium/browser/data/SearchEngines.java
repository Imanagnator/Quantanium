package com.quantanium.browser.data;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

/** Built-in search engines. No custom engine sync, no network calls beyond the query itself. */
public final class SearchEngines {
    public static final String[] IDS = {"duckduckgo", "google", "bing", "brave", "startpage"};

    private SearchEngines() { }

    public static boolean isValid(String id) {
        for (String s : IDS) if (s.equals(id)) return true;
        return false;
    }

    public static String queryUrl(String id, String query) {
        String q = encode(query);
        switch (id) {
            case "google": return "https://www.google.com/search?q=" + q;
            case "bing": return "https://www.bing.com/search?q=" + q;
            case "brave": return "https://search.brave.com/search?q=" + q;
            case "startpage": return "https://www.startpage.com/sp/search?query=" + q;
            default: return "https://duckduckgo.com/?q=" + q;
        }
    }

    /** Opt-in suggestion endpoint (DuckDuckGo autocomplete, list format). Only called when the user enables suggestions. */
    public static String suggestionsUrl(String query) {
        return "https://duckduckgo.com/ac/?q=" + encode(query) + "&type=list";
    }

    private static String encode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return s;
        }
    }
}
