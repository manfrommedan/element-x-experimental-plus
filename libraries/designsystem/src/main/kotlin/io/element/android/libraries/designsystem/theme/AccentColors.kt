/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.element.android.compound.tokens.generated.SemanticColors
import io.element.android.libraries.preferences.api.store.AccentColor

private val DEFAULT_LIGHT_HEADER_ALPHAS = listOf(0.20f, 0.14f, 0.09f, 0.05f, 0.02f, 0f)
private val DEFAULT_DARK_HEADER_ALPHAS = listOf(0.24f, 0.20f, 0.14f, 0.07f, 0.02f, 0f)
private val VIBRANT_LIGHT_HEADER_ALPHAS = listOf(0.28f, 0.22f, 0.14f, 0.07f, 0.025f, 0f)
private val VIBRANT_DARK_HEADER_ALPHAS = listOf(0.48f, 0.38f, 0.24f, 0.12f, 0.04f, 0f)

private data class AccentSeed(
    val light: Color,
    val dark: Color,
    val headerLight: Color? = null,
    val headerDark: Color? = null,
    val lightAlphas: List<Float> = DEFAULT_LIGHT_HEADER_ALPHAS,
    val darkAlphas: List<Float> = DEFAULT_DARK_HEADER_ALPHAS,
)

private val DARK_ON_ACCENT = Color(0xFF111820)

private val STOCK_ELEMENT_LIGHT_GREEN_SWATCH = Color(0xFF007A61)
private val STOCK_ELEMENT_DARK_GREEN_SWATCH = Color(0xFF129A78)

private fun AccentColor.palette(): AccentSeed? = when (this) {
    AccentColor.Default -> null
    AccentColor.SoftBlue -> AccentSeed(Color(0xFF1E88E5), Color(0xFF5CA9F5))
    AccentColor.Indigo -> AccentSeed(
        light = Color(0xFF3F51B5),
        dark = Color(0xFF6C7CFF),
        headerLight = Color(0xFF3B54D8),
        headerDark = Color(0xFF3049C8),
        lightAlphas = VIBRANT_LIGHT_HEADER_ALPHAS,
        darkAlphas = VIBRANT_DARK_HEADER_ALPHAS,
    )
    AccentColor.Graphite -> AccentSeed(
        light = Color(0xFF4A525B),
        dark = Color(0xFFA8B0B8),
        headerLight = Color(0xFF7A838D),
        headerDark = Color(0xFF7C8288),
        lightAlphas = VIBRANT_LIGHT_HEADER_ALPHAS,
        darkAlphas = VIBRANT_DARK_HEADER_ALPHAS,
    )
    AccentColor.Green -> AccentSeed(Color(0xFF0D9E7A), Color(0xFF24C690))
    AccentColor.Purple -> AccentSeed(Color(0xFF7C4DFF), Color(0xFFA887FF))
    AccentColor.Orange -> AccentSeed(Color(0xFFD97706), Color(0xFFFF9E44))
    AccentColor.Blue -> AccentSeed(Color(0xFF0284C7), Color(0xFF38BDF8))
    AccentColor.Pink -> AccentSeed(Color(0xFFD6336C), Color(0xFFF783AC))
    AccentColor.Teal -> AccentSeed(Color(0xFF0D9488), Color(0xFF2DD4BF))
}

fun AccentColor.swatchColor(isLight: Boolean): Color = palette()?.let {
    if (isLight) it.light else it.dark
} ?: if (isLight) STOCK_ELEMENT_LIGHT_GREEN_SWATCH else STOCK_ELEMENT_DARK_GREEN_SWATCH

fun SemanticColors.withAccentColor(accent: AccentColor): SemanticColors {
    val palette = accent.palette() ?: return this
    val seed = if (isLight) palette.light else palette.dark
    val headerSeed = (if (isLight) palette.headerLight else palette.headerDark) ?: seed
    val headerAlphas = if (isLight) palette.lightAlphas else palette.darkAlphas
    return copy(
        bgAccentHovered = seed,
        bgAccentPressed = seed,
        bgAccentRest = seed,
        bgAccentSelected = seed.copy(alpha = if (isLight) 0.20f else 0.30f),
        bgAccentSubtle = seed.copy(alpha = if (isLight) 0.10f else 0.18f),
        bgBadgeAccent = seed,
        borderAccentPrimary = seed,
        borderAccentSubtle = seed.copy(alpha = 0.35f),
        gradientSubtleStop1 = headerSeed.copy(alpha = headerAlphas[0]),
        gradientSubtleStop2 = headerSeed.copy(alpha = headerAlphas[1]),
        gradientSubtleStop3 = headerSeed.copy(alpha = headerAlphas[2]),
        gradientSubtleStop4 = headerSeed.copy(alpha = headerAlphas[3]),
        gradientSubtleStop5 = headerSeed.copy(alpha = headerAlphas[4]),
        gradientSubtleStop6 = headerSeed.copy(alpha = headerAlphas[5]),
        iconAccentPrimary = seed,
        iconAccentTertiary = seed,
        textActionAccent = seed,
        textBadgeAccent = if (seed.luminance() > 0.35f) DARK_ON_ACCENT else Color.White,
    )
}
