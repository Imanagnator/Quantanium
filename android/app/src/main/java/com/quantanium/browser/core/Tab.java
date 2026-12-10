package com.quantanium.browser.core;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Bundle;
import android.os.Message;
import android.view.View;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebSettingsCompat;

import com.quantanium.browser.data.BrowserPreferences;
import com.quantanium.browser.data.HistoryStore;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.lang.ref.WeakReference;
import java.util.concurrent.atomic.AtomicLong;

/**
 * One browser tab. Owns an Android WebView when a page is loaded; start-page tabs
 * (no URL yet) have no WebView until the first navigation. This class is the seam
 * where the Quantanium engine library will plug in later: every engine-facing call
 * goes through methods here, not through raw WebView references in the UI.
 */
public final class Tab {
    public interface Host {
        void onUrlChanged(Tab tab, String url);
        void onTitleChanged(Tab tab, String title);
        void onProgress(Tab tab, int percent);
        void onIcon(Tab tab, Bitmap icon);
        void onDownloadRequest(Tab tab, String url, String ua, String contentDisposition, String mime, long len);
        void onMainFrameError(Tab tab, String failingUrl, CharSequence description);
        void onCrashed(Tab tab);
        void onFindResults(Tab tab, int active, int total);
        void onShowFileChooser(Tab tab, android.webkit.ValueCallback<Uri[]> cb, WebChromeClient.FileChooserParams params);
        void onGeolocation(Tab tab, String origin, GeolocationPermissions.Callback cb);
        void onWebPermission(Tab tab, PermissionRequest request);
        void onNewWindow(Tab tab, String url);
        void onWindowClose(Tab tab);
        void onBlobData(Tab tab, String base64, String name);
        void onBlobError(Tab tab);
        void onCustomView(Tab tab, View view, WebChromeClient.CustomViewCallback cb);
        void onHideCustomView(Tab tab);
    }

    public static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private static final AtomicLong ID_GEN = new AtomicLong(1);

    private static final String BLOB_JS =
            "(function(){var url=%URL%;var name=%NAME%;" +
            "var deliver=function(b64){if(window.QuantaniumBlob){QuantaniumBlob.onData(b64,name);}};" +
            "var fail=function(){if(window.QuantaniumBlob){QuantaniumBlob.onError();}};" +
            "try{if(url.indexOf('data:')===0){var i=url.indexOf(',');if(i<0){fail();return;}deliver(url.substring(i+1));}" +
            "else{fetch(url).then(function(r){return r.blob();}).then(function(b){" +
            "var fr=new FileReader();fr.onload=function(){var s=fr.result;var i=s.indexOf(',');deliver(i>=0?s.substring(i+1):s);};" +
            "fr.onerror=fail;fr.readAsDataURL(b);}).catch(fail);}}catch(e){fail();}})();";

    public long id = ID_GEN.getAndIncrement();
    public String url = "";
    public String title = "";
    public boolean isPrivate;
    public boolean desktop;
    public boolean pendingLoad;
    public WebView webView;
    public Bundle savedState;
    public Bitmap shot;
    public Bitmap favicon;

    private final Context appContext;
    private final BrowserPreferences prefs;
    private final AdblockEngine adblock;
    private final HistoryStore history;
    private Host host;

    public Tab(Context appContext, BrowserPreferences prefs, AdblockEngine adblock, HistoryStore history) {
        this.appContext = appContext.getApplicationContext();
        this.prefs = prefs;
        this.adblock = adblock;
        this.history = history;
        this.desktop = prefs.desktopDefault();
    }

    public void setHost(Host h) {
        this.host = h;
    }

    public boolean hasContent() {
        return url != null && !url.isEmpty();
    }

    // ---- lifecycle ----

