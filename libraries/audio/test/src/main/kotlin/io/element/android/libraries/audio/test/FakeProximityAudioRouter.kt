/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.audio.test

import io.element.android.libraries.audio.api.ProximityAudioRouter

class FakeProximityAudioRouter(
    private val startLambda: (String, (Boolean) -> Unit) -> Unit = { _, _ -> },
    private val stopLambda: (String) -> Unit = { },
) : ProximityAudioRouter {
    private var activeCallback: ((Boolean) -> Unit)? = null

    override fun start(ownerId: String, onRouteToEarpieceChanged: (Boolean) -> Unit) {
        activeCallback = onRouteToEarpieceChanged
        startLambda(ownerId, onRouteToEarpieceChanged)
    }

    override fun stop(ownerId: String) {
        activeCallback = null
        stopLambda(ownerId)
    }

    fun simulateEarpieceChange(useEarpiece: Boolean) {
        activeCallback?.invoke(useEarpiece)
    }
}
