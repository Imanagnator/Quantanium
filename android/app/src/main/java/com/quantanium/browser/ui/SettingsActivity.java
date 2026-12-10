package com.quantanium.browser.ui;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceDataStore;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.SwitchPreferenceCompat;

import com.quantanium.browser.App;
import com.quantanium.browser.R;
import com.quantanium.browser.core.AdblockEngine;
import com.quantanium.browser.core.EngineLink;
import com.quantanium.browser.data.BrowserPreferences;
import com.quantanium.browser.data.HistoryStore;

import java.util.Set;

import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebView;

/** Settings: theme, search, ad blocker, HTTPS upgrade, clear-data, about. Backed by androidx.preference. */
public class SettingsActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        App.applyTheme(this);
        super.onCreate(savedInstanceState);
        getSupportFragmentManager().beginTransaction()
                .replace(android.R.id.content, new PrefFragment())
                .commit();
    }

    public static final class PrefFragment extends PreferenceFragmentCompat {

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            // Route androidx.preference persistence into the app's own settings
            // file so BrowserPreferences (and the browser) actually sees changes.
            getPreferenceManager().setPreferenceDataStore(
                    new AppPrefStore(BrowserPreferences.store(requireContext())));
            setPreferencesFromResource(R.xml.preferences, rootKey);

            Preference theme = findPreference("pref_theme");
            if (theme != null) {
                theme.setOnPreferenceChangeListener((p, v) -> {
                    if (getActivity() != null) getActivity().recreate();
                    return true;
                });
            }

            Preference update = findPreference("pref_update_filters");
            if (update != null) {
                update.setSummary(getString(R.string.blocked_count_fmt,
                        AdblockEngine.get(requireContext()).currentTotal()));
                update.setOnPreferenceClickListener(p -> {
                    p.setSummary(R.string.updating_filters);
                    AdblockEngine.get(requireContext()).updateFromNetwork((ok, count) -> {
                        if (!isAdded()) return;
                        if (ok) {
                            p.setSummary(getString(R.string.filters_updated_fmt, count));
                            UiUtils.toast(requireContext(), getString(R.string.filters_updated_fmt, count));
                        } else {
                            p.setSummary(getString(R.string.filters_update_failed));
                            UiUtils.toast(requireContext(), getString(R.string.filters_update_failed));
                        }
                    });
                    return true;
                });
            }

            Preference clearHistory = findPreference("pref_clear_history");
            if (clearHistory != null) {
                clearHistory.setOnPreferenceClickListener(p -> {
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                            .setTitle(R.string.clear_history)
                            .setMessage(R.string.clear_history_confirm)
                            .setPositiveButton(R.string.save, (d, w) -> {
                                new HistoryStore(requireContext()).clear();
                                UiUtils.toast(requireContext(), getString(R.string.data_cleared));
                            })
                            .setNegativeButton(R.string.cancel, null)
                            .show();
                    return true;
                });
            }

            Preference clearCookies = findPreference("pref_clear_cookies");
            if (clearCookies != null) {
                clearCookies.setOnPreferenceClickListener(p -> {
                    CookieManager.getInstance().removeAllCookies(v -> UiUtils.toast(requireContext(),
                            getString(R.string.data_cleared)));
                    return true;
                });
            }

            Preference clearCache = findPreference("pref_clear_cache");
            if (clearCache != null) {
                clearCache.setOnPreferenceClickListener(p -> {
                    WebStorage.getInstance().deleteAllData();
                    WebView wv = new WebView(requireContext());
                    wv.clearCache(true);
                    wv.destroy();
                    UiUtils.toast(requireContext(), getString(R.string.data_cleared));
                    return true;
                });
            }

            Preference version = findPreference("pref_version");
            if (version != null) {
                try {
                    version.setSummary(requireContext().getPackageManager()
                            .getPackageInfo(requireContext().getPackageName(), 0).versionName);
                } catch (Exception e) {
                    version.setSummary("1.0.0-ui");
                }
            }

            // Quantanium engine: detect the installed engine APK and gate the
            // hand-off mode on it. Tapping the entry re-detects and opens the
            // engine app; the switch enables routing new navigations to it.
            Preference engineDetect = findPreference("pref_engine_detect");
            SwitchPreferenceCompat engineMode = findPreference("pref_engine_mode");
            refreshEngineDetect(engineDetect, EngineLink.detect(requireContext()));
            if (engineMode != null) {
                engineMode.setEnabled(engineDetect != null
                        && EngineLink.detect(requireContext()) != null);
                if (!engineMode.isEnabled()) engineMode.setChecked(false);
            }
            if (engineDetect != null) {
                engineDetect.setOnPreferenceClickListener(p -> {
                    EngineLink.Info fresh = EngineLink.detect(requireContext());
                    refreshEngineDetect(p, fresh);
                    if (fresh == null) {
                        if (engineMode != null) {
                            engineMode.setEnabled(false);
                            engineMode.setChecked(false);
                        }
                        UiUtils.toast(requireContext(), getString(R.string.engine_not_installed));
                    } else {
                        if (engineMode != null) engineMode.setEnabled(true);
                        Intent open = EngineLink.launchIntent(requireContext(), fresh);
                        if (open != null) startActivity(open);
                    }
                    return true;
                });
            }
            if (engineMode != null) {
                engineMode.setOnPreferenceChangeListener((p, v) -> {
                    boolean want = (Boolean) v;
                    if (want && EngineLink.detect(requireContext()) == null) {
                        UiUtils.toast(requireContext(), getString(R.string.engine_not_installed));
                        return false;
                    }
                    return true;
                });
            }

            Preference licenses = findPreference("pref_licenses");
            if (licenses != null) {
                licenses.setOnPreferenceClickListener(p -> {
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                            .setTitle(R.string.licenses)
                            .setMessage(getString(R.string.licenses_text))
                            .setPositiveButton(android.R.string.ok, null)
                            .show();
                    return true;
                });
            }
        }

        private void refreshEngineDetect(Preference p, EngineLink.Info engine) {
            if (p == null) return;
            if (engine == null) {
                p.setSummary(R.string.engine_not_installed);
            } else {
                p.setSummary(getString(R.string.engine_installed_fmt, EngineLink.describe(engine)));
            }
        }
    }

    /** Routes androidx.preference persistence into the app's own settings file
     *  (BrowserPreferences.FILE). Without this bridge every switch and list on
     *  this screen wrote to androidx' default preferences file while the browser
     *  read quantanium_prefs, silently discarding all user choices. */
    private static final class AppPrefStore extends PreferenceDataStore {
        private final SharedPreferences sp;

        AppPrefStore(SharedPreferences sp) {
            this.sp = sp;
        }

        @Override public boolean getBoolean(String key, boolean defValue) { return sp.getBoolean(key, defValue); }
        @Override public void putBoolean(String key, boolean value) { sp.edit().putBoolean(key, value).apply(); }
        @Override public int getInt(String key, int defValue) { return sp.getInt(key, defValue); }
        @Override public void putInt(String key, int value) { sp.edit().putInt(key, value).apply(); }
        @Override public long getLong(String key, long defValue) { return sp.getLong(key, defValue); }
        @Override public void putLong(String key, long value) { sp.edit().putLong(key, value).apply(); }
        @Override public float getFloat(String key, float defValue) { return sp.getFloat(key, defValue); }
        @Override public void putFloat(String key, float value) { sp.edit().putFloat(key, value).apply(); }
        @Override public String getString(String key, String defValue) { return sp.getString(key, defValue); }
        @Override public void putString(String key, String value) { sp.edit().putString(key, value).apply(); }
        @Override public Set<String> getStringSet(String key, Set<String> defValues) { return sp.getStringSet(key, defValues); }
        @Override public void putStringSet(String key, Set<String> values) { sp.edit().putStringSet(key, values).apply(); }
    }
}
