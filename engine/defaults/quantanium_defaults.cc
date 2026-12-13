// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

#include "quantanium/defaults/quantanium_defaults.h"

#include <iterator>
#include <set>
#include <string>
#include <string_view>
#include <utility>
#include <vector>

#include "build/build_config.h"
#include "base/base_switches.h"
#include "base/command_line.h"
#include "base/strings/string_split.h"
#include "base/strings/string_util.h"
#include "base/values.h"
#include "chrome/browser/preloading/preloading_prefs.h"
#include "chrome/common/pref_names.h"
#include "components/autofill/core/common/autofill_prefs.h"
#include "components/content_settings/core/browser/cookie_settings.h"
#include "components/content_settings/core/browser/website_settings_info.h"
#include "components/content_settings/core/browser/website_settings_registry.h"
#include "components/content_settings/core/common/content_settings.h"
#include "components/content_settings/core/common/content_settings_types.h"
#include "components/content_settings/core/common/pref_names.h"
#include "components/embedder_support/pref_names.h"
#include "components/metrics/metrics_pref_names.h"
#include "components/password_manager/core/common/password_manager_pref_names.h"
#include "components/payments/core/payment_prefs.h"
#include "components/pref_registry/pref_registry_syncable.h"
#include "components/prefs/pref_registry.h"
#include "components/prefs/pref_registry_simple.h"
#include "components/prefs/pref_store.h"
#include "components/safe_browsing/core/common/safe_browsing_prefs.h"

