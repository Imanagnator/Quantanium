// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.quantanium.browser.bridge;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import androidx.annotation.Nullable;
import com.quantanium.browser.api.ExtensionsApi;
import com.quantanium.browser.api.NavigationApi;
import com.quantanium.browser.api.QuantaniumCore;
import com.quantanium.browser.api.Subscription;
import com.quantanium.browser.api.TabInfo;
import com.quantanium.browser.api.TabsApi;
import org.chromium.base.ActivityState;
import org.chromium.base.ApplicationStatus;
import org.chromium.base.ContextUtils;
import org.chromium.base.task.PostTask;
import org.chromium.base.task.TaskTraits;
import org.chromium.chrome.browser.app.ChromeActivity;
import org.chromium.chrome.browser.document.ChromeLauncherActivity;
import org.chromium.chrome.browser.homepage.HomepageManager;
import org.chromium.chrome.browser.tab.Tab;
import org.chromium.chrome.browser.tab.TabLaunchType;
import org.chromium.chrome.browser.tab.TabSelectionType;
import org.chromium.chrome.browser.tabmodel.TabClosureParams;
import org.chromium.chrome.browser.tabmodel.TabModel;
import org.chromium.chrome.browser.tabmodel.TabModelObserver;
import org.chromium.chrome.browser.tabmodel.TabModelSelector;
import org.chromium.chrome.browser.tabmodel.TabModelUtils;
import org.chromium.chrome.browser.toolbar.menu_button.MenuButton;
import org.chromium.chrome.browser.ui.appmenu.AppMenuButtonHelper;
import org.chromium.content_public.browser.LoadUrlParams;
import org.chromium.url.GURL;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

final class CoreImpl implements QuantaniumCore {
  private final TabsBridge mTabs = new TabsBridge();
  private final NavigationBridge mNavigation = new NavigationBridge();
  private final ExtensionsApi mExtensions = new ExtensionsImpl();
  private volatile WeakReference<ChromeActivity> mActiveActivity = new WeakReference<>(null);
  private final CopyOnWriteArrayList<Runnable> mActivityAttachedCallbacks =
      new CopyOnWriteArrayList<>();

  CoreImpl() {
    ApplicationStatus.registerStateListenerForAllActivities(
        (activity, newState) -> {
          if (!(activity instanceof ChromeActivity chrome)) {
            return;
          }
          if (newState == ActivityState.RESUMED || newState == ActivityState.STARTED) {
            setActiveActivity(chrome);
          } else if (newState == ActivityState.DESTROYED) {
            ChromeActivity current = mActiveActivity.get();
            if (current == chrome) {
              mActiveActivity = new WeakReference<>(null);
            }
          }
        });
  }

  void setActiveActivity(ChromeActivity activity) {
    if (activity == null) {
      return;
    }
    mActiveActivity = new WeakReference<>(activity);
    for (Runnable cb : mActivityAttachedCallbacks) {
      cb.run();
    }
  }

  private ChromeActivity resolveChromeActivity() {
    ChromeActivity current = mActiveActivity.get();
    if (current != null && !current.isDestroyed() && !current.isFinishing()) {
      return current;
    }
    Activity focused = ApplicationStatus.getLastTrackedFocusedActivity();
    if (focused instanceof ChromeActivity chrome
        && !chrome.isDestroyed()
        && !chrome.isFinishing()) {
      mActiveActivity = new WeakReference<>(chrome);
      return chrome;
    }
    for (Activity a : ApplicationStatus.getRunningActivities()) {
      if (a instanceof ChromeActivity chrome
          && !chrome.isDestroyed()
          && !chrome.isFinishing()) {
        mActiveActivity = new WeakReference<>(chrome);
        return chrome;
      }
    }
    return null;
  }

  @Override
  public boolean isIncognitoSelected() {
    TabModelSelector selector = resolveSelector();
    return selector != null && selector.isIncognitoSelected();
  }

  private TabModelSelector resolveSelector() {
    ChromeActivity activity = resolveChromeActivity();
    if (activity == null) {
      return null;
    }
    try {
      return activity.getTabModelSelectorSupplier().get();
    } catch (Throwable ignored) {
      return null;
    }
  }

  private Tab resolveActiveTab() {
    TabModelSelector selector = resolveSelector();
    if (selector != null) {
      Tab t = selector.getCurrentTab();
      if (t != null) {
        return t;
      }
    }
    ChromeActivity activity = resolveChromeActivity();
    return activity == null ? null : activity.getActivityTab();
  }

  private static String normalizeUrlOrSearch(String input) {
    String trimmed = input == null ? "" : input.trim();
    if (trimmed.isEmpty()) {
      return "chrome://newtab";
    }
    if (trimmed.contains("://")
        || trimmed.startsWith("chrome:")
        || trimmed.startsWith("about:")
        || trimmed.startsWith("data:")
        || trimmed.startsWith("javascript:")) {
      return trimmed;
    }
    if (!trimmed.contains(" ") && trimmed.contains(".")) {
      return "https://" + trimmed;
    }
    return "https://duckduckgo.com/?q=" + Uri.encode(trimmed);
  }

