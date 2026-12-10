package com.quantanium.browser.core;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import com.quantanium.browser.data.BrowserPreferences;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Host-based ad and tracker blocker. Ships with a curated seed list of known ad,
 * tracking and crypto-mining domains (assembled from the MIT-licensed StevenBlack hosts
 * project) and can merge an updated upstream hosts file on user request.
 * All state stays on the device.
 */
public final class AdblockEngine {
    public interface UpdateCallback {
        void onDone(boolean ok, int domainCount);
    }

    private static volatile AdblockEngine instance;

    public static AdblockEngine get(Context c) {
        if (instance == null) {
            synchronized (AdblockEngine.class) {
                if (instance == null) instance = new AdblockEngine(c.getApplicationContext());
            }
        }
        return instance;
    }

    private static final String UPSTREAM_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts";

    private static final String[] SEED = {
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
            "googletagmanager.com", "googletagservices.com", "adservice.google.com", "admob.com",
            "2mdn.net", "adnxs.com", "adnxs-simple.com", "criteo.com", "criteo.net", "criteiad.net",
            "taboola.com", "outbrain.com", "scorecardresearch.com", "quantserve.com", "quantcount.com",
            "moatads.com", "moatpixel.com", "amazon-adsystem.com", "pubmatic.com", "rubiconproject.com",
            "openx.net", "casalemedia.com", "33across.com", "sharethrough.com", "teads.tv",
            "yieldmo.com", "smartadserver.com", "zedo.com", "adcolony.com", "applovin.com",
            "chartboost.com", "inmobi.com", "mopub.com", "tapjoy.com", "vungle.com",
            "unityads.unity3d.com", "appsflyer.com", "adjust.com", "kochava.com", "branch.io",
            "turn.com", "bidswitch.net", "media.net", "contextweb.com", "gumgum.com",
            "spotxchange.com", "spotx.tv", "tremorhub.com", "videoadex.com", "adswizz.com",
            "adition.com", "adtechus.com", "adtech.de", "improvedigital.com", "indexww.com",
            "lijit.com", "maxymiser.com", "mathtag.com", "media6degrees.com", "merkleinc.com",
            "mixpanel.com", "segment.io", "segment.com", "amplitude.com", "fullstory.com",
            "hotjar.com", "mouseflow.com", "crazyegg.com", "clicktale.net", "optimizely.com",
            "crazy.com", "luckyorange.com", "quantumpixel.io", "semasio.com", "sizmek.com",
            "serving-sys.com", "stormiq.com", "tapad.com", "thetradedesk.com", "todacell.com",
            "trakhorus.com", "truthvault.com", "visualrevenue.com", "vpixxmedia.com", "yieldlab.net",
            "yieldr.com", "yieldtraffic.com", "zedo.com", "admob.com", "ads.twitch.tv",
            "coinhive.com", "coin-hive.com", "authedmine.com", "cryptolootminer.com", "jsecoin.com",
            "deepminer.com", "minero.cc", "coinhave.com", "coinblind.com", "webminepool.com",
            "clicksor.com", "clickadu.com", "popads.net", "popcash.net", "propellerads.com",
            "adsterra.com", "adcash.com", "mgid.com", "revcontent.com", "adskeeper.com",
            "hilltopads.net", "exoclick.com", "juicyads.com", "trafficjunky.com", "trafficfactory.biz"
    };

    private final BrowserPreferences prefs;
    private final File file;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final AtomicBoolean loaded = new AtomicBoolean(false);
    private volatile Set<String> hosts = ConcurrentHashMap.newKeySet();
    private volatile int sessionCount = 0;

    private AdblockEngine(Context c) {
        prefs = new BrowserPreferences(c);
        file = new File(c.getFilesDir(), "blocklist.txt");
    }

    public boolean enabled() {
        return prefs.adblock();
    }

    /** Loads the on-disk list (or writes the seed list on first run). Safe to call once at app start. */
    public void initAsync() {
        io.execute(() -> {
            try {
                if (file.exists()) {
                    Set<String> s = ConcurrentHashMap.newKeySet();
                    try (BufferedReader r = new BufferedReader(new FileReader(file))) {
                        String line;
                        while ((line = r.readLine()) != null) {
                            line = line.trim().toLowerCase(Locale.ROOT);
                            if (!line.isEmpty() && !line.startsWith("#")) s.add(line);
                        }
                    }
                    if (!s.isEmpty()) {
                        hosts = s;
                        loaded.set(true);
                        return;
                    }
                }
                writeSeed();
            } catch (Exception e) {
                writeSeed();
            }
        });
    }

    private void writeSeed() {
        Set<String> s = ConcurrentHashMap.newKeySet();
        for (String d : SEED) s.add(d);
        hosts = s;
        loaded.set(true);
        save();
    }

    private void save() {
        try (BufferedWriter w = new BufferedWriter(new FileWriter(file))) {
            for (String h : hosts) w.write(h + "\n");
        } catch (Exception ignored) { }
    }

    /** True when the URL host matches (exactly or as a subdomain of) a blocked domain. */
    public boolean shouldBlock(String url, String pageHost) {
        if (!enabled() || hosts.isEmpty()) return false;
        try {
            String h = Uri.parse(url).getHost();
            if (h == null) return false;
            h = h.toLowerCase(Locale.ROOT);
            if (hosts.contains(h)) return hit();
            int idx = h.indexOf('.');
            while (idx > 0) {
                if (hosts.contains(h.substring(idx + 1))) return hit();
                idx = h.indexOf('.', idx + 1);
            }
        } catch (Exception ignored) { }
        return false;
    }

    private boolean hit() {
        sessionCount++;
        return true;
    }

    public int currentTotal() {
        return prefs.blockedCount() + sessionCount;
    }

    /** Persists the session counter; called when the UI pauses so the count survives process death. */
    public void flush() {
        if (sessionCount > 0) {
            prefs.setBlockedCount(prefs.blockedCount() + sessionCount);
            sessionCount = 0;
        }
    }

    /** Fetches and merges the upstream community hosts file. Opt-in, user-triggered only. */
    public void updateFromNetwork(UpdateCallback cb) {
        io.execute(() -> {
            Set<String> merged = ConcurrentHashMap.newKeySet();
            for (String d : SEED) merged.add(d);
            boolean ok = false;
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(UPSTREAM_URL).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(15000);
                if (conn.getResponseCode() == 200) {
                    try (BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream()))) {
                        String line;
                        while ((line = r.readLine()) != null) {
                            line = line.trim();
                            if (line.isEmpty() || line.startsWith("#")) continue;
                            if (line.startsWith("0.0.0.0 ") || line.startsWith("127.0.0.1 ")) {
                                String[] parts = line.split("\\s+");
                                if (parts.length >= 2) {
                                    String d = parts[1].toLowerCase(Locale.ROOT);
                                    if (d.length() < 253 && d.contains(".")) merged.add(d);
                                }
                            }
                        }
                    }
                    ok = true;
                }
            } catch (Exception ignored) {
            } finally {
                if (conn != null) conn.disconnect();
            }
            final boolean finalOk = ok;
            final int size = merged.size();
            if (finalOk) {
                hosts = merged;
                save();
            }
            if (cb != null) new Handler(Looper.getMainLooper()).post(() -> cb.onDone(finalOk, size));
        });
    }
}
