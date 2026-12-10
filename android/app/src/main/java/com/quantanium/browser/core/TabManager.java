package com.quantanium.browser.core;

import android.content.Context;

import com.quantanium.browser.data.BrowserPreferences;
import com.quantanium.browser.data.HistoryStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Owns the tab lists (normal and private), the active pointer, the recently-closed
 * stack and session persistence. Tabs are capped: at most {@link #MAX_ATTACHED}
 * WebViews stay alive; older background tabs are suspended to Bundles.
 */
public final class TabManager {
    public static final int MAX_ATTACHED = 6;
    private static final int MAX_CLOSED = 25;

    public static final class Snapshot {
        public final String url;
        public final String title;
        public final boolean desktop;
        public final int index;

        Snapshot(String url, String title, boolean desktop, int index) {
            this.url = url;
            this.title = title;
            this.desktop = desktop;
            this.index = index;
        }
    }

    private final Context appContext;
    private final BrowserPreferences prefs;
    private final AdblockEngine adblock;
    private final HistoryStore history;

    private final List<Tab> tabs = new ArrayList<>();
    private final List<Tab> privateTabs = new ArrayList<>();
    private final List<Snapshot> closed = new ArrayList<>();
    private Tab active;

    public TabManager(Context c, BrowserPreferences prefs, AdblockEngine adblock, HistoryStore history) {
        this.appContext = c.getApplicationContext();
        this.prefs = prefs;
        this.adblock = adblock;
        this.history = history;
    }

    public Tab create(Context activityCtx, boolean priv, String startUrl) {
        Tab t = new Tab(appContext, prefs, adblock, history);
        t.isPrivate = priv;
        listFor(priv).add(t);
        active = t;
        if (startUrl != null && !startUrl.isEmpty()) t.navigate(activityCtx, startUrl);
        return t;
    }

    public List<Tab> listFor(boolean priv) {
        return priv ? privateTabs : tabs;
    }

    public List<Tab> allTabs() {
        List<Tab> all = new ArrayList<>(tabs);
        all.addAll(privateTabs);
        return all;
    }

    public Tab getActive() {
        return active;
    }

    public void setActive(Tab t) {
        active = t;
    }

    public int countNormal() {
        return tabs.size();
    }

    public int countPrivate() {
        return privateTabs.size();
    }

    public void remove(Tab t) {
        listFor(t.isPrivate).remove(t);
        t.destroyCompletely();
    }

    public List<Snapshot> getClosed() {
        return closed;
    }

    public void pushClosed(Tab t, int index) {
        if (t.isPrivate || !t.hasContent()) return;
        closed.add(0, new Snapshot(t.url, t.title, t.desktop, index));
        while (closed.size() > MAX_CLOSED) closed.remove(closed.size() - 1);
    }

    public Tab restoreClosed(Context activityCtx, Snapshot s) {
        if (s == null) return null;
        Tab t = create(activityCtx, false, null);
        t.url = s.url;
        t.title = s.title;
        t.desktop = s.desktop;
        t.pendingLoad = true;
        return t;
    }

    public void trimMemory() {
        for (Tab t : allTabs()) {
            if (t != active) t.shot = null;
        }
    }

    /** Serialized normal-tab session (private tabs are never persisted). */
    public String serializeSession() {
        try {
            JSONArray arr = new JSONArray();
            for (Tab t : tabs) {
                JSONObject o = new JSONObject();
                o.put("u", t.url == null ? "" : t.url);
                o.put("t", t.title == null ? "" : t.title);
                o.put("d", t.desktop);
                arr.put(o);
            }
            JSONObject root = new JSONObject();
            root.put("tabs", arr);
            root.put("active", (active != null && !active.isPrivate) ? tabs.indexOf(active) : -1);
            return root.toString();
        } catch (Exception e) {
            return null;
        }
    }

    public boolean restoreSession(String json) {
        try {
            JSONObject root = new JSONObject(json);
            JSONArray arr = root.getJSONArray("tabs");
            if (arr.length() == 0) return false;
            int act = root.optInt("active", -1);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Tab t = new Tab(appContext, prefs, adblock, history);
                t.url = o.optString("u", "");
                t.title = o.optString("t", "");
                t.desktop = o.optBoolean("d");
                t.pendingLoad = !t.url.isEmpty();
                tabs.add(t);
            }
            active = (act >= 0 && act < tabs.size()) ? tabs.get(act) : tabs.get(tabs.size() - 1);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
