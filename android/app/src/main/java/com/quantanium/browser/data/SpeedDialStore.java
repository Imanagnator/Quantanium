package com.quantanium.browser.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Speed dial (start page shortcuts) persisted as JSON, with sensible defaults on first run. */
public final class SpeedDialStore {
    public static final class Item {
        public String title;
        public String url;
    }

    private final SharedPreferences sp;

    public SpeedDialStore(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("quantanium_data", Context.MODE_PRIVATE);
    }

    public static List<Item> defaults() {
        List<Item> l = new ArrayList<>();
        String[][] d = {
                {"Google", "https://www.google.com"},
                {"YouTube", "https://www.youtube.com"},
                {"Wikipedia", "https://www.wikipedia.org"},
                {"GitHub", "https://github.com"},
                {"DuckDuckGo", "https://duckduckgo.com"},
                {"Reddit", "https://www.reddit.com"},
                {"Amazon", "https://www.amazon.com"},
                {"BBC News", "https://www.bbc.com/news"}
        };
        for (String[] s : d) {
            Item it = new Item();
            it.title = s[0];
            it.url = s[1];
            l.add(it);
        }
        return l;
    }

    public synchronized List<Item> all() {
        List<Item> l = parse(sp.getString("speeddial", null));
        if (l == null) {
            l = defaults();
            save(l);
        }
        return l;
    }

    public synchronized void add(String title, String url) {
        List<Item> l = all();
        for (Item i : l) if (i.url.equals(url)) return;
        Item it = new Item();
        it.title = title;
        it.url = url;
        l.add(it);
        save(l);
    }

    public synchronized void update(Item old, String title, String url) {
        List<Item> l = all();
        for (Item i : l) {
            if (i.url.equals(old.url) && i.title.equals(old.title)) {
                i.title = title;
                i.url = url;
                break;
            }
        }
        save(l);
    }

    public synchronized void remove(String url) {
        List<Item> l = all();
        List<Item> out = new ArrayList<>();
        for (Item i : l) if (!i.url.equals(url)) out.add(i);
        save(out);
    }

    private void save(List<Item> l) {
        JSONArray a = new JSONArray();
        for (Item i : l) {
            try {
                JSONObject o = new JSONObject();
                o.put("title", i.title);
                o.put("url", i.url);
                a.put(o);
            } catch (Exception ignored) { }
        }
        sp.edit().putString("speeddial", a.toString()).apply();
    }

    private static List<Item> parse(String s) {
        if (s == null) return null;
        List<Item> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Item it = new Item();
                it.title = o.optString("title", "");
                it.url = o.optString("url", "");
                if (!it.url.isEmpty()) l.add(it);
            }
        } catch (Exception e) {
            return null;
        }
        return l;
    }
}