    /** Creates the WebView, applies all privacy and rendering settings. */
    @SuppressLint("SetJavaScriptEnabled")
    public void resume(Context activityCtx) {
        if (webView != null) return;
        webView = new WebView(activityCtx);
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setTextZoom(prefs.zoom());
        applyUa();
        applyNight();

        android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(webView, !isPrivate);

        webView.setDownloadListener((u, ua, cd, mime, len) -> {
            if (host != null) host.onDownloadRequest(this, u, ua, cd, mime, len);
        });
        webView.addJavascriptInterface(new BlobBridge(this), "QuantaniumBlob");
        webView.setWebViewClient(buildClient());
        webView.setWebChromeClient(buildChrome());

        if (savedState != null) {
            webView.restoreState(savedState);
            savedState = null;
            if (hasContent()) webView.reload();
        } else if (hasContent()) {
            webView.loadUrl(applyUpgrades(url));
        }
    }

    /** Frees the WebView and keeps enough state (URL, back/forward list) to restore later. */
    public void suspend() {
        if (webView == null) return;
        try {
            Bundle b = new Bundle();
            webView.saveState(b);
            savedState = b;
        } catch (Exception ignored) { }
        webView.onPause();
        webView.destroy();
        webView = null;
        shot = null;
    }

    public void destroyCompletely() {
        if (webView != null) {
            webView.onPause();
            webView.destroy();
            webView = null;
        }
        savedState = null;
        shot = null;
        favicon = null;
    }

    public void navigate(Context activityCtx, String newUrl) {
        url = newUrl;
        pendingLoad = false;
        title = "";
        resume(activityCtx);
        if (webView != null) webView.loadUrl(applyUpgrades(newUrl));
    }

    public void reload() {
        if (webView != null) webView.reload();
    }

    public void stop() {
        if (webView != null) webView.stopLoading();
    }

    public void setDesktop(boolean d) {
        desktop = d;
        if (webView != null) {
            applyUa();
            webView.reload();
        }
    }

    public void applyZoom() {
        if (webView != null) webView.getSettings().setTextZoom(prefs.zoom());
    }

