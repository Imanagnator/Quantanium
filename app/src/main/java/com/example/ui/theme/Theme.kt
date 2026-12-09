// Copyright (C) 2026 Tamal Mitra
// SPDX-License-Identifier: GPL-3.0-only

package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
  primary = QuantumCyan,
  onPrimary = ObsidianBase,
  primaryContainer = ObsidianSurfaceElevated,
  onPrimaryContainer = IceWhite,
  secondary = ElectricViolet,
  onSecondary = ObsidianBase,
  secondaryContainer = Color(0xFF1E2650),
  onSecondaryContainer = IceWhite,
  tertiary = MintSignal,
  background = ObsidianBase,
  onBackground = IceWhite,
  surface = ObsidianSurface,
  onSurface = IceWhite,
  surfaceVariant = ObsidianSurfaceElevated,
  onSurfaceVariant = SlateMuted,
  outline = BorderSubtle,
)

private val LightColorScheme = lightColorScheme(
  primary = QuantumCyanDeep,
  onPrimary = Color.White,
  primaryContainer = LightSurfaceVariant,
  onPrimaryContainer = LightOnSurface,
  secondary = ElectricIndigo,
  onSecondary = Color.White,
  tertiary = MintSignal,
  background = LightBackground,
  onBackground = LightOnSurface,
  surface = LightSurface,
  onSurface = LightOnSurface,
  surfaceVariant = LightSurfaceVariant,
  onSurfaceVariant = LightOnMuted,
  outline = Color(0xFFCBD5E1),
)

@Composable
fun QuantaniumTheme(
  darkTheme: Boolean = true,
  dynamicColor: Boolean = false,
  content: @Composable () -> Unit,
) {
  val colorScheme = when {
    dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
      val context = LocalContext.current
      if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    darkTheme -> DarkColorScheme
    else -> LightColorScheme
  }

  MaterialTheme(
    colorScheme = colorScheme,
    typography = Typography,
    content = content,
  )
}
