/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.preferences.api.store

enum class AccentColor(val storedValue: String) {
    Default("default"),
    SoftBlue("soft-blue"),
    Indigo("indigo"),
    Graphite("graphite"),
    Green("green"),
    Purple("purple"),
    Orange("orange"),
    Blue("blue"),
    Pink("pink"),
    Teal("teal");

    companion object {
        fun fromStored(value: String?): AccentColor = entries.firstOrNull { it.storedValue == value } ?: Default
    }
}
