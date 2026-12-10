package com.quantanium.browser.ui;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.print.PrintManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.print.PrintAttributes;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.PermissionRequest;
import android.webkit.WebBackForwardList;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.snackbar.Snackbar;
import com.quantanium.browser.App;
import com.quantanium.browser.R;
import com.quantanium.browser.core.AdblockEngine;
import com.quantanium.browser.core.DownloadHelper;
import com.quantanium.browser.core.EngineLink;
import com.quantanium.browser.core.OmniboxUtils;
import com.quantanium.browser.core.Tab;
import com.quantanium.browser.core.TabManager;
import com.quantanium.browser.data.BookmarkExporter;
import com.quantanium.browser.data.BookmarkStore;
import com.quantanium.browser.data.BrowserPreferences;
import com.quantanium.browser.data.HistoryStore;
import com.quantanium.browser.data.SpeedDialStore;
import com.quantanium.browser.databinding.ActivityMainBinding;
import com.quantanium.browser.databinding.ViewMenuSheetBinding;

import org.json.JSONArray;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The browser screen: bottom toolbar with omnibox, tab gallery, menu sheet, find bar,
 * speed dial start page, downloads and permissions. All engine calls go through Tab/TabManager.
 */
public class MainActivity extends AppCompatActivity implements Tab.Host {

    private static final int REQ_WRITE = 7001;
    private static final int REQ_MEDIA = 7003;

    private ActivityMainBinding b;
    private BrowserPreferences prefs;
    private HistoryStore history;
    private BookmarkStore bookmarks;
    private SpeedDialStore speedDial;
    private TabManager mgr;
    private TabManager.Snapshot pendingClosed;

    private SpeedDialAdapter dialAdapter;
    private TabGalleryAdapter galleryAdapter;
    private SuggestionAdapter suggestionAdapter;

    private boolean galleryOpen;
    private boolean galleryPrivate;
    private String galleryFilter = "";

    private android.webkit.ValueCallback<Uri[]> pendingFileChooser;
    private Runnable pendingDownloadAction;
    private PermissionRequest pendingWebPermission;
    private View customView;
    private WebChromeClient.CustomViewCallback customViewCallback;

