/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.audio.api

/**
 * Monitors the proximity sensor during voice message and video note (circle) playback.
 *
 * - Normal playback leaves audio on the default media route (speaker / A2DP Bluetooth / wired).
 * - Holding the device to the ear routes playback to the built-in earpiece and turns off the screen
 *   via a proximity wake lock.
 * - Moving the device away or stopping playback restores normal media routing and releases the wake lock.
 */
interface ProximityAudioRouter {
    /**
     * Begin monitoring proximity for [ownerId].
     *
     * [onRouteToEarpieceChanged] is invoked on the main thread with `true` when switching to the
     * earpiece and `false` when restoring normal media routing.
     */
    fun start(ownerId: String, onRouteToEarpieceChanged: (Boolean) -> Unit)

    /**
     * Stop monitoring proximity if [ownerId] is the active owner, restoring normal routing and
     * releasing the proximity wake lock.
     */
    fun stop(ownerId: String)
}
