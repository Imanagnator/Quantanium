package com.quantanium.browser.ui;

import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.quantanium.browser.R;
import com.quantanium.browser.core.Tab;
import com.quantanium.browser.databinding.ItemTabCardBinding;
import com.quantanium.browser.databinding.ItemTabRowBinding;

import java.util.ArrayList;
import java.util.List;

/** Tab gallery rows/cards. Two layouts (grid cards, compact list) mirroring Opera's layout switcher. */
public final class TabGalleryAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    public interface Callbacks {
        void onOpen(Tab t);
        void onClose(Tab t);
    }

    private final List<Tab> items = new ArrayList<>();
    private Callbacks cb;
    private boolean grid = true;

    public void setCallbacks(Callbacks cb) {
        this.cb = cb;
    }

    public void setGrid(boolean g) {
        grid = g;
    }

    public void setData(List<Tab> tabs) {
        items.clear();
        items.addAll(tabs);
        notifyDataSetChanged();
    }

    public Tab itemAt(int position) {
        return position >= 0 && position < items.size() ? items.get(position) : null;
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @Override
    public int getItemViewType(int position) {
        return grid ? 0 : 1;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == 0) {
            return new CardHolder(ItemTabCardBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }
        return new RowHolder(ItemTabRowBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder vh, int position) {
        Tab t = items.get(position);
        if (vh instanceof CardHolder) {
            CardHolder h = (CardHolder) vh;
            h.title.setText(t.title == null || t.title.isEmpty()
                    ? h.itemView.getContext().getString(R.string.start_page_title) : t.title);
            bindPreview(h.preview, h.fallback, t);
            bindFavicon(h.favicon2, t);
            h.itemView.setOnClickListener(v -> {
                if (cb != null) cb.onOpen(t);
            });
            h.close.setOnClickListener(v -> {
                if (cb != null) cb.onClose(t);
            });
        } else {
            RowHolder h = (RowHolder) vh;
            h.title.setText(t.title == null || t.title.isEmpty() ? t.url : t.title);
            h.url.setText(t.url);
            bindFavicon(h.favicon, t);
            h.itemView.setOnClickListener(v -> {
                if (cb != null) cb.onOpen(t);
            });
            h.close.setOnClickListener(v -> {
                if (cb != null) cb.onClose(t);
            });
        }
    }

    private void bindPreview(ImageView preview, ImageView fallback, Tab t) {
        if (t.shot != null) {
            preview.setImageBitmap(t.shot);
            preview.setVisibility(ImageView.VISIBLE);
            fallback.setVisibility(ImageView.GONE);
        } else {
            preview.setImageDrawable(null);
            preview.setVisibility(ImageView.GONE);
            fallback.setVisibility(ImageView.VISIBLE);
        }
    }

    private void bindFavicon(ImageView iv, Tab t) {
        Bitmap f = t.favicon;
        if (f != null) {
            iv.setImageBitmap(f);
        } else {
            iv.setImageResource(R.drawable.ic_globe);
        }
    }

    static final class CardHolder extends RecyclerView.ViewHolder {
        final ImageView preview;
        final ImageView fallback;
        final ImageView favicon2;
        final android.widget.TextView title;
        final android.widget.ImageView close;

        CardHolder(ItemTabCardBinding b) {
            super(b.getRoot());
            preview = b.previewImg;
            fallback = b.previewFallback;
            favicon2 = b.cardFavicon;
            title = b.cardTitle;
            close = b.cardClose;
        }
    }

    static final class RowHolder extends RecyclerView.ViewHolder {
        final ImageView favicon;
        final android.widget.TextView title;
        final android.widget.TextView url;
        final android.widget.ImageView close;

        RowHolder(ItemTabRowBinding b) {
            super(b.getRoot());
            favicon = b.rowFavicon;
            title = b.rowTitle;
            url = b.rowUrl;
            close = b.rowClose;
        }
    }
}
