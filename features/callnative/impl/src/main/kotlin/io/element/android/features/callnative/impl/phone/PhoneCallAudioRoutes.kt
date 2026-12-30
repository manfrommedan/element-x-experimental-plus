/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.callnative.impl.phone

import io.element.android.call.api.audio.CallAudioDevice

// The platform publishes the route and available devices independently during hot-plug.
internal fun List<CallAudioDevice>.currentRoute(selected: CallAudioDevice?): CallAudioDevice? =
    selected?.let { route -> singleOrNull { it.id == route.id && it.type == route.type } }
