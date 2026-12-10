package com.quantanium.browser.data;

import android.content.Context;

import com.quantanium.browser.core.AdblockEngine;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Writes bookmarks as a Netscape-format HTML file into Quantanium's documents folder, ready to share. */
public final class BookmarkExporter {

    private BookmarkExporter() { }

    public static File export(Context ctx, BookmarkStore store) throws Exception {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n");
        sb.append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n");
        sb.append("<TITLE>Quantanium Bookmarks</TITLE>\n");
        sb.append("<H1>Bookmarks</H1>\n<DL><p>\n");
        List<BookmarkStore.Item> items = store.all();
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        for (BookmarkStore.Item i : items) {
            sb.append("<DT><A HREF=\"").append(i.url.replace("\"", "%22"))
              .append("\" ADD_DATE=\"").append(i.ts / 1000)
              .append("\" LAST_MODIFIED=\"").append(iso.format(new Date(i.ts)))
              .append("\">").append(i.title.replace("<", "&lt;").replace(">", "&gt;"))
              .append("</A>\n");
        }
        sb.append("</DL><p>\n");

        File dir = new File(ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_DOCUMENTS), "");
        if (!dir.exists()) dir.mkdirs();
        File out = new File(dir, "quantanium-bookmarks-" + System.currentTimeMillis() + ".html");
        try (FileOutputStream fos = new FileOutputStream(out);
             OutputStreamWriter w = new OutputStreamWriter(fos, StandardCharsets.UTF_8)) {
            w.write(sb.toString());
        }
        return out;
    }
}
