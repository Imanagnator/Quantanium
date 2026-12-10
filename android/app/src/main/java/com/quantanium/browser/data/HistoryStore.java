package com.quantanium.browser.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/** Local browsing history. Stored only on the device, never synced anywhere. */
public final class HistoryStore extends SQLiteOpenHelper {
    private static final String TABLE = "history";

    public static final class Row {
        public long id;
        public String url;
        public String title;
        public long ts;
    }

    public HistoryStore(Context c) {
        super(c, "quantanium.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE + "(_id INTEGER PRIMARY KEY AUTOINCREMENT, url TEXT NOT NULL, title TEXT, ts INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) { }

    /** Adds a visit; collapses repeat hits on the same URL within 3 seconds (redirect chains). */
    public void add(String url, String title) {
        if (url == null || url.isEmpty()) return;
        long now = System.currentTimeMillis();
        SQLiteDatabase db = getWritableDatabase();
        Cursor c = db.rawQuery("SELECT ts FROM " + TABLE + " WHERE url=? ORDER BY ts DESC LIMIT 1", new String[]{url});
        boolean skip = false;
        if (c.moveToFirst()) skip = (now - c.getLong(0)) < 3000;
        c.close();
        if (skip) return;
        ContentValues v = new ContentValues();
        v.put("url", url);
        v.put("title", (title == null || title.isEmpty()) ? url : title);
        v.put("ts", now);
        db.insert(TABLE, null, v);
    }

    public List<Row> query(String filter) {
        List<Row> out = new ArrayList<>();
        String selection;
        String[] args;
        if (filter == null || filter.isEmpty()) {
            selection = null;
            args = null;
        } else {
            selection = "url LIKE ? OR title LIKE ?";
            String like = "%" + filter + "%";
            args = new String[]{like, like};
        }
        Cursor c = getReadableDatabase().query(TABLE, null, selection, args, null, null, "ts DESC", "500");
        while (c.moveToNext()) {
            Row r = new Row();
            r.id = c.getLong(0);
            r.url = c.getString(1);
            r.title = c.getString(2) == null ? "" : c.getString(2);
            r.ts = c.getLong(3);
            out.add(r);
        }
        c.close();
        return out;
    }

    public void delete(long id) {
        getWritableDatabase().delete(TABLE, "_id=?", new String[]{String.valueOf(id)});
    }

    public void clear() {
        getWritableDatabase().delete(TABLE, null, null);
    }
}