  @Override
  public TabsApi tabs() {
    return mTabs;
  }

  @Override
  public NavigationApi navigation() {
    return mNavigation;
  }

  @Override
  public ExtensionsApi extensions() {
    return mExtensions;
  }

  @Override
  public void showAppMenu() {
    PostTask.runOrPostTask(
        TaskTraits.UI_DEFAULT,
        () -> {
          ChromeActivity activity = resolveChromeActivity();
          if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
          }
          // The native menu button carries an AppMenuButtonHelper as its touch
          // listener (see MenuButton#setAppMenuButtonHelper). Triggering the
          // helper's enter-key path is exactly what the toolbar's own keyboard
          // handling does, so the real Chromium app menu opens.
          View button = activity.findViewById(org.chromium.chrome.R.id.menu_button);
          if (button == null || !button.isShown()) {
            return;
          }
          // The helper is stored in a private MenuButton field and the SDK has
          // no getter for a view's touch listener, so it is only reachable via
          // the Quantanium patch that adds MenuButton#getAppMenuButtonHelper().
          AppMenuButtonHelper helper =
              button instanceof MenuButton
                  ? ((MenuButton) button).getAppMenuButtonHelper()
                  : null;
          if (helper != null) {
            helper.onEnterKeyPress(button);
          } else {
            button.performClick();
          }
        });
  }

  private final class TabsBridge implements TabsApi {
    @Override
    public List<TabInfo> list(boolean incognito) {
      TabModelSelector selector = resolveSelector();
      if (selector == null) {
        return Collections.emptyList();
      }
      TabModel model = selector.getModel(incognito);
      if (model == null) {
        return Collections.emptyList();
      }
      Tab activeTab = selector.getCurrentTab();
      int activeId = activeTab == null ? Tab.INVALID_TAB_ID : activeTab.getId();
      int count = model.getCount();
      List<TabInfo> items = new ArrayList<>(count);
      for (int i = 0; i < count; i++) {
        Tab tab = model.getTabAt(i);
        if (tab == null) {
          continue;
        }
        String url = tab.getUrl() != null ? tab.getUrl().getSpec() : "";
        String title = tab.getTitle() != null ? tab.getTitle() : "";
        items.add(
            new TabInfo(
                tab.getId(),
                url,
                title,
                tab.isIncognitoBranded(),
                tab.getId() == activeId));
      }
      return items;
    }

    @Override
    public void openNew(String url, boolean incognito) {
      String target = normalizeUrlOrSearch(url);
      PostTask.runOrPostTask(
          TaskTraits.UI_DEFAULT,
          () -> {
            TabModelSelector selector = resolveSelector();
            if (selector != null) {
              selector.selectModel(incognito);
              selector.openNewTab(
                  new LoadUrlParams(target),
                  TabLaunchType.FROM_CHROME_UI,
                  selector.getCurrentTab(),
                  incognito);
              return;
            }
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(target));
            intent.setClassName(
                ContextUtils.getApplicationContext(), ChromeLauncherActivity.class.getName());
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ContextUtils.getApplicationContext().startActivity(intent);
          });
    }

    @Override
    public void activate(int tabId) {
      PostTask.runOrPostTask(
          TaskTraits.UI_DEFAULT,
          () -> {
            TabModelSelector selector = resolveSelector();
            if (selector == null) {
              return;
            }
            Tab tab = selector.getTabById(tabId);
            if (tab == null) {
              return;
            }
            selector.selectModel(tab.isIncognitoBranded());
            TabModelUtils.selectTabById(selector, tabId, TabSelectionType.FROM_USER);
          });
    }

    @Override
    public void close(int tabId) {
      PostTask.runOrPostTask(
          TaskTraits.UI_DEFAULT,
          () -> {
            TabModelSelector selector = resolveSelector();
            if (selector == null) {
              return;
            }
            Tab tab = selector.getTabById(tabId);
            if (tab == null) {
              return;
            }
            TabModel model = selector.getModel(tab.isIncognitoBranded());
            if (model != null) {
              model.getTabRemover().closeTabs(TabClosureParams.closeTab(tab).build(), false);
            }
          });
    }

    @Override
    public void showTabSwitcher() {
      PostTask.runOrPostTask(
          TaskTraits.UI_DEFAULT,
          () -> {
            ChromeActivity activity = resolveChromeActivity();
            if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
              return;
            }
            // The toolbar's ToggleTabStackButton carries Chromium's real tab
            // switcher click handler (ToggleTabStackButtonCoordinator wires it
            // with setOnClickListener), so performing its click opens exactly
            // the same native tab switcher the toolbar button opens.
            View button = activity.findViewById(org.chromium.chrome.R.id.tab_switcher_button);
            if (button != null && button.isShown()) {
              button.performClick();
            }
          });
    }

    @Override
    public Subscription observe(Runnable onChange) {
      if (onChange == null) {
        return () -> {};
      }
      final AtomicBoolean disposed = new AtomicBoolean(false);
      Runnable notifyUi =
          () -> {
            if (disposed.get()) {
              return;
            }
            PostTask.postTask(
                TaskTraits.UI_DEFAULT,
                () -> {
                  if (!disposed.get()) {
                    onChange.run();
                  }
                });
          };
      TabModelObserver observer =
          new TabModelObserver() {
            @Override
            public void didAddTab(
                Tab tab, int type, int creationState, boolean markedForSelection) {
              notifyUi.run();
            }

            @Override
            public void didSelectTab(Tab tab, int type, int lastId) {
              notifyUi.run();
            }

            @Override
            public void tabRemoved(Tab tab) {
              notifyUi.run();
            }

            @Override
            public void onFinishingTabClosure(Tab tab, int closingSource) {
              notifyUi.run();
            }

            @Override
            public void tabClosureUndone(Tab tab) {
              notifyUi.run();
            }

            @Override
            public void restoreCompleted() {
              notifyUi.run();
            }
          };

      final List<TabModel> attachedModels = new ArrayList<>();
      Runnable attachIfNeeded =
          () -> {
            if (disposed.get()) {
              return;
            }
            TabModelSelector selector = resolveSelector();
            if (selector == null) {
              return;
            }
            for (TabModel m : selector.getModels()) {
              if (!attachedModels.contains(m)) {
                m.addObserver(observer);
                attachedModels.add(m);
              }
            }
          };

      mActivityAttachedCallbacks.add(attachIfNeeded);
      PostTask.runOrPostTask(TaskTraits.UI_DEFAULT, attachIfNeeded);

      return () -> {
        if (!disposed.compareAndSet(false, true)) {
          return;
        }
        mActivityAttachedCallbacks.remove(attachIfNeeded);
        PostTask.runOrPostTask(
            TaskTraits.UI_DEFAULT,
            () -> {
              for (TabModel m : attachedModels) {
                m.removeObserver(observer);
              }
              attachedModels.clear();
            });
      };
    }
  }

  private final class NavigationBridge implements NavigationApi {
    @Override
    public void loadUrl(String url) {
      String target = normalizeUrlOrSearch(url);
      PostTask.runOrPostTask(
          TaskTraits.UI_DEFAULT,
          () -> {
            Tab tab = resolveActiveTab();
            if (tab != null) {
              tab.loadUrl(new LoadUrlParams(target));
            } else {
              mTabs.openNew(target, false);
            }
          });
    }

    @Override
    public void back() {
      PostTask.runOrPostTask(
          TaskTraits.UI_DEFAULT,
          () -> {
            Tab tab = resolveActiveTab();
            if (tab != null && tab.canGoBack()) {
              tab.goBack();
            }
          });
    }

    @Override
    public void forward() {
      PostTask.runOrPostTask(
          TaskTraits.UI_DEFAULT,
          () -> {
            Tab tab = resolveActiveTab();
            if (tab != null && tab.canGoForward()) {
              tab.goForward();
            }
          });
    }

    @Override
    public void home() {
      PostTask.runOrPostTask(
          TaskTraits.UI_DEFAULT,
          () -> {
            Tab tab = resolveActiveTab();
            String target = homepageUrl(tab);
            if (tab != null) {
              tab.loadUrl(new LoadUrlParams(target));
            } else {
              mTabs.openNew(target, false);
            }
          });
    }

    /**
     * Resolves the URL the bottom-bar Home control should open: the user's
     * configured homepage when one is set, otherwise the New Tab Page. Falls
     * back to the NTP when native state is not reachable yet, so the control
     * always does something sensible.
     */
    private static String homepageUrl(@Nullable Tab tab) {
      try {
        GURL gurl =
            HomepageManager.getInstance()
                .getHomepageGurl(tab != null && tab.isIncognitoBranded());
        if (gurl.isValid() && !gurl.isEmpty()) {
          return gurl.getSpec();
        }
      } catch (Throwable ignored) {
        // Native may not be ready yet; fall back to the NTP below.
      }
      return "chrome://newtab";
    }

    @Override
    public void reload() {
      PostTask.runOrPostTask(
          TaskTraits.UI_DEFAULT,
          () -> {
            Tab tab = resolveActiveTab();
            if (tab != null) {
              tab.reload();
            }
          });
    }

    @Override
    public void stop() {
      PostTask.runOrPostTask(
          TaskTraits.UI_DEFAULT,
          () -> {
            Tab tab = resolveActiveTab();
            if (tab != null) {
              tab.stopLoading();
            }
          });
    }

    @Override
    public boolean canGoBack() {
      Tab tab = resolveActiveTab();
      return tab != null && tab.canGoBack();
    }

    @Override
    public boolean canGoForward() {
      Tab tab = resolveActiveTab();
      return tab != null && tab.canGoForward();
    }

    @Override
    public String currentUrl() {
      Tab tab = resolveActiveTab();
      return (tab != null && tab.getUrl() != null) ? tab.getUrl().getSpec() : "";
    }

    @Override
    public String currentTitle() {
      Tab tab = resolveActiveTab();
      return (tab != null && tab.getTitle() != null) ? tab.getTitle() : "";
    }
  }
}
