package com.quantanium.browser.ui;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.SwitchPreferenceCompat;

import com.quantanium.browser.App;
import com.quantanium.browser.R;
import com.quantanium.browser.core.AdblockEngine;
import com.quantanium.browser.data.HistoryStore;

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
    }
}
