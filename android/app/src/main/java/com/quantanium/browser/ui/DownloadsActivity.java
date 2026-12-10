package com.quantanium.browser.ui;

import android.app.DownloadManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.quantanium.browser.App;
import com.quantanium.browser.R;
import com.quantanium.browser.core.DownloadHelper;
import com.quantanium.browser.databinding.ActivityDownloadsBinding;
import com.quantanium.browser.databinding.ItemDownloadBinding;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Download manager screen backed by the platform DownloadManager: progress, open,
 * share, re-download, delete. Refreshes on a short timer only while visible.
 */
public class DownloadsActivity extends AppCompatActivity {

    private ActivityDownloadsBinding b;
    private DownloadAdapter adapter;
    private final Handler refresh = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            reload(b.searchInput.getText().toString());
            refresh.postDelayed(this, 1500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        App.applyTheme(this);
        super.onCreate(savedInstanceState);
        b = ActivityDownloadsBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());

        b.toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
        b.toolbar.setNavigationOnClickListener(v -> finish());
        b.toolbar.setTitle(R.string.downloads);

        adapter = new DownloadAdapter();
        b.recycler.setLayoutManager(new LinearLayoutManager(this));
        b.recycler.setAdapter(adapter);

        b.searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override
            public void afterTextChanged(Editable s) {
                reload(s.toString());
            }
        });

        b.fabAddUrl.setOnClickListener(v -> showUrlDialog());
        reload("");
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh.post(tick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        refresh.removeCallbacks(tick);
    }

    private DownloadManager dm() {
        return (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
    }

    private void reload(String filter) {
        DownloadManager dm = dm();
        if (dm == null) return;
        List<Row> rows = new ArrayList<>();
        DownloadManager.Query q = new DownloadManager.Query();
        Cursor c = dm.query(q);
        if (c != null) {
            int iId = c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID);
            int iTitle = c.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE);
            int iStatus = c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS);
            int iTotal = c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES);
            int iDone = c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR);
            int iUri = c.getColumnIndexOrThrow(DownloadManager.COLUMN_URI);
            int iLocal = c.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI);
            int iMime = c.getColumnIndexOrThrow(DownloadManager.COLUMN_MEDIA_TYPE);
            int iReason = c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON);
            while (c.moveToNext()) {
                Row r = new Row();
                r.id = c.getLong(iId);
                r.title = c.getString(iTitle) == null ? "" : c.getString(iTitle);
                r.status = c.getInt(iStatus);
                r.total = c.getLong(iTotal);
                r.done = c.getLong(iDone);
                r.url = c.getString(iUri) == null ? "" : c.getString(iUri);
                r.local = c.getString(iLocal) == null ? "" : c.getString(iLocal);
                r.mime = c.getString(iMime) == null ? "" : c.getString(iMime);
                r.reason = c.getInt(iReason);
                if (filter.isEmpty() || r.title.toLowerCase().contains(filter.toLowerCase())) {
                    rows.add(r);
                }
            }
            c.close();
        }
        b.emptyView.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.setData(rows);
    }

    static final class Row {
        long id;
        String title;
        int status;
        long total;
        long done;
        String url;
        String local;
        String mime;
        int reason;
    }

    private void showUrlDialog() {
        android.widget.EditText et = new android.widget.EditText(this);
        et.setHint(R.string.download_url_hint);
        int p = UiUtils.dpOf(this, 20);
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setPadding(p, UiUtils.dpOf(this, 8), p, 0);
        box.addView(et);
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.download_by_url)
                .setView(box)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String url = et.getText().toString().trim();
                    if (url.isEmpty()) return;
                    if (!url.contains("://")) url = "https://" + url;
                    DownloadHelper.enqueueHttp(this, App.prefs(this), url,
                            android.webkit.WebSettings.getDefaultUserAgent(this), null, null, -1, r -> r.run());
                    reload("");
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void openRow(Row r) {
        if (r.status != DownloadManager.STATUS_SUCCESSFUL) return;
        String mime = r.mime.isEmpty() ? "application/octet-stream" : r.mime;
        Uri uri = r.local.isEmpty() ? null : Uri.parse(r.local);
        if (uri == null) {
            UiUtils.toast(this, getString(R.string.media_error));
            return;
        }
        if (mime.startsWith("video/") || mime.startsWith("audio/")) {
            Intent m = new Intent(this, MediaViewerActivity.class);
            m.putExtra("uri", uri.toString());
            m.putExtra("title", r.title);
            m.putExtra("mime", mime);
            startActivity(m);
            return;
        }
        if (uri.getPath() != null && uri.getPath().toLowerCase().endsWith(".apk")) {
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.install_external_confirm)
                    .setPositiveButton(R.string.open, (d, w) -> viewExternal(uri, mime))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return;
        }
        viewExternal(uri, mime);
    }

    private void viewExternal(Uri uri, String mime) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, mime);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, getString(R.string.open_with)));
        } catch (Exception e) {
            UiUtils.toast(this, getString(R.string.media_error));
        }
    }

    private void shareRow(Row r) {
        try {
            Intent s = new Intent(Intent.ACTION_SEND);
            s.setType(r.mime.isEmpty() ? "application/octet-stream" : r.mime);
            if (!r.local.isEmpty()) {
                Uri uri = Uri.parse(r.local);
                if ("file".equals(uri.getScheme())) {
                    uri = FileProvider.getUriForFile(this, "com.quantanium.browser.files", new File(uri.getPath()));
                }
                s.putExtra(Intent.EXTRA_STREAM, uri);
                s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                s.putExtra(Intent.EXTRA_TEXT, r.url);
            }
            startActivity(Intent.createChooser(s, getString(R.string.share)));
        } catch (Exception e) {
            UiUtils.toast(this, getString(R.string.blob_failed));
        }
    }

    final class DownloadAdapter extends RecyclerView.Adapter<DownloadAdapter.Holder> {
        private final List<Row> rows = new ArrayList<>();

        void setData(List<Row> fresh) {
            rows.clear();
            rows.addAll(fresh);
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            ItemDownloadBinding bind = ItemDownloadBinding.inflate(getLayoutInflater(), parent, false);
            return new Holder(bind);
        }

        @Override
        public void onBindViewHolder(Holder h, int position) {
            Row r = rows.get(position);
            h.name.setText(r.title);
            h.progress.setVisibility(View.GONE);
            String statusText;
            switch (r.status) {
                case DownloadManager.STATUS_RUNNING:
                    statusText = getString(R.string.status_downloading);
                    if (r.total > 0) {
                        int pct = (int) (r.done * 100 / r.total);
                        h.progress.setVisibility(View.VISIBLE);
                        h.progress.setProgressCompat(pct, true);
                        statusText += " " + pct + "%";
                    } else {
                        h.progress.setVisibility(View.VISIBLE);
                        h.progress.setIndeterminate(true);
                    }
                    break;
                case DownloadManager.STATUS_PAUSED:
                    statusText = getString(R.string.status_paused);
                    break;
                case DownloadManager.STATUS_PENDING:
                    statusText = getString(R.string.status_pending);
                    break;
                case DownloadManager.STATUS_FAILED:
                    statusText = getString(R.string.status_failed);
                    break;
                default:
                    statusText = getString(R.string.status_complete);
            }
            if (r.total > 0 && (r.status == DownloadManager.STATUS_SUCCESSFUL
                    || r.status == DownloadManager.STATUS_RUNNING)) {
                statusText += "  \u00B7  " + getString(R.string.size_mb_fmt,
                        String.valueOf(Math.round(r.total / 1024f / 1024f * 10f) / 10f));
            }
            h.status.setText(statusText);
            boolean media = r.mime.startsWith("video/") || r.mime.startsWith("audio/");
            h.icon.setImageResource(media ? (r.mime.startsWith("audio/") ? R.drawable.ic_play : R.drawable.ic_pip)
                    : R.drawable.ic_doc);
            h.itemView.setOnClickListener(v -> openRow(r));
            h.more.setOnClickListener(v -> {
                PopupMenu pm = new PopupMenu(DownloadsActivity.this, h.more);
                pm.getMenu().add(R.string.open).setOnMenuItemClickListener(mi -> {
                    openRow(r);
                    return true;
                });
                pm.getMenu().add(R.string.share).setOnMenuItemClickListener(mi -> {
                    shareRow(r);
                    return true;
                });
                pm.getMenu().add(R.string.copy_link).setOnMenuItemClickListener(mi -> {
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("url", r.url));
                    UiUtils.toast(DownloadsActivity.this, getString(R.string.copy_done));
                    return true;
                });
                pm.getMenu().add(R.string.re_download).setOnMenuItemClickListener(mi -> {
                    DownloadHelper.enqueueHttp(DownloadsActivity.this, App.prefs(DownloadsActivity.this),
                            r.url, android.webkit.WebSettings.getDefaultUserAgent(DownloadsActivity.this),
                            null, r.mime.isEmpty() ? null : r.mime, -1, gate -> gate.run());
                    return true;
                });
                pm.getMenu().add(R.string.delete).setOnMenuItemClickListener(mi -> {
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(DownloadsActivity.this)
                            .setMessage(R.string.delete_download_confirm)
                            .setPositiveButton(R.string.delete, (d, w) -> {
                                DownloadManager dm1 = dm();
                                if (dm1 != null) dm1.remove(r.id);
                                reload(b.searchInput.getText().toString());
                            })
                            .setNegativeButton(R.string.cancel, null)
                            .show();
                    return true;
                });
                pm.show();
            });
        }

        final class Holder extends RecyclerView.ViewHolder {
        Holder(ItemDownloadBinding bind) {
            super(bind.getRoot());
            icon = bind.dlIcon;
            name = bind.dlName;
            progress = bind.dlProgress;
            status = bind.dlStatus;
            more = bind.dlMore;
        }

        final ImageView icon;
        final TextView name;
        final com.google.android.material.progressindicator.LinearProgressIndicator progress;
        final TextView status;
        final View more;
        }
    }
}