    private float lastScrollY;
    private long exitArmedAt;
    private int suggestionToken;
    private float swipeDownX;
    private float swipeDownY;
    private boolean swipeHandled;
    private boolean privateNoticeShown;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final DownloadHelper.Gate writeGate = r -> {
        if (DownloadHelper.hasWritePermission(this)) {
            r.run();
        } else {
            pendingDownloadAction = r;
            ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE);
        }
    };

    private static final int[] ZOOM_CHOICES = {100, 125, 150, 175, 200};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        App.applyTheme(this);
        super.onCreate(savedInstanceState);
        prefs = App.prefs(this);
        history = new HistoryStore(this);
        bookmarks = new BookmarkStore(this);
        speedDial = new SpeedDialStore(this);
        mgr = new TabManager(this, prefs, AdblockEngine.get(this), history);
        b = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(b.getRoot());

        galleryAdapter = new TabGalleryAdapter();
        galleryAdapter.setCallbacks(new TabGalleryAdapter.Callbacks() {
            @Override
            public void onOpen(Tab t) {
                closeGallery();
                showTab(t);
            }

            @Override
            public void onClose(Tab t) {
                closeTabWithUndo(t);
                refreshGallery();
            }
        });
        dialAdapter = new SpeedDialAdapter(new ArrayList<>(), new SpeedDialAdapter.Callbacks() {
            @Override
            public void onOpen(String url) {
                commitUrl(url);
            }

            @Override
            public void onAdd() {
                showDialDialog(null);
            }

            @Override
            public void onEdit(SpeedDialStore.Item item) {
                showDialDialog(item);
            }
        });
        suggestionAdapter = new SuggestionAdapter();
        suggestionAdapter.setCallbacks(this::pickSuggestion);

        setupViews();
        setupFindBar();
        setupGallery();
        setupMenuSheet();

        String session = getSharedPreferences("quantanium_data", MODE_PRIVATE).getString("session", null);
        if (session != null && mgr.restoreSession(session)) {
            // session restored
        } else {
            mgr.create(this, false, null);
        }
        showTab(mgr.getActive());
        handleIntent(getIntent());

        getOnBackPressedDispatcher().addCallback(this, new androidx.activity.OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                onBackHandled();
            }
        });
    }

    private void setupViews() {
        b.startGrid.setLayoutManager(new GridLayoutManager(this, 4));
        b.startGrid.setAdapter(dialAdapter);
        dialAdapter.reload(speedDial.all());

        b.errorRetry.setOnClickListener(v -> {
            Tab t = mgr.getActive();
            hideError();
            if (t != null && t.webView != null) t.webView.reload();
        });

        b.swipe.setEnabled(prefs.pullRefresh());
        b.swipe.setOnRefreshListener(() -> {
            Tab t = mgr.getActive();
            if (t != null && t.webView != null) t.webView.reload();
            b.swipe.setRefreshing(false);
        });
        b.swipe.setOnChildScrollUpCallback((parent, child) -> {
            WebView w = activeWebView();
            return w != null && w.canScrollVertically(-1);
        });

        b.backBtn.setOnClickListener(v -> {
            Tab t = mgr.getActive();
            if (t != null && t.webView != null && t.webView.canGoBack()) t.webView.goBack();
        });
        b.backBtn.setOnLongClickListener(v -> {
            showHistoryList();
            return true;
        });
        b.fwdBtn.setOnClickListener(v -> {
            Tab t = mgr.getActive();
            if (t != null && t.webView != null && t.webView.canGoForward()) t.webView.goForward();
        });

        b.reloadBtn.setOnClickListener(v -> {
            Tab t = mgr.getActive();
            if (t != null && t.webView != null) {
                t.reload();
            } else if (t != null) {
                b.omniboxEdit.requestFocus();
            }
        });
        b.securityIcon.setOnClickListener(v -> showSiteInfo());

        b.omniboxEdit.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO) {
                commitText(b.omniboxEdit.getText().toString());
                return true;
            }
            return false;
        });
        b.omniboxEdit.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) {
                Tab t = mgr.getActive();
                b.omniboxEdit.setText(t == null ? "" : t.url);
                b.omniboxEdit.selectAll();
                showBar();
                if (!prefs.autoHide()) showBar();
            } else {
                hideKeyboard();
                updateOmnibox();
                refreshSuggestions("");
            }
        });
        b.omniboxEdit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override
            public void afterTextChanged(Editable s) {
                refreshSuggestions(s.toString());
            }
        });

        b.tabsBtn.setOnClickListener(v -> openGallery());
        b.tabsBtn.setOnLongClickListener(v -> {
            androidx.appcompat.widget.PopupMenu pm = new androidx.appcompat.widget.PopupMenu(this, b.tabsBtn);
            pm.getMenu().add(R.string.new_tab).setOnMenuItemClickListener(mi -> {
                Tab t = mgr.create(this, false, null);
                showTab(t);
                return true;
            });
            pm.getMenu().add(R.string.new_private_tab).setOnMenuItemClickListener(mi -> {
                Tab t = mgr.create(this, true, null);
                showTab(t);
                return true;
            });
            pm.getMenu().add(R.string.close_all_tabs).setOnMenuItemClickListener(mi -> {
                confirmCloseAll();
                return true;
            });
            pm.show();
            return true;
        });
        b.menuBtn.setOnClickListener(v -> showMenuSheet());

        // Opera-style: swipe left/right on the bottom bar to switch tabs.
        b.bottomBar.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    swipeDownX = ev.getRawX();
                    swipeDownY = ev.getRawY();
                    swipeHandled = false;
                    break;
                case android.view.MotionEvent.ACTION_MOVE:
                    if (!swipeHandled) {
                        float dx = ev.getRawX() - swipeDownX;
                        float dy = ev.getRawY() - swipeDownY;
                        if (Math.abs(dx) > dp(64) && Math.abs(dx) > 2 * Math.abs(dy)) {
                            swipeHandled = true;
                            switchTabBy(dx < 0 ? 1 : -1);
                        }
                    }
                    break;
                default:
                    break;
            }
            return false;
        });
    }

    private void setupGallery() {
        b.galleryList.setLayoutManager(gridManager());
        b.galleryList.setAdapter(galleryAdapter);
        b.galleryClose.setOnClickListener(v -> closeGallery());
        b.layoutToggle.setOnClickListener(v -> {
            boolean next = !"list".equals(prefs.galleryLayout());
            prefs.setGalleryLayout(next ? "grid" : "list");
            galleryAdapter.setGrid(next);
            b.galleryList.setLayoutManager(gridManager());
            refreshGallery();
        });
        b.gallerySearchBtn.setOnClickListener(v -> {
            b.gallerySearch.setVisibility(b.gallerySearch.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            if (b.gallerySearch.getVisibility() == View.VISIBLE) b.gallerySearch.requestFocus();
        });
        b.gallerySearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override
            public void afterTextChanged(Editable s) {
                galleryFilter = s.toString();
                refreshGallery();
            }
        });
        b.scopeGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                galleryPrivate = checkedId == R.id.btn_scope_private;
                refreshGallery();
            }
        });
        b.galleryNewTab.setOnClickListener(v -> {
            closeGallery();
            showTab(mgr.create(this, false, null));
        });
        b.galleryNewPrivate.setOnClickListener(v -> {
            closeGallery();
            showTab(mgr.create(this, true, null));
            noticePrivate();
        });
        b.galleryRecent.setOnClickListener(v -> showRecentlyClosed());
        b.galleryCloseAll.setOnClickListener(v -> confirmCloseAll());

        new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(0,
                ItemTouchHelper.UP | ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT) {
            @Override
            public boolean onMove(RecyclerView rv, RecyclerView.ViewHolder vh, RecyclerView.ViewHolder target) {
                return false;
            }

            @Override
            public void onSwiped(RecyclerView.ViewHolder vh, int direction) {
                Tab t = galleryAdapter.itemAt(vh.getAdapterPosition());
                if (t != null) {
                    closeTabWithUndo(t);
                    refreshGallery();
                }
            }
        }).attachToRecyclerView(b.galleryList);
    }

    private GridLayoutManager gridManager() {
        return "list".equals(prefs.galleryLayout())
                ? new GridLayoutManager(this, 1)
                : new GridLayoutManager(this, 2);
    }

    private void setupMenuSheet() { /* built on demand in showMenuSheet() */ }

    // ---- tab plumbing ----

    private WebView activeWebView() {
        Tab t = mgr.getActive();
        return t == null ? null : t.webView;
    }

    private void showTab(Tab t) {
        if (t == null) t = mgr.create(this, false, null);
        t.setHost(this);
        mgr.setActive(t);
        ensureAttached(t);

        if (t.webView != null) {
            t.webView.setOnScrollChangeListener(this::onWebViewScroll);
        }
        lastScrollY = 0;
        showBar();

        boolean startPage = t.webView == null;
        b.startPageRoot.setVisibility(startPage ? View.VISIBLE : View.GONE);
        if (startPage) dialAdapter.reload(speedDial.all());
        hideError();
        updateOmnibox();
        updateBackFwd();
        updateTabsBadge();
    }

    private void ensureAttached(Tab t) {
        List<Tab> all = mgr.allTabs();
        int attached = 0;
        Tab oldest = null;
        for (Tab x : all) {
            if (x != t && x != mgr.getActive() && x.webView != null) {
                attached++;
                if (oldest == null) oldest = x;
            }
        }
        if (attached >= TabManager.MAX_ATTACHED && oldest != null) oldest.suspend();

        if (t.webView == null && (t.hasContent() || t.savedState != null)) {
            t.resume(this);
            t.applyNight();
            t.applyZoom();
        }
        // Only one WebView may sit in the content container.
        for (int i = b.contentContainer.getChildCount() - 1; i >= 0; i--) {
            View child = b.contentContainer.getChildAt(i);
            if (child instanceof WebView && child != t.webView) {
                b.contentContainer.removeView(child);
            }
        }
        if (t.webView != null && t.webView.getParent() != b.contentContainer) {
            ViewGroup old = (ViewGroup) t.webView.getParent();
            if (old != null) old.removeView(t.webView);
            b.contentContainer.addView(t.webView,
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            t.webView.setOnScrollChangeListener(this::onWebViewScroll);
            t.webView.onResume();
        }
    }

    private void onWebViewScroll(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
        if (!prefs.autoHide()) return;
        int dy = scrollY - (int) lastScrollY;
        lastScrollY = scrollY;
        if (dy > 14 && scrollY > 140) {
            hideBar();
        } else if (dy < -14) {
            showBar();
        }
    }

    private void hideBar() {
        b.bottomBar.animate().translationY(b.bottomBar.getHeight()).setDuration(180).start();
    }

    private void showBar() {
        b.bottomBar.animate().translationY(0).setDuration(180).start();
    }

    private void switchTabBy(int delta) {
        List<Tab> list = mgr.listFor(mgr.getActive() != null && mgr.getActive().isPrivate);
        if (list.size() < 2) return;
        int idx = list.indexOf(mgr.getActive());
        int next = (idx + delta + list.size()) % list.size();
        Tab t = list.get(next);
        showTab(t);
        b.tabPreview.setText(t.title == null || t.title.isEmpty() ? t.url : t.title);
        b.tabPreview.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hidePreview);
        ui.postDelayed(hidePreview, 700);
    }

    private final Runnable hidePreview = () -> b.tabPreview.setVisibility(View.GONE);

    private void updateOmnibox() {
        Tab t = mgr.getActive();
        if (t == null || b.omniboxEdit.hasFocus()) return;
        b.omniboxEdit.setText(OmniboxUtils.displayUrl(t.url));
        if (t.url == null || t.url.isEmpty()) {
            b.securityIcon.setImageResource(R.drawable.ic_globe);
            b.securityIcon.setColorFilter(getResources().getColor(R.color.text_sub));
        } else if (OmniboxUtils.isSecure(t.url)) {
            b.securityIcon.setImageResource(R.drawable.ic_lock);
            b.securityIcon.setColorFilter(getResources().getColor(R.color.success_green));
        } else {
            b.securityIcon.setImageResource(R.drawable.ic_lock);
            b.securityIcon.setColorFilter(getResources().getColor(R.color.warning_amber));
        }
    }

    private void updateBackFwd() {
        Tab t = mgr.getActive();
        boolean back = t != null && t.webView != null && t.webView.canGoBack();
        boolean fwd = t != null && t.webView != null && t.webView.canGoForward();
        b.backBtn.setEnabled(back);
        b.fwdBtn.setEnabled(fwd);
        b.backBtn.setAlpha(back ? 1f : 0.4f);
        b.fwdBtn.setAlpha(fwd ? 1f : 0.4f);
    }

    private void updateTabsBadge() {
        List<Tab> list = mgr.listFor(mgr.getActive() != null && mgr.getActive().isPrivate);
        b.tabsCount.setText(String.valueOf(list.size()));
    }

    private void closeTabInternal(Tab t, boolean remember) {
        List<Tab> list = mgr.listFor(t.isPrivate);
        int idx = list.indexOf(t);
        if (remember) mgr.pushClosed(t, idx);
        mgr.remove(t);
        if (mgr.getActive() == t || mgr.getActive() == null) {
            if (!list.isEmpty()) {
                Tab next = list.get(Math.max(0, Math.min(idx, list.size() - 1)));
                showTab(next);
            } else if (t.isPrivate) {
                Tab nt = mgr.create(this, true, null);
                showTab(nt);
            } else {
                Tab nt = mgr.create(this, false, null);
                showTab(nt);
            }
        } else {
            updateTabsBadge();
            updateBackFwd();
        }
    }

    private void closeTabWithUndo(Tab t) {
        List<Tab> list = mgr.listFor(t.isPrivate);
        int idx = list.indexOf(t);
        mgr.pushClosed(t, idx);
        final TabManager.Snapshot snap = mgr.getClosed().isEmpty() ? null : mgr.getClosed().get(0);
        mgr.remove(t);
        if (mgr.getActive() == t || mgr.getActive() == null) {
            if (!list.isEmpty()) {
                Tab next = list.get(Math.max(0, Math.min(idx, list.size() - 1)));
                showTab(next);
            } else {
                showTab(mgr.create(this, t.isPrivate, null));
            }
        }
        Snackbar.make(b.mainRoot, R.string.tab_closed, Snackbar.LENGTH_LONG)
                .setAction(R.string.undo, v -> {
                    Tab restored = mgr.restoreClosed(this, snap);
                    if (restored != null) {
                        showTab(restored);
                    }
                }).show();
    }

    private void confirmCloseAll() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.close_all_tabs)
                .setMessage(R.string.delete_download_confirm)
                .setPositiveButton(R.string.save, (d, w) -> {
                    List<Tab> list = mgr.listFor(galleryPrivate);
                    for (Tab t : new ArrayList<>(list)) {
                        mgr.pushClosed(t, list.indexOf(t));
                        mgr.remove(t);
                    }
                    if (galleryOpen) refreshGallery();
                    Tab cur = mgr.getActive();
                    if (cur == null || list.contains(cur)) {
                        showTab(mgr.create(this, galleryPrivate, null));
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ---- omnibox / suggestions ----

    /** Hands a navigation to the installed Quantanium engine when engine mode is
     *  on; returns false when the shell must render it itself. */
    private boolean engineNavigate(String url) {
        if (url == null || !prefs.engineMode()) return false;
        return handOffToEngine(url);
    }

    /** Explicit engine hand-off (menu action bypasses the mode switch); falls
     *  back with honest feedback when no engine is installed or it cannot
     *  resolve the URL. */
    private boolean handOffToEngine(String url) {
        EngineLink.Info engine = EngineLink.detect(this);
        if (engine == null) {
            UiUtils.toast(this, getString(R.string.engine_not_installed));
            return false;
        }
        if (!EngineLink.resolves(this, engine, url)) {
            UiUtils.toast(this, getString(R.string.engine_launch_failed));
            return false;
        }
        try {
            startActivity(EngineLink.openUrl(engine, url));
            UiUtils.toast(this, getString(R.string.opened_in_engine));
            return true;
        } catch (Exception e) {
            UiUtils.toast(this, getString(R.string.engine_launch_failed));
            return false;
        }
    }

    private void commitText(String raw) {
        String url = OmniboxUtils.normalize(raw, prefs.engine());
        if (url == null) return;
        commitUrl(url);
    }

    private void commitUrl(String url) {
        if (engineNavigate(url)) {
            b.omniboxEdit.clearFocus();
            hideKeyboard();
            b.suggestionsList.setVisibility(View.GONE);
            return;
        }
        Tab t = mgr.getActive();
        if (t == null) t = mgr.create(this, false, url);
        t.navigate(this, url);
        b.omniboxEdit.clearFocus();
        hideKeyboard();
        b.suggestionsList.setVisibility(View.GONE);
        hideError();
        showTab(t);
    }

    private void pickSuggestion(SuggestionAdapter.Suggestion s) {
        commitText(s.text);
    }

    private void refreshSuggestions(String text) {
        if (!b.omniboxEdit.hasFocus()) {
            b.suggestionsList.setVisibility(View.GONE);
            return;
        }
        final int token = ++suggestionToken;
        final String query = text;
        executor.execute(() -> {
            List<SuggestionAdapter.Suggestion> out = new ArrayList<>();
            if (query.isEmpty()) {
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null
                            && cm.getPrimaryClip().getItemAt(0) != null
                            && cm.getPrimaryClip().getItemAt(0).getText() != null) {
                        String clip = cm.getPrimaryClip().getItemAt(0).getText().toString().trim();
                        if (OmniboxUtils.isProbablyUrl(clip)) {
                            out.add(new SuggestionAdapter.Suggestion(SuggestionAdapter.TYPE_PASTE,
                                    clip, getString(R.string.paste_go)));
                        }
                    }
                } catch (Exception ignored) { }
            } else {
                out.add(new SuggestionAdapter.Suggestion(SuggestionAdapter.TYPE_SEARCH,
                        getString(R.string.search_for_fmt, query), null));
                String low = query.toLowerCase();
                try {
                    for (HistoryStore.Row r : history.query(query)) {
                        out.add(new SuggestionAdapter.Suggestion(SuggestionAdapter.TYPE_HISTORY,
                                r.url, r.title));
                        if (out.size() >= 8) break;
                    }
                } catch (Exception ignored) { }
                try {
                    for (BookmarkStore.Item bi : bookmarks.all()) {
                        String bt = bi.title == null ? "" : bi.title.toLowerCase();
                        if (bi.url.toLowerCase().contains(low) || bt.contains(low)) {
                            out.add(new SuggestionAdapter.Suggestion(SuggestionAdapter.TYPE_BOOKMARK,
                                    bi.url, bi.title));
                        }
                        if (out.size() >= 12) break;
                    }
                } catch (Exception ignored) { }
                if (prefs.suggestions()) {
                    List<String> net = fetchDdgSuggestions(query);
                    for (String sugg : net) {
                        out.add(new SuggestionAdapter.Suggestion(SuggestionAdapter.TYPE_SEARCH, sugg, null));
                        if (out.size() >= 16) break;
                    }
                }
            }
            runOnUiThread(() -> {
                if (token != suggestionToken) return;
                suggestionAdapter.setData(out);
                if (out.isEmpty() || !b.omniboxEdit.hasFocus()) {
                    b.suggestionsList.setVisibility(View.GONE);
                } else {
                    LinearLayoutManager lm = new LinearLayoutManager(this);
                    b.suggestionsList.setLayoutManager(lm);
                    b.suggestionsList.setAdapter(suggestionAdapter);
                    b.suggestionsList.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private List<String> fetchDdgSuggestions(String query) {
        List<String> out = new ArrayList<>();
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(com.quantanium.browser.data.SearchEngines.suggestionsUrl(query)).openConnection();
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            if (conn.getResponseCode() == 200) {
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                }
                JSONArray a = new JSONArray(sb.toString());
                if (a.length() > 1 && a.get(1) instanceof JSONArray) {
                    JSONArray arr = a.getJSONArray(1);
                    for (int i = 0; i < arr.length() && i < 8; i++) {
                        out.add(arr.getString(i));
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return out;
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            View focus = getCurrentFocus();
            if (imm != null && focus != null) imm.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        } catch (Exception ignored) { }
    }

    private int dp(float v) {
        return Math.round(android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    // ---- Tab.Host callbacks ----

    @Override
    public void onUrlChanged(Tab tab, String url) {
        if (tab == mgr.getActive()) {
            updateOmnibox();
            updateBackFwd();
            hideError();
            b.startPageRoot.setVisibility(View.GONE);
        }
    }

    @Override
    public void onTitleChanged(Tab tab, String title) {
        if (tab == mgr.getActive()) updateOmnibox();
        if (galleryOpen) refreshGallery();
    }

    @Override
    public void onProgress(Tab tab, int percent) {
        if (tab != mgr.getActive()) return;
        if (percent < 100) {
            b.progress.setVisibility(View.VISIBLE);
            b.progress.setProgressCompat(percent, true);
        } else {
            b.progress.setVisibility(View.GONE);
            b.swipe.setRefreshing(false);
        }
        updateBackFwd();
    }

    @Override
    public void onIcon(Tab tab, Bitmap icon) {
        if (galleryOpen) refreshGallery();
    }

    @Override
    public void onDownloadRequest(Tab tab, String url, String ua, String cd, String mime, long len) {
        if (url != null && (url.startsWith("blob:") || url.startsWith("data:"))) {
            String name = DownloadHelper.guessFileName(url, cd, mime);
            tab.fetchBlob(url, name);
            return;
        }
        DownloadHelper.enqueueHttp(this, prefs, url, ua, cd, mime, len, writeGate);
    }

    @Override
    public void onMainFrameError(Tab tab, String failingUrl, CharSequence description) {
        if (tab == mgr.getActive()) b.errorOverlay.setVisibility(View.VISIBLE);
    }

    @Override
    public void onCrashed(Tab tab) {
        tab.pendingLoad = true;
        ensureAttached(tab);
        if (tab == mgr.getActive()) {
            b.errorOverlay.setVisibility(View.VISIBLE);
            Snackbar.make(b.mainRoot, R.string.crash_notice, Snackbar.LENGTH_LONG).show();
        }
    }

    @Override
    public void onFindResults(Tab tab, int active, int total) {
        if (tab != mgr.getActive()) return;
        b.findCount.setText(total > 0
                ? getString(R.string.find_count_fmt, active + 1, total)
                : getString(R.string.no_matches));
    }

    @Override
    public void onShowFileChooser(Tab tab, android.webkit.ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams params) {
        pendingFileChooser = cb;
        try {
            startActivityForResult(params.createIntent(), 7100);
        } catch (Exception e) {
            pendingFileChooser = null;
            cb.onReceiveValue(null);
        }
    }

    @Override
    public void onGeolocation(Tab tab, String origin, GeolocationPermissions.Callback cb) {
        String host = Uri.parse(origin).getHost() == null ? origin : Uri.parse(origin).getHost();
        String remembered = prefs.rememberedPermission(host, "geo");
        if (remembered != null) {
            cb.invoke(origin, remembered.equals("allow"), false);
            return;
        }
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(8), dp(20), 0);
        android.widget.CheckBox remember = new android.widget.CheckBox(this);
        remember.setText(R.string.remember_site);
        content.addView(remember);
        new AlertDialog.Builder(this)
                .setTitle(R.string.site_info)
                .setMessage(getString(R.string.location_prompt_fmt, host))
                .setView(content)
                .setPositiveButton(R.string.allow, (d, w) -> {
                    cb.invoke(origin, true, false);
                    if (remember.isChecked()) prefs.rememberPermission(host, "geo", "allow");
                })
                .setNegativeButton(R.string.deny, (d, w) -> {
                    cb.invoke(origin, false, false);
                    if (remember.isChecked()) prefs.rememberPermission(host, "geo", "deny");
                })
                .show();
    }

    @Override
    public void onWebPermission(Tab tab, PermissionRequest request) {
        List<String> names = new ArrayList<>();
        boolean needCamera = false;
        boolean needMic = false;
        for (String r : request.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) {
                names.add(getString(R.string.resource_camera));
                needCamera = true;
            } else if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) {
                names.add(getString(R.string.resource_microphone));
                needMic = true;
            } else {
                names.add("resource");
            }
        }
        String host = tab.url == null ? "" : Uri.parse(tab.url).getHost();
        List<String> missing = new ArrayList<>();
        if (needCamera && ActivityCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) missing.add(Manifest.permission.CAMERA);
        if (needMic && ActivityCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) missing.add(Manifest.permission.RECORD_AUDIO);
        if (!missing.isEmpty()) {
            pendingWebPermission = request;
            ActivityCompat.requestPermissions(this, missing.toArray(new String[0]), REQ_MEDIA);
            return;
        }
        showWebPermissionDialog(host, String.join(", ", names), () -> request.grant(request.getResources()),
                request::deny);
    }

    private void showWebPermissionDialog(String host, String resources, Runnable allow, Runnable deny) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.site_info)
                .setMessage(getString(R.string.media_prompt_fmt, host, resources))
                .setPositiveButton(R.string.allow, (d, w) -> allow.run())
                .setNegativeButton(R.string.deny, (d, w) -> deny.run())
                .setOnCancelListener(d -> deny.run())
                .show();
    }

    @Override
    public void onNewWindow(Tab tab, String url) {
        if (engineNavigate(url)) return;
        Tab nt = mgr.create(this, tab.isPrivate, null);
        nt.navigate(this, url);
        showTab(nt);
    }

    @Override
    public void onWindowClose(Tab tab) {
        closeTabInternal(tab, false);
    }

    @Override
    public void onBlobData(Tab tab, String base64, String name) {
        executor.execute(() -> {
            File f = DownloadHelper.saveBlob(this, base64, name);
            runOnUiThread(() -> {
                if (f != null) {
                    UiUtils.toast(this, getString(DownloadHelper.isPublicDownload(f)
                            ? R.string.blob_saved : R.string.blob_saved_app_dir));
                } else {
                    UiUtils.toast(this, getString(R.string.blob_failed));
                }
            });
        });
    }

    @Override
    public void onBlobError(Tab tab) {
        runOnUiThread(() -> UiUtils.toast(this, getString(R.string.blob_failed)));
    }

    @Override
    public void onCustomView(Tab tab, View view, WebChromeClient.CustomViewCallback cb) {
        if (customView != null) {
            cb.onCustomViewHidden();
            return;
        }
        customView = view;
        customViewCallback = cb;
        b.fullscreenLayer.addView(view,
                new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        b.fullscreenLayer.setVisibility(View.VISIBLE);
        hideSystemBars(true);
    }

    @Override
    public void onHideCustomView(Tab tab) {
        exitFullscreen();
    }

    private void exitFullscreen() {
        if (customView == null) return;
        b.fullscreenLayer.removeAllViews();
        b.fullscreenLayer.setVisibility(View.GONE);
        if (customViewCallback != null) customViewCallback.onCustomViewHidden();
        customView = null;
        customViewCallback = null;
        hideSystemBars(false);
    }

    private void hideSystemBars(boolean hide) {
        androidx.core.view.WindowInsetsControllerCompat c =
                androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (hide) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            c.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            c.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
        }
    }

    // ---- find in page ----

    private void openFind() {
        b.findBar.setVisibility(View.VISIBLE);
        b.findInput.requestFocus();
        b.findInput.setText("");
        b.findCount.setText("");
    }

    private void closeFind() {
        Tab t = mgr.getActive();
        if (t != null && t.webView != null) t.webView.clearMatches();
        b.findBar.setVisibility(View.GONE);
        hideKeyboard();
    }

    private void setupFindBar() {
        b.findPrev.setOnClickListener(v -> {
            Tab t = mgr.getActive();
            if (t != null && t.webView != null) t.webView.findNext(false);
        });
        b.findNext.setOnClickListener(v -> {
            Tab t = mgr.getActive();
            if (t != null && t.webView != null) t.webView.findNext(true);
        });
        b.findClose.setOnClickListener(v -> closeFind());
        b.findInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override
            public void afterTextChanged(Editable s) {
                Tab t = mgr.getActive();
                if (t != null && t.webView != null) {
                    if (s.length() == 0) t.webView.clearMatches();
                    else t.webView.findAllAsync(s.toString());
                }
            }
        });
        b.findInput.setOnEditorActionListener((v, actionId, event) -> {
            Tab t = mgr.getActive();
            if (t != null && t.webView != null) t.webView.findNext(true);
            return true;
        });
    }

    // ---- gallery ----

    private void openGallery() {
        galleryOpen = true;
        b.tabGallery.setVisibility(View.VISIBLE);
        galleryPrivate = mgr.getActive() != null && mgr.getActive().isPrivate;
        b.scopeGroup.check(galleryPrivate ? R.id.btn_scope_private : R.id.btn_scope_normal);
        galleryAdapter.setGrid(!"list".equals(prefs.galleryLayout()));
        b.galleryList.setLayoutManager(gridManager());
        refreshGallery();
        hideKeyboard();
    }

    private void closeGallery() {
        galleryOpen = false;
        b.tabGallery.setVisibility(View.GONE);
        b.gallerySearch.setText("");
        b.gallerySearch.setVisibility(View.GONE);
        galleryFilter = "";
    }

    private void refreshGallery() {
        List<Tab> src = mgr.listFor(galleryPrivate);
        List<Tab> shown = new ArrayList<>();
        String low = galleryFilter.toLowerCase();
        for (Tab t : src) {
            if (galleryFilter.isEmpty()
                    || (t.title != null && t.title.toLowerCase().contains(low))
                    || (t.url != null && t.url.toLowerCase().contains(low))) {
                shown.add(t);
            }
        }
        for (Tab t : src) t.captureShot();
        b.galleryTitle.setText(getString(R.string.tabs_count_fmt, src.size()));
        b.btnScopeNormal.setText(getString(R.string.normal_tabs) + " (" + mgr.countNormal() + ")");
        b.btnScopePrivate.setText(getString(R.string.private_tabs) + " (" + mgr.countPrivate() + ")");
        galleryAdapter.setData(shown);
        updateTabsBadge();
    }

    private void showRecentlyClosed() {
        List<TabManager.Snapshot> closed = mgr.getClosed();
        if (closed.isEmpty()) return;
        String[] labels = new String[closed.size()];
        for (int i = 0; i < closed.size(); i++) {
            labels[i] = closed.get(i).title.isEmpty() ? closed.get(i).url : closed.get(i).title;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.recently_closed)
                .setItems(labels, (d, which) -> {
                    Tab restored = mgr.restoreClosed(this, closed.get(which));
                    if (restored != null) {
                        closeGallery();
                        showTab(restored);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void noticePrivate() {
        if (!privateNoticeShown) {
            privateNoticeShown = true;
            Snackbar.make(b.mainRoot, R.string.private_mode_notice, Snackbar.LENGTH_LONG).show();
        }
    }

    // ---- menu sheet ----

    private void showMenuSheet() {
        BottomSheetDialog d = new BottomSheetDialog(this);
        ViewMenuSheetBinding m = ViewMenuSheetBinding.inflate(getLayoutInflater());
        m.blockedCaption.setText(getString(R.string.blocked_count_fmt, AdblockEngine.get(this).currentTotal()));

        Tab t = mgr.getActive();
        UiUtils.tintCompound(m.toggleAdblock, prefs.adblock() ? getColor(R.color.brand_primary) : getColor(R.color.text_sub));
        UiUtils.tintCompound(m.toggleNight, prefs.webNight() ? getColor(R.color.brand_primary) : getColor(R.color.text_sub));
        UiUtils.tintCompound(m.toggleDesktop, t != null && t.desktop ? getColor(R.color.brand_primary) : getColor(R.color.text_sub));

        m.toggleAdblock.setOnClickListener(v -> {
            prefs.setAdblock(!prefs.adblock());
            UiUtils.tintCompound(m.toggleAdblock, prefs.adblock() ? getColor(R.color.brand_primary) : getColor(R.color.text_sub));
        });
        m.toggleNight.setOnClickListener(v -> {
            prefs.setWebNight(!prefs.webNight());
            for (Tab x : mgr.allTabs()) x.applyNight();
            UiUtils.tintCompound(m.toggleNight, prefs.webNight() ? getColor(R.color.brand_primary) : getColor(R.color.text_sub));
        });
        m.toggleDesktop.setOnClickListener(v -> {
            if (t != null) {
                t.setDesktop(!t.desktop);
                UiUtils.tintCompound(m.toggleDesktop, t.desktop ? getColor(R.color.brand_primary) : getColor(R.color.text_sub));
            }
        });
        // Engine mode tile: only shown when an engine build is actually installed.
        // Tapping flips the same pref the Settings switch uses, so both surfaces
        // always agree; navigations honour the new mode immediately (engineNavigate).
        EngineLink.Info engineHere = EngineLink.detect(this);
        m.toggleEngineMode.setVisibility(engineHere == null ? View.GONE : View.VISIBLE);
        UiUtils.tintCompound(m.toggleEngineMode, prefs.engineMode() ? getColor(R.color.brand_primary) : getColor(R.color.text_sub));
        m.toggleEngineMode.setOnClickListener(v -> {
            boolean on = !prefs.engineMode();
            prefs.setEngineMode(on);
            UiUtils.tintCompound(m.toggleEngineMode, on ? getColor(R.color.brand_primary) : getColor(R.color.text_sub));
            UiUtils.toast(this, getString(on ? R.string.engine_mode_on : R.string.engine_mode_off));
        });
        m.toggleTextsize.setOnClickListener(v -> {
            d.dismiss();
            showZoomDialog();
        });
        m.toggleFind.setOnClickListener(v -> {
            d.dismiss();
            openFind();
        });
        m.toggleSave.setOnClickListener(v -> {
            d.dismiss();
            saveMhtml();
        });
        m.actNewTab.setOnClickListener(v -> {
            d.dismiss();
            showTab(mgr.create(this, false, null));
        });
        m.actPrivate.setOnClickListener(v -> {
            d.dismiss();
            showTab(mgr.create(this, true, null));
            noticePrivate();
        });
        m.actBookmarks.setOnClickListener(v -> {
            d.dismiss();
            startActivity(new Intent(this, BookmarksActivity.class));
        });
        m.actHistory.setOnClickListener(v -> {
            d.dismiss();
            startActivity(new Intent(this, HistoryActivity.class));
        });
        m.actDownloads.setOnClickListener(v -> {
            d.dismiss();
            startActivity(new Intent(this, DownloadsActivity.class));
        });
        m.actShare.setOnClickListener(v -> {
            d.dismiss();
            if (t != null && t.hasContent()) {
                Intent s = new Intent(Intent.ACTION_SEND);
                s.setType("text/plain");
                s.putExtra(Intent.EXTRA_TEXT, t.url);
                startActivity(Intent.createChooser(s, getString(R.string.share)));
            }
        });
        m.actCopy.setOnClickListener(v -> {
            d.dismiss();
            if (t != null && t.hasContent()) {
                ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("url", t.url));
                UiUtils.toast(this, getString(R.string.copy_done));
            }
        });
        m.actAddBm.setOnClickListener(v -> {
            d.dismiss();
            toggleBookmark();
        });
        m.actSite.setOnClickListener(v -> {
            d.dismiss();
            showSiteInfo();
        });
        m.actPrint.setOnClickListener(v -> {
            d.dismiss();
            printPage();
        });
        m.actEngine.setOnClickListener(v -> {
            d.dismiss();
            Tab et = mgr.getActive();
            if (et != null && et.hasContent()) {
                handOffToEngine(et.url);
            }
        });
        m.actExport.setOnClickListener(v -> {
            d.dismiss();
            exportBookmarks();
        });
        m.actSettings.setOnClickListener(v -> {
            d.dismiss();
            startActivity(new Intent(this, SettingsActivity.class));
        });
        m.actExit.setOnClickListener(v -> {
            d.dismiss();
            saveSession();
            finishAffinity();
        });

        d.setContentView(m.getRoot());
        d.show();
    }

    private void toggleBookmark() {
        Tab t = mgr.getActive();
        if (t == null || !t.hasContent()) return;
        if (bookmarks.contains(t.url)) {
            bookmarks.remove(t.url);
            UiUtils.toast(this, getString(R.string.removed_bookmark));
        } else {
            bookmarks.add(t.title, t.url);
            UiUtils.toast(this, getString(R.string.added_bookmark));
        }
    }

    private void showZoomDialog() {
        String[] labels = new String[ZOOM_CHOICES.length];
        int selected = 0;
        for (int i = 0; i < ZOOM_CHOICES.length; i++) {
            labels[i] = ZOOM_CHOICES[i] + "%";
            if (ZOOM_CHOICES[i] == prefs.zoom()) selected = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.text_size)
                .setSingleChoiceItems(labels, selected, (d, which) -> {
                    prefs.setZoom(ZOOM_CHOICES[which]);
                    for (Tab x : mgr.allTabs()) x.applyZoom();
                    d.dismiss();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showSiteInfo() {
        Tab t = mgr.getActive();
        if (t == null || !t.hasContent()) return;
        String host = Uri.parse(t.url).getHost();
        new AlertDialog.Builder(this)
                .setTitle(R.string.site_info)
                .setMessage((OmniboxUtils.isSecure(t.url) ? getString(R.string.site_secure) : getString(R.string.site_insecure))
                        + "\n\n" + t.url)
                .setNeutralButton(R.string.copy_link, (d, w) -> {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("url", t.url));
                    UiUtils.toast(this, getString(R.string.copy_done));
                })
                .setNegativeButton(R.string.clear_site_cookies, (d, w) -> {
                    clearSiteCookies(t.url);
                    UiUtils.toast(this, getString(R.string.cookies_cleared));
                })
                .setPositiveButton(R.string.open, null)
                .show();
    }

    private void clearSiteCookies(String url) {
        try {
            CookieManager cm = CookieManager.getInstance();
            String cookie = cm.getCookie(url);
            if (cookie == null) return;
            String host = Uri.parse(url).getHost();
            for (String pair : cookie.split("; ")) {
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    String name = pair.substring(0, eq);
                    cm.setCookie(host, name + "=; Max-Age=0; Path=/");
                }
            }
        } catch (Exception ignored) { }
    }

    private void printPage() {
        Tab t = mgr.getActive();
        try {
            if (t != null && t.webView != null) {
                PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                pm.print("Quantanium page", t.webView.createPrintDocumentAdapter("quantanium-page"),
                        new PrintAttributes.Builder().build());
            }
        } catch (Exception e) {
            UiUtils.toast(this, getString(R.string.print_failed));
        }
    }

    private void saveMhtml() {
        Tab t = mgr.getActive();
        if (t == null || t.webView == null) return;
        File dir = getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (dir == null) dir = getFilesDir();
        File f = new File(dir, "quantanium-" + System.currentTimeMillis() + ".mhtml");
        t.webView.saveWebArchive(f.getAbsolutePath(), false, path -> {
            if (path != null) {
                Snackbar.make(b.mainRoot, getString(R.string.file_saved_fmt, f.getName()), Snackbar.LENGTH_LONG)
                        .setAction(R.string.share, v -> shareFile(f))
                        .show();
            } else {
                UiUtils.toast(this, getString(R.string.mhtml_failed));
            }
        });
    }

    private void shareFile(File f) {
        try {
            Uri uri = FileProvider.getUriForFile(this, "com.quantanium.browser.files", f);
            Intent s = new Intent(Intent.ACTION_SEND);
            s.setType("application/octet-stream");
            s.putExtra(Intent.EXTRA_STREAM, uri);
            s.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(s, getString(R.string.share)));
        } catch (Exception e) {
            UiUtils.toast(this, getString(R.string.blob_failed));
        }
    }

    private void exportBookmarks() {
        executor.execute(() -> {
            try {
                File f = BookmarkExporter.export(this, bookmarks);
                runOnUiThread(() -> {
                    Snackbar.make(b.mainRoot, getString(R.string.export_done_fmt, f.getName()), Snackbar.LENGTH_LONG)
                            .setAction(R.string.share, v -> shareFile(f))
                            .show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> UiUtils.toast(this, getString(R.string.export_failed)));
            }
        });
    }

    private void showHistoryList() {
        Tab t = mgr.getActive();
        if (t == null || t.webView == null) return;
        WebBackForwardList list = t.webView.copyBackForwardList();
        if (list.getSize() < 2) return;
        int cur = list.getCurrentIndex();
        String[] labels = new String[list.getSize()];
        for (int i = 0; i < list.getSize(); i++) {
            android.webkit.WebHistoryItem it = list.getItemAtIndex(i);
            String title = it.getTitle() == null || it.getTitle().isEmpty() ? it.getUrl() : it.getTitle();
            labels[i] = (i == cur ? "\u2022 " : "") + title;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.history)
                .setItems(labels, (d, which) -> t.webView.goBackOrForward(which - cur))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void showDialDialog(SpeedDialStore.Item edit) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = dp(20);
        box.setPadding(p, dp(8), p, 0);
        EditText etTitle = new EditText(this);
        etTitle.setHint(R.string.name);
        EditText etUrl = new EditText(this);
        etUrl.setHint(R.string.url);
        box.addView(etTitle);
        box.addView(etUrl);
        if (edit != null) {
            etTitle.setText(edit.title);
            etUrl.setText(edit.url);
        }
        AlertDialog.Builder ab = new AlertDialog.Builder(this)
                .setTitle(edit == null ? R.string.add_speed_dial : R.string.edit_speed_dial)
                .setView(box)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String title = etTitle.getText().toString().trim();
                    String url = etUrl.getText().toString().trim();
                    if (url.isEmpty()) return;
                    if (!url.contains("://")) url = "https://" + url;
                    if (title.isEmpty()) title = Uri.parse(url).getHost() == null ? url : Uri.parse(url).getHost();
                    if (edit == null) speedDial.add(title, url);
                    else speedDial.update(edit, title, url);
                    dialAdapter.reload(speedDial.all());
                })
                .setNegativeButton(R.string.cancel, null);
        if (edit != null) {
            ab.setNeutralButton(R.string.remove_speed_dial, (d, w) -> {
                speedDial.remove(edit.url);
                dialAdapter.reload(speedDial.all());
            });
        }
        ab.show();
    }

    // ---- back handling / lifecycle ----

    private void onBackHandled() {
        if (customView != null) {
            exitFullscreen();
            return;
        }
        if (b.findBar.getVisibility() == View.VISIBLE) {
            closeFind();
            return;
        }
        if (galleryOpen) {
            closeGallery();
            return;
        }
        if (b.omniboxEdit.hasFocus()) {
            b.omniboxEdit.clearFocus();
            return;
        }
        Tab t = mgr.getActive();
        if (t != null && t.webView != null && t.webView.canGoBack()) {
            t.webView.goBack();
            return;
        }
        List<Tab> list = mgr.listFor(t != null && t.isPrivate);
        if (list.size() > 1) {
            closeTabInternal(t, false);
            return;
        }
        long now = System.currentTimeMillis();
        if (now - exitArmedAt < 2000) {
            saveSession();
            finishAffinity();
        } else {
            exitArmedAt = now;
            UiUtils.toast(this, getString(R.string.press_back_again));
        }
    }

    private void saveSession() {
        getSharedPreferences("quantanium_data", MODE_PRIVATE).edit()
                .putString("session", mgr.serializeSession()).apply();
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        String url = null;
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            url = intent.getData().toString();
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (text != null && OmniboxUtils.isProbablyUrl(text)) url = text.trim();
        }
        if (url != null && !url.isEmpty()) {
            if (engineNavigate(url)) return;
            Tab t = mgr.create(this, false, null);
            t.navigate(this, url);
            showTab(t);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 7100) {
            android.webkit.ValueCallback<Uri[]> cb = pendingFileChooser;
            pendingFileChooser = null;
            if (cb == null) return;
            Uri[] out = null;
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                out = new Uri[]{data.getData()};
            }
            cb.onReceiveValue(out);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_WRITE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED
                    && pendingDownloadAction != null) {
                pendingDownloadAction.run();
            } else if (pendingDownloadAction != null) {
                UiUtils.toast(this, getString(R.string.download_permission_needed));
            }
            pendingDownloadAction = null;
        } else if (requestCode == REQ_MEDIA) {
            if (pendingWebPermission != null) {
                boolean granted = grantResults.length > 0
                        && grantResults[0] == PackageManager.PERMISSION_GRANTED;
                if (granted) pendingWebPermission.grant(pendingWebPermission.getResources());
                else pendingWebPermission.deny();
                pendingWebPermission = null;
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        for (Tab t : mgr.allTabs()) {
            if (t.webView != null) {
                t.applyZoom();
                t.applyNight();
            }
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveSession();
        AdblockEngine.get(this).flush();
    }

    @Override
    protected void onDestroy() {
        saveSession();
        super.onDestroy();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            mgr.trimMemory();
            if (galleryOpen) refreshGallery();
        }
    }

    private void hideError() {
        b.errorOverlay.setVisibility(View.GONE);
    }
}
