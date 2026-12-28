/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.designsystem.theme

import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import io.element.android.compound.tokens.generated.compoundColorsDark
import io.element.android.compound.tokens.generated.compoundColorsLight
import io.element.android.libraries.preferences.api.store.AccentColor
import org.junit.Test

class AccentColorsTest {
    @Test
    fun `default preset keeps stock Element colors unchanged`() {
        assertThat(compoundColorsDark.withAccentColor(AccentColor.Default)).isEqualTo(compoundColorsDark)
        assertThat(compoundColorsLight.withAccentColor(AccentColor.Default)).isEqualTo(compoundColorsLight)
    }

    @Test
    fun `soft blue preset applies our accent and fading gradient`() {
        val colors = compoundColorsDark.withAccentColor(AccentColor.SoftBlue)

        assertThat(colors.textActionAccent).isEqualTo(Color(0xFF5CA9F5))
        assertThat(colors.gradientSubtleStop1.alpha).isLessThan(0.3f)
        assertThat(colors.gradientSubtleStop6.alpha).isEqualTo(0f)
        assertThat(colors.bgCanvasDefault).isEqualTo(compoundColorsDark.bgCanvasDefault)
        assertThat(colors.textPrimary).isEqualTo(compoundColorsDark.textPrimary)
    }

    @Test
    fun `each preset produces distinct accent colors in light and dark`() {
        val darkColors = AccentColor.entries.map { compoundColorsDark.withAccentColor(it).textActionAccent }
        val lightColors = AccentColor.entries.map { compoundColorsLight.withAccentColor(it).textActionAccent }

        assertThat(darkColors.toSet()).hasSize(AccentColor.entries.size)
        assertThat(lightColors.toSet()).hasSize(AccentColor.entries.size)
    }

    @Test
    fun `indigo and graphite presets provide rich distinct headers`() {
        val indigo = compoundColorsDark.withAccentColor(AccentColor.Indigo)
        val graphite = compoundColorsDark.withAccentColor(AccentColor.Graphite)

        assertThat(indigo.textActionAccent).isEqualTo(Color(0xFF6C7CFF))
        assertThat(indigo.gradientSubtleStop1.alpha).isGreaterThan(0.4f)
        assertThat(graphite.gradientSubtleStop1.alpha).isGreaterThan(0.4f)
        assertThat(graphite.gradientSubtleStop1.red).isWithin(0.03f).of(graphite.gradientSubtleStop1.green)
        assertThat(indigo.gradientSubtleStop6.alpha).isEqualTo(0f)
        assertThat(graphite.gradientSubtleStop6.alpha).isEqualTo(0f)
    }

    @Test
    fun `non-default presets provide badge text with dark or white contrast`() {
        AccentColor.entries.filter { it != AccentColor.Default }.forEach { accent ->
            val colors = compoundColorsDark.withAccentColor(accent)
            assertThat(colors.textBadgeAccent == Color.White || colors.textBadgeAccent == Color(0xFF111820)).isTrue()
            assertThat(colors.iconAccentPrimary).isEqualTo(colors.textActionAccent)
        }
    }
}