namespace quantanium {
namespace {

constexpr char kFeaturesOffSwitch[] = "quantanium-features-off";

constexpr const char* kFeaturesDisabledByDefault[] = {
    "AbusiveOriginNotificationPermissionRevocation",
    "AimEnabled",
    "AutofillServerCommunication",
    "BrowsingTopics",
    "ConversionMeasurement",
    "Glic",
    "InterestFeedV2",
    "MediaDrmPreprovisioning",
    "NTPPopularSitesBakedInContent",
    "NetworkTimeServiceQuerying",
    "OptimizationHints",
    "OptimizationHintsFetchingSRP",
    "OptimizationTargetPrediction",
    "SafetyHub",
    "SafetyHubThreeDotDetails",
};

constexpr const char* kFeaturesEnabledByDefault[] = {
    "AndroidDevToolsFrontend",
    "CertificateTransparencyAskBeforeEnabling",
    "GlobalPrivacyControlApi",
    "HstsTopLevelNavigationsOnly",
    "LocalNetworkAccessChecksWebRTC",
    "LocalNetworkAccessChecksWebSockets",
    "LocalNetworkAccessChecksWebTransport",
    "OmniboxSiteSearch",
    "OriginKeyedProcessesByDefault",
    "PartitionConnectionsByNetworkIsolationKey",
    "SitePerProcess",
    "SplitCacheByIncludeCredentials",
    "SplitCacheByNetworkIsolationKey",
    "SplitCodeCacheByNetworkIsolationKey",
    "StrictOriginIsolation",
};

void CollectFeatureNames(const std::string& list, std::set<std::string>* names) {
  for (std::string_view entry : base::SplitStringPiece(
           list, ",", base::TRIM_WHITESPACE, base::SPLIT_WANT_NONEMPTY)) {
    if (entry.front() == '*') {
      entry.remove_prefix(1);
    }
    names->insert(std::string(entry.substr(0, entry.find_first_of("<:"))));
  }
}

bool IsValidFeatureToken(std::string_view name) {
  if (name.empty() || name.size() > 100) {
    return false;
  }
  for (char c : name) {
    if (!base::IsAsciiAlphaNumeric(c)) {
      return false;
    }
  }
  return true;
}

std::string AppendUniqueFeatures(std::string list,
                                 const std::vector<std::string>& candidates,
                                 const std::set<std::string>& taken) {
  for (const std::string& name : candidates) {
    if (taken.contains(name.substr(0, name.find(':')))) {
      continue;
    }
    if (!list.empty()) {
      list += ',';
    }
    list += name;
  }
  return list;
}

void OverrideDefaultPref(PrefRegistry* registry,
                         std::string_view name,
                         base::Value value) {
  const base::Value* current = nullptr;
  if (!registry->defaults()->GetValue(name, &current) || !current ||
      current->type() != value.type()) {
    return;
  }
  registry->SetDefaultPrefValue(name, std::move(value));
}

void OverrideContentSetting(PrefRegistry* registry,
                            ContentSettingsType type,
                            ContentSetting setting) {
  const content_settings::WebsiteSettingsInfo* info =
      content_settings::WebsiteSettingsRegistry::GetInstance()->Get(type);
  if (!info) {
    return;
  }
  OverrideDefaultPref(registry, info->default_value_pref_name(),
                      base::Value(static_cast<int>(setting)));
}

}  // namespace

void ApplyFeatureDefaults(base::CommandLine* command_line) {
  const std::string enabled =
      command_line->GetSwitchValueASCII(switches::kEnableFeatures);
  const std::string disabled =
      command_line->GetSwitchValueASCII(switches::kDisableFeatures);

  std::set<std::string> taken;
  CollectFeatureNames(enabled, &taken);
  CollectFeatureNames(disabled, &taken);

  std::vector<std::string> enable_list(std::begin(kFeaturesEnabledByDefault),
                                       std::end(kFeaturesEnabledByDefault));
  std::vector<std::string> disable_list(std::begin(kFeaturesDisabledByDefault),
                                        std::end(kFeaturesDisabledByDefault));

  const std::string extra_off =
      command_line->GetSwitchValueASCII(kFeaturesOffSwitch);
  for (std::string_view name : base::SplitStringPiece(
           extra_off, ",", base::TRIM_WHITESPACE, base::SPLIT_WANT_NONEMPTY)) {
    if (!IsValidFeatureToken(name)) {
      continue;
    }
    std::erase(enable_list, std::string(name));
    disable_list.emplace_back(name);
  }

  command_line->AppendSwitchASCII(
      switches::kEnableFeatures,
      AppendUniqueFeatures(enabled, enable_list, taken));
  command_line->AppendSwitchASCII(
      switches::kDisableFeatures,
      AppendUniqueFeatures(disabled, disable_list, taken));

  // The mobile-Chrome UA fix deliberately does NOT live in this file. Patch
  // 0022 derives the " Mobile" token and the Sec-CH-UA-Mobile bit from the
  // device form factor inside components/embedder_support/
  // user_agent_utils.cc itself, so every process builds the correct UA with
  // no dependence on command-line timing. Do not re-add a startup switch
  // here: the b11-b12 builds appended --use-mobile-user-agent from
  // ConvertFlagsToSwitches() and the on-device result (Google's "Update
  // your browser" interstitial persisting on b12) proved that placement
  // insufficient as the sole carrier of the fix.
}

void RegisterProfileDefaults(user_prefs::PrefRegistrySyncable* registry) {
  OverrideDefaultPref(registry, prefs::kSearchSuggestEnabled,
                      base::Value(false));
  OverrideDefaultPref(registry, prefs::kEnableDoNotTrack, base::Value(true));
  OverrideDefaultPref(
      registry, prefs::kCookieControlsMode,
      base::Value(static_cast<int>(
          content_settings::CookieControlsMode::kBlockThirdParty)));
  OverrideDefaultPref(
      registry, prefs::kNetworkPredictionOptions,
      base::Value(static_cast<int>(
          prefetch::NetworkPredictionOptions::kDisabled)));
  OverrideDefaultPref(registry, prefs::kSafeBrowsingScoutReportingEnabled,
                      base::Value(false));
  OverrideDefaultPref(registry, prefs::kSafeBrowsingEnhanced,
                      base::Value(false));
  OverrideDefaultPref(registry, autofill::prefs::kAutofillProfileEnabled,
                      base::Value(false));
  OverrideDefaultPref(registry, autofill::prefs::kAutofillCreditCardEnabled,
                      base::Value(false));
  OverrideDefaultPref(registry, payments::kCanMakePaymentEnabled,
                      base::Value(false));
  OverrideDefaultPref(
      registry,
      password_manager::prefs::kPasswordLeakDetectionEnabled,
      base::Value(false));
  OverrideDefaultPref(registry, embedder_support::kAlternateErrorPagesEnabled,
                      base::Value(false));
  OverrideContentSetting(registry, ContentSettingsType::NOTIFICATIONS,
                         CONTENT_SETTING_BLOCK);
}

void RegisterLocalStateDefaults(PrefRegistrySimple* registry) {
  OverrideDefaultPref(registry, metrics::prefs::kMetricsReportingEnabled,
                      base::Value(false));
}

}  // namespace quantanium
