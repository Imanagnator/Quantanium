package com.quantanium.browser.data;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Bookmarks persisted as JSON in app-private storage. No folders in v1; import is deferred, export is supported. */
public final class BookmarkStore {
    public static final class Item {
        public String title;
        public String url;
        public long ts;
    }

    private final SharedPreferences sp;

    public BookmarkStore(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("quantanium_data", Context.MODE_PRIVATE);
    }

    public synchronized List<Item> all() {
        return parse(sp.getString("bookmarks", "[]"));
    }

    public synchronized boolean contains(String url) {
        for (Item i : all()) if (i.url.equals(url)) return true;
        return false;
    }

    public synchronized void add(String title, String url) {
        if (contains(url)) return;
        List<Item> l = all();
        Item it = new Item();
        it.title = (title == null || title.isEmpty()) ? url : title;
        it.url = url;
        it.ts = System.currentTimeMillis();
        l.add(it);
        save(l);
    }

    public synchronized void update(Item old, String title, String url) {
        List<Item> l = all();
        for (Item i : l) {
            if (i.url.equals(old.url) && i.ts == old.ts) {
                i.title = title;
                i.url = url;
                break;
            }
        }
        save(l);
    }

    public synchronized void remove(String url) {
        List<Item> l = all();
        Iterator<Item> it = l.iterator();
        while (it.hasNext()) if (it.next().url.equals(url)) it.remove();
        save(l);
    }

    private void save(List<Item> l) {
        JSONArray a = new JSONArray();
        for (Item i : l) {
            try {
                JSONObject o = new JSONObject();
                o.put("title", i.title);
                o.put("url", i.url);
                o.put("ts", i.ts);
                a.put(o);
            } catch (Exception ignored) { }
        }
        sp.edit().putString("bookmarks", a.toString()).apply();
    }

    private static List<Item> parse(String s) {
        List<Item> l = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Item it = new Item();
                it.title = o.optString("title", "");
                it.url = o.optString("url", "");
                it.ts = o.optLong("ts");
                if (!it.url.isEmpty()) l.add(it);
            }
        } catch (Exception ignored) { }
        return l;
    }
}
