package com.quantanium.browser.ui;

import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.quantanium.browser.R;
import com.quantanium.browser.databinding.ItemSuggestionBinding;

import java.util.ArrayList;
import java.util.List;

/** Omnibox suggestion rows: paste-and-go, search query, history hits, bookmarks, network suggestions. */
public final class SuggestionAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    public static final int TYPE_SEARCH = 0;
    public static final int TYPE_HISTORY = 1;
    public static final int TYPE_BOOKMARK = 2;
    public static final int TYPE_PASTE = 3;

    public static final class Suggestion {
        public final int type;
        public final String text;
        public final String sub;

        public Suggestion(int type, String text, String sub) {
            this.type = type;
            this.text = text;
            this.sub = sub;
        }
    }

    public interface Callbacks {
        void onPick(Suggestion s);
    }

    private final List<Suggestion> items = new ArrayList<>();
    private Callbacks cb;

    public void setCallbacks(Callbacks cb) {
        this.cb = cb;
    }

    public void setData(List<Suggestion> fresh) {
        items.clear();
        items.addAll(fresh);
        notifyDataSetChanged();
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    public int rowCount() {
        return items.size();
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(ItemSuggestionBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder vh, int position) {
        Holder h = (Holder) vh;
        Suggestion s = items.get(position);
        int icon;
        switch (s.type) {
            case TYPE_BOOKMARK:
                icon = R.drawable.ic_star;
                break;
            case TYPE_PASTE:
                icon = R.drawable.ic_copy;
                break;
            case TYPE_HISTORY:
                icon = R.drawable.ic_globe;
                break;
            default:
                icon = R.drawable.ic_search;
        }
        h.icon.setImageResource(icon);
        h.main.setText(s.text);
        if (s.sub != null && !s.sub.isEmpty()) {
            h.sub.setVisibility(android.view.View.VISIBLE);
            h.sub.setText(s.sub);
        } else {
            h.sub.setVisibility(android.view.View.GONE);
        }
        h.itemView.setOnClickListener(v -> {
            if (cb != null) cb.onPick(s);
        });
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView icon;
        final android.widget.TextView main;
        final android.widget.TextView sub;

        Holder(ItemSuggestionBinding b) {
            super(b.getRoot());
            icon = b.suggIcon;
            main = b.suggMain;
            sub = b.suggSub;
        }
    }
}