    public void applyNight() {
        if (webView == null) return;
        WebSettings s = webView.getSettings();
        boolean dark = prefs.webNight();
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(s, dark);
        } else {
            WebSettingsCompat.setForceDark(s, dark ? WebSettingsCompat.FORCE_DARK_ON : WebSettingsCompat.FORCE_DARK_OFF);
        }
    }

    private void applyUa() {
        if (webView == null) return;
        WebSettings s = webView.getSettings();
        if (desktop) {
            s.setUserAgentString(DESKTOP_UA);
        } else {
            s.setUserAgentString(WebSettings.getDefaultUserAgent(appContext));
        }
    }

    private String applyUpgrades(String u) {
        if (prefs.httpsUpgrade() && OmniboxUtils.upgradeable(u)) return u.replaceFirst("^http://", "https://");
        return u;
    }

    public void fetchBlob(String blobUrl, String fileName) {
        if (webView == null) return;
        try {
            String js = BLOB_JS.replace("%URL%", JSONObject.quote(blobUrl)).replace("%NAME%", JSONObject.quote(fileName));
            webView.evaluateJavascript(js, null);
        } catch (Exception ignored) { }
    }

    public void captureShot() {
        if (webView == null) {
            shot = null;
            return;
        }
        try {
            int w = webView.getWidth();
            int h = webView.getHeight();
            if (w <= 0 || h <= 0) return;
            Bitmap full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(full);
            webView.draw(c);
            int dw = 360;
            int dh = Math.max(1, h * dw / w);
            shot = Bitmap.createScaledBitmap(full, dw, dh, true);
            if (full != shot) full.recycle();
        } catch (Throwable t) {
            shot = null;
        }
    }

    // ---- external scheme handling ----

    private void openExternal(String u) {
        try {
            Intent i;
            if (u.startsWith("intent://")) {
                i = Intent.parseUri(u, Intent.URI_INTENT_SCHEME);
            } else {
                i = new Intent(Intent.ACTION_VIEW, Uri.parse(u));
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            appContext.startActivity(i);
        } catch (Exception ignored) { }
    }

    private WebViewClient buildClient() {
        return new WebViewClient() {

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme() == null ? "" : uri.getScheme();
                if (scheme.equals("http") || scheme.equals("https")) {
                    String u = uri.toString();
                    String upgraded = applyUpgrades(u);
                    if (!upgraded.equals(u)) {
                        view.loadUrl(upgraded);
                        return true;
                    }
                    return false;
                }
                if (scheme.equals("mailto") || scheme.equals("tel") || scheme.equals("geo")
                        || scheme.equals("market") || scheme.equals("intent") || scheme.equals("sms")) {
                    openExternal(uri.toString());
                    return true;
                }
                return true;
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (adblock.shouldBlock(request.getUrl().toString(), OmniboxUtils.displayUrl(url))) {
                    return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
                }
                return null;
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String u, boolean isReload) {
                url = u;
                if (!isPrivate && !isReload && (u.startsWith("http://") || u.startsWith("https://"))) {
                    String t = (title == null || title.isEmpty()) ? u : title;
                    history.add(u, t);
                }
                if (host != null) host.onUrlChanged(Tab.this, u);
            }

            @Override
            public void onPageStarted(WebView view, String u, Bitmap faviconBitmap) {
                url = u;
                if (host != null) host.onUrlChanged(Tab.this, u);
            }

            @Override
            public void onPageFinished(WebView view, String u) {
                if (host != null) host.onProgress(Tab.this, 100);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame() && host != null) {
                    host.onMainFrameError(Tab.this, request.getUrl().toString(), error.getDescription());
                }
            }

            @Override
            public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
                suspend();
                if (host != null) host.onCrashed(Tab.this);
                return true;
            }

            @Override
            public void onReceivedIcon(WebView view, Bitmap icon) {
                favicon = icon;
                if (host != null) host.onIcon(Tab.this, icon);
            }
        };
    }

    private WebChromeClient buildChrome() {
        return new WebChromeClient() {

            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (host != null) host.onProgress(Tab.this, newProgress);
            }

            @Override
            public void onReceivedTitle(WebView view, String t) {
                title = t == null ? "" : t;
                if (host != null) host.onTitleChanged(Tab.this, title);
            }

            @Override
            public void onShowCustomView(View v, CustomViewCallback callback) {
                if (host != null) host.onCustomView(Tab.this, v, callback);
            }

            @Override
            public void onHideCustomView() {
                if (host != null) host.onHideCustomView(Tab.this);
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message result) {
                final String[] captured = {null};
                WebView temp = new WebView(view.getContext());
                temp.setWebViewClient(new WebViewClient() {
                    @Override
                    public boolean shouldOverrideUrlLoading(WebView v, String u) {
                        captured[0] = u;
                        return true;
                    }
                });
                WebView.WebViewTransport transport = (WebView.WebViewTransport) result.obj;
                transport.setWebView(temp);
                result.sendToTarget();
                temp.post(() -> {
                    String u = captured[0];
                    if (u == null) u = temp.getUrl();
                    temp.destroy();
                    if (host != null && u != null && !u.isEmpty()) host.onNewWindow(Tab.this, u);
                });
                return true;
            }

            @Override
            public void onCloseWindow(WebView window) {
                if (host != null) host.onWindowClose(Tab.this);
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                if (host != null) host.onGeolocation(Tab.this, origin, callback);
            }

            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                if (host != null) host.onWebPermission(Tab.this, request);
            }

            @Override
            public boolean onShowFileChooser(WebView view, android.webkit.ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (host != null) {
                    host.onShowFileChooser(Tab.this, cb, params);
                    return true;
                }
                return false;
            }

            @Override
            public void onFindResultReceived(int activeMatchOrdinal, int numberOfMatches, boolean isDoneCounting) {
                if (host != null) host.onFindResults(Tab.this, activeMatchOrdinal, numberOfMatches);
            }
        };
    }

    /** JS bridge for blob:/data: downloads; only called by the blob-fetch script this tab itself injected. */
    static final class BlobBridge {
        private final WeakReference<Tab> tab;

        BlobBridge(Tab t) {
            this.tab = new WeakReference<>(t);
        }

        @JavascriptInterface
        public void onData(String base64, String name) {
            Tab t = tab.get();
            if (t != null && t.host != null) t.host.onBlobData(t, base64, name);
        }

        @JavascriptInterface
        public void onError() {
            Tab t = tab.get();
            if (t != null && t.host != null) t.host.onBlobError(t);
        }
    }
}
