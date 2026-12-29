/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl.phone

import io.element.android.call.api.audio.CallAudioDevice
import io.element.android.call.api.audio.CallAudioDeviceType

// The platform publishes the route and available devices independently during hot-plug.
internal fun List<CallAudioDevice>.currentRoute(selected: CallAudioDevice?): CallAudioDevice? =
    selected?.let { route -> singleOrNull { it.id == route.id && it.type == route.type } }

/**
 * A shortcut only when we know these are the two built-in routes. In all other cases show the
 * native picker, so a connected or newly discovered headset is never silently bypassed.
 */
internal fun builtInAudioToggleTarget(
    devices: List<CallAudioDevice>,
    selected: CallAudioDevice?,
): CallAudioDevice? {
    if (devices.size != 2 || selected == null) return null
    val earpiece = devices.singleOrNull { it.type == CallAudioDeviceType.EARPIECE } ?: return null
    val speaker = devices.singleOrNull { it.type == CallAudioDeviceType.SPEAKER } ?: return null
    return when {
        selected.id == earpiece.id && selected.type == earpiece.type -> speaker
        selected.id == speaker.id && selected.type == speaker.type -> earpiece
        else -> null
    }
}
