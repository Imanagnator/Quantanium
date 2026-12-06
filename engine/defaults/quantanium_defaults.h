// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

#ifndef QUANTANIUM_DEFAULTS_QUANTANIUM_DEFAULTS_H_
#define QUANTANIUM_DEFAULTS_QUANTANIUM_DEFAULTS_H_

class PrefRegistrySimple;

namespace base {
class CommandLine;
}

namespace user_prefs {
class PrefRegistrySyncable;
}

namespace quantanium {

void ApplyFeatureDefaults(base::CommandLine* command_line);
void RegisterProfileDefaults(user_prefs::PrefRegistrySyncable* registry);
void RegisterLocalStateDefaults(PrefRegistrySimple* registry);

}  // namespace quantanium

#endif  // QUANTANIUM_DEFAULTS_QUANTANIUM_DEFAULTS_H_
