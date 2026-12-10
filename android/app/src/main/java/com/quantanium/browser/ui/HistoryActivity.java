package com.quantanium.browser.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.quantanium.browser.App;
import com.quantanium.browser.R;
import com.quantanium.browser.data.HistoryStore;
import com.quantanium.browser.databinding.ActivityHistoryBinding;
import com.quantanium.browser.databinding.ItemHistoryBinding;

import java.util.ArrayList;
import java.util.List;

/** History manager: grouped by day, searchable, per-item delete, clear all from the toolbar. */
public class HistoryActivity extends AppCompatActivity {

    private static final int TYPE_HEADER = 0;
    private static final int TYPE_ROW = 1;

    private ActivityHistoryBinding b;
    private HistoryStore store;
    private HistoryAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        App.applyTheme(this);
        super.onCreate(savedInstanceState);
        store = new HistoryStore(this);
        b = ActivityHistoryBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());

        b.toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
        b.toolbar.setNavigationOnClickListener(v -> finish());
        b.toolbar.setTitle(R.string.history);
        b.toolbar.getMenu().add(R.string.clear_history).setOnMenuItemClickListener(mi -> {
            new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.clear_history)
                    .setMessage(R.string.clear_history_confirm)
                    .setPositiveButton(R.string.save, (d, w) -> {
                        store.clear();
                        reload(b.searchInput.getText().toString());
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
            return true;
        });

        adapter = new HistoryAdapter();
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
        List<HistoryStore.Row> rows = store.query(filter);
        List<Object> model = new ArrayList<>();
        String lastDay = null;
        for (HistoryStore.Row r : rows) {
            String day = UiUtils.dayLabel(r.ts);
            if (!day.equals(lastDay)) {
                model.add(day);
                lastDay = day;
            }
            model.add(r);
        }
        b.emptyView.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.setData(model);
    }

    final class HistoryAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<Object> model = new ArrayList<>();

        void setData(List<Object> fresh) {
            model.clear();
            model.addAll(fresh);
            notifyDataSetChanged();
        }

        @Override
        public int getItemCount() {
            return model.size();
        }

        @Override
        public int getItemViewType(int position) {
            return model.get(position) instanceof String ? TYPE_HEADER : TYPE_ROW;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == TYPE_HEADER) {
                TextView tv = new TextView(HistoryActivity.this);
                tv.setPadding(UiUtils.dpOf(HistoryActivity.this, 16), UiUtils.dpOf(HistoryActivity.this, 12),
                        UiUtils.dpOf(HistoryActivity.this, 16), UiUtils.dpOf(HistoryActivity.this, 4));
                tv.setTextColor(HistoryActivity.this.getColor(R.color.text_sub));
                tv.setTextSize(12);
                return new HeaderHolder(tv);
            }
            return new RowHolder(ItemHistoryBinding.inflate(getLayoutInflater(), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder vh, int position) {
            Object o = model.get(position);
            if (vh instanceof HeaderHolder) {
                ((HeaderHolder) vh).tv.setText((String) o);
                return;
            }
            RowHolder h = (RowHolder) vh;
            HistoryStore.Row r = (HistoryStore.Row) o;
            h.title.setText(r.title.isEmpty() ? r.url : r.title);
            h.url.setText(r.url + "  \u00B7  " + UiUtils.timeLabel(r.ts));
            h.itemView.setOnClickListener(v -> {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(r.url)));
                finish();
            });
            h.delete.setOnClickListener(v -> {
                store.delete(r.id);
                reload(b.searchInput.getText().toString());
            });
        }

        static final class HeaderHolder extends RecyclerView.ViewHolder {
            final TextView tv;

            HeaderHolder(TextView tv) {
                super(tv);
                this.tv = tv;
            }
        }
    }

    static final class RowHolder extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView url;
        final View delete;

        RowHolder(ItemHistoryBinding bind) {
            super(bind.getRoot());
            title = bind.hTitle;
            url = bind.hUrl;
            delete = bind.hDelete;
        }
    }
}
