package com.quantanium.browser.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import com.quantanium.browser.R;
import com.quantanium.browser.data.SpeedDialStore;
import com.quantanium.browser.databinding.ItemSpeedDialBinding;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Start-page speed dial grid: tiles with real site favicons (fetched directly from the site, cached locally). */
public final class SpeedDialAdapter extends RecyclerView.Adapter<SpeedDialAdapter.Holder> {
    public interface Callbacks {
        void onOpen(String url);
        void onAdd();
        void onEdit(SpeedDialStore.Item item);
    }

    private final List<SpeedDialStore.Item> items;
    private final Callbacks cb;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private static final ConcurrentHashMap<String, Boolean> inFlight = new ConcurrentHashMap<>();

    public SpeedDialAdapter(List<SpeedDialStore.Item> items, Callbacks cb) {
        this.items = items;
        this.cb = cb;
    }

    public void reload(List<SpeedDialStore.Item> fresh) {
        items.clear();
        items.addAll(fresh);
        notifyDataSetChanged();
    }

    @Override
    public int getItemCount() {
        return items.size() + 1;
    }

    @Override
    public int getItemViewType(int position) {
        return position == items.size() ? 1 : 0;
    }

    @Override
    public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
        ItemSpeedDialBinding b = ItemSpeedDialBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new Holder(b);
    }

    @Override
    public void onBindViewHolder(Holder h, int position) {
        Context ctx = h.itemView.getContext();
        if (getItemViewType(position) == 1) {
            h.letter.setText("+");
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(ctx.getResources().getColor(R.color.surface_alt));
            h.letter.setBackground(g);
            h.favicon.setVisibility(ImageView.GONE);
            h.label.setText(R.string.add_speed_dial);
            h.itemView.setOnClickListener(v -> cb.onAdd());
            h.itemView.setOnLongClickListener(null);
            return;
        }
        final SpeedDialStore.Item item = items.get(position);
        String letter = (item.title == null || item.title.isEmpty()) ? "?" :
                item.title.substring(0, 1).toUpperCase();
        h.letter.setText(letter);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(UiUtils.colorFor(item.url));
        h.letter.setBackground(g);
        h.letter.setVisibility(TextView.VISIBLE);
        h.label.setText(item.title);
        h.itemView.setOnClickListener(v -> cb.onOpen(item.url));
        h.itemView.setOnLongClickListener(v -> {
            cb.onEdit(item);
            return true;
        });
        Favicons.load(ctx, item.url, h.favicon, h.letter);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final TextView letter;
        final ImageView favicon;
        final TextView label;

        Holder(ItemSpeedDialBinding b) {
            super(b.getRoot());
            letter = b.dialLetter;
            favicon = b.dialFavicon;
            label = b.dialLabel;
        }
    }

    /** Fetches /favicon.ico straight from the target site and caches it in app storage. */
    static final class Favicons {
        private Favicons() { }

        static void load(Context ctx, String url, ImageView iv, TextView fallback) {
            String resolvedHost;
            try {
                resolvedHost = android.net.Uri.parse(url).getHost();
            } catch (Exception e) {
                resolvedHost = null;
            }
            if (resolvedHost == null) return;
            final String host = resolvedHost;
            iv.setTag(url);
            File dir = new File(ctx.getCacheDir(), "favicons");
            File f = new File(dir, Integer.toHexString(host.hashCode()) + ".png");
            if (f.exists()) {
                Bitmap bm = BitmapFactory.decodeFile(f.getAbsolutePath());
                if (bm != null) {
                    iv.setImageBitmap(bm);
                    iv.setVisibility(ImageView.VISIBLE);
                    fallback.setVisibility(TextView.INVISIBLE);
                    return;
                }
            }
            if (inFlight.putIfAbsent(host, Boolean.TRUE) != null) return;
            ExecutorService pool = Executors.newSingleThreadExecutor();
            pool.execute(() -> {
                Bitmap bm = null;
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) new URL("https://" + host + "/favicon.ico").openConnection();
                    conn.setConnectTimeout(5000);
                    conn.setReadTimeout(5000);
                    if (conn.getResponseCode() == 200) {
                        try (InputStream in = conn.getInputStream()) {
                            bm = BitmapFactory.decodeStream(in);
                        }
                        if (bm != null && !dir.exists()) dir.mkdirs();
                        if (bm != null) {
                            try (FileOutputStream fo = new FileOutputStream(f)) {
                                bm.compress(Bitmap.CompressFormat.PNG, 90, fo);
                            }
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (conn != null) conn.disconnect();
                    inFlight.remove(host);
                }
                Bitmap result = bm;
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (result != null && url.equals(iv.getTag())) {
                        iv.setImageBitmap(result);
                        iv.setVisibility(ImageView.VISIBLE);
                        fallback.setVisibility(TextView.INVISIBLE);
                    }
                });
            });
        }
    }
}
