package com.quantanium.browser.core;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;

import androidx.core.app.ActivityCompat;

import com.quantanium.browser.R;
import com.quantanium.browser.data.BrowserPreferences;
import com.quantanium.browser.ui.UiUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Download plumbing. Regular http(s) downloads go through the platform
 * DownloadManager (cookies, notification, retry included). blob:/data: links are
 * fetched by an injected page script and saved through MediaStore.
 */
public final class DownloadHelper {
    public interface Gate {
        /** Runs the action now if permission exists, otherwise after the user grants it. */
        void run(Runnable r);
    }

    private static final Pattern FILENAME =
            Pattern.compile("filename\\*?=(?:UTF-8''|\"?)?([^\";]+)", Pattern.CASE_INSENSITIVE);

    private DownloadHelper() { }

    public static String guessFileName(String url, String contentDisposition, String mime) {
        String name = null;
        if (contentDisposition != null) {
            Matcher m = FILENAME.matcher(contentDisposition);
            if (m.find()) name = m.group(1).trim();
        }
        if (name == null || name.isEmpty()) {
            String seg = Uri.parse(url).getLastPathSegment();
            if (seg != null && !seg.isEmpty()) name = Uri.decode(seg);
        }
        if (name == null || name.isEmpty()) name = "quantanium-download";
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_");
        if (!name.contains(".")) {
            String ext = mime == null ? null : android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
            if (ext != null) name += "." + ext;
        }
        if (name.length() > 80) name = name.substring(name.length() - 80);
        return name;
    }

    public static void enqueueHttp(Activity a, BrowserPreferences prefs, String url, String ua,
                                   String contentDisposition, String mime, long len, Gate gate) {
        if (url == null || url.startsWith("blob:") || url.startsWith("data:")) return;
        String fileName = guessFileName(url, contentDisposition, mime);
        Runnable go = () -> {
            try {
                DownloadManager dm = (DownloadManager) a.getSystemService(Context.DOWNLOAD_SERVICE);
                if (dm == null) {
                    UiUtils.toast(a, a.getString(R.string.download_failed));
                    return;
                }
                DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                req.setTitle(fileName);
                req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                if (mime != null && !mime.isEmpty()) req.setMimeType(mime);
                String cookie = android.webkit.CookieManager.getInstance().getCookie(url);
                if (cookie != null) req.addRequestHeader("Cookie", cookie);
                if (ua != null && !ua.isEmpty()) req.addRequestHeader("User-Agent", ua);
                req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                dm.enqueue(req);
                UiUtils.toast(a, a.getString(R.string.download_started));
                maybeAskNotifications(a, prefs);
            } catch (Exception e) {
                UiUtils.toast(a, a.getString(R.string.download_failed));
            }
        };
        if (Build.VERSION.SDK_INT <= 28) {
            gate.run(go);
        } else {
            go.run();
        }
    }

    private static void maybeAskNotifications(Activity a, BrowserPreferences prefs) {
        if (Build.VERSION.SDK_INT >= 33 && !prefs.notificationsAsked()) {
            prefs.setNotificationsAsked();
            ActivityCompat.requestPermissions(a, new String[]{"android.permission.POST_NOTIFICATIONS"}, 7001);
        }
    }

    public static boolean hasWritePermission(Activity a) {
        return Build.VERSION.SDK_INT >= 29
                || ActivityCompat.checkSelfPermission(a, "android.permission.WRITE_EXTERNAL_STORAGE")
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    /** Saves an already-fetched blob; returns the file, or null on failure. */
    public static File saveBlob(Activity a, String base64, String fileName) {
        byte[] data;
        try {
            data = Base64.decode(base64, Base64.DEFAULT);
        } catch (Exception e) {
            return null;
        }
        if (data.length > 500_000_000) return null;
        String ext = fileName.contains(".")
                ? fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase() : "";
        String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        if (mime == null) mime = "application/octet-stream";
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                ContentValues cv = new ContentValues();
                cv.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Quantanium");
                cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
                Uri uri = a.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                if (uri == null) return null;
                try (OutputStream os = a.getContentResolver().openOutputStream(uri)) {
                    os.write(data);
                    os.flush();
                }
                cv.clear();
                cv.put(MediaStore.MediaColumns.IS_PENDING, 0);
                a.getContentResolver().update(uri, cv, null, null);
                return new File(Environment.DIRECTORY_DOWNLOADS, fileName);
            } catch (Exception e) {
                return null;
            }
        } else {
            // Pre-Android-10: no public storage without WRITE_EXTERNAL_STORAGE; keep it app-scoped.
            try {
                File dir = new File(a.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "Quantanium");
                if (!dir.exists()) dir.mkdirs();
                File out = new File(dir, fileName);
                try (OutputStream os = new FileOutputStream(out)) {
                    os.write(data);
                    os.flush();
                }
                return out;
            } catch (Exception e) {
                return null;
            }
        }
    }

    public static boolean isPublicDownload(File f) {
        return f != null && f.getPath().startsWith(Environment.DIRECTORY_DOWNLOADS);
    }
}
