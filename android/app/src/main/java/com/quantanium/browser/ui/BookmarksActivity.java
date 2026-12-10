package com.quantanium.browser.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.quantanium.browser.App;
import com.quantanium.browser.R;
import com.quantanium.browser.data.BookmarkStore;
import com.quantanium.browser.databinding.ActivityBookmarksBinding;
import com.quantanium.browser.databinding.ItemBookmarkBinding;

import java.util.ArrayList;
import java.util.List;

/** Bookmarks manager: open, search, edit, delete. */
public class BookmarksActivity extends AppCompatActivity {

    private ActivityBookmarksBinding b;
    private BookmarkStore store;
    private BookmarkAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        App.applyTheme(this);
        super.onCreate(savedInstanceState);
        store = new BookmarkStore(this);
        b = ActivityBookmarksBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());

        b.toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
        b.toolbar.setNavigationOnClickListener(v -> finish());
        b.toolbar.setTitle(R.string.bookmarks);

        adapter = new BookmarkAdapter();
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

        reload("");
    }

    private void reload(String filter) {
        List<BookmarkStore.Item> all = store.all();
        List<BookmarkStore.Item> shown = new ArrayList<>();
        String low = filter == null ? "" : filter.toLowerCase();
        for (BookmarkStore.Item i : all) {
            if (filter.isEmpty()
                    || (i.title != null && i.title.toLowerCase().contains(low))
                    || i.url.toLowerCase().contains(low)) {
                shown.add(i);
            }
        }
        b.emptyView.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.setData(shown);
    }

    final class BookmarkAdapter extends RecyclerView.Adapter<BookmarkAdapter.Holder> {
        private final List<BookmarkStore.Item> items = new ArrayList<>();

        void setData(List<BookmarkStore.Item> fresh) {
            items.clear();
            items.addAll(fresh);
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        @Override
        public Holder onCreateViewHolder(android.view.ViewGroup parent, int viewType) {
            ItemBookmarkBinding bind = ItemBookmarkBinding.inflate(getLayoutInflater(), parent, false);
            return new Holder(bind);
        }

        @Override
        public void onBindViewHolder(Holder h, int position) {
            BookmarkStore.Item it = items.get(position);
            h.title.setText(it.title);
            h.url.setText(it.url);
            h.itemView.setOnClickListener(v -> {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(it.url));
                startActivity(i);
                finish();
            });
            h.more.setOnClickListener(v -> {
                PopupMenu pm = new PopupMenu(BookmarksActivity.this, h.more);
                pm.getMenu().add(R.string.open).setOnMenuItemClickListener(mi -> {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(it.url)));
                    finish();
                    return true;
                });
                pm.getMenu().add(R.string.edit).setOnMenuItemClickListener(mi -> {
                    showEditDialog(it);
                    return true;
                });
                pm.getMenu().add(R.string.delete).setOnMenuItemClickListener(mi -> {
                    store.remove(it.url);
                    reload(b.searchInput.getText().toString());
                    return true;
                });
                pm.show();
            });
        }

        final class Holder extends RecyclerView.ViewHolder {
        Holder(ItemBookmarkBinding bind) {
            super(bind.getRoot());
            this.title = bind.bmTitle;
            this.url = bind.bmUrl;
            this.more = bind.bmMore;
        }

        final TextView title;
        final TextView url;
        final View more;
        }
    }

    private void showEditDialog(BookmarkStore.Item it) {
        android.widget.EditText etTitle = new android.widget.EditText(this);
        etTitle.setHint(R.string.name);
        etTitle.setText(it.title);
        android.widget.EditText etUrl = new android.widget.EditText(this);
        etUrl.setHint(R.string.url);
        etUrl.setText(it.url);
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        int p = UiUtils.dpOf(this, 20);
        box.setPadding(p, UiUtils.dpOf(this, 8), p, 0);
        box.addView(etTitle);
        box.addView(etUrl);
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.edit_bookmark)
                .setView(box)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String title = etTitle.getText().toString().trim();
                    String url = etUrl.getText().toString().trim();
                    if (!title.isEmpty() && !url.isEmpty()) {
                        store.update(it, title, url);
                        reload(b.searchInput.getText().toString());
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
}
