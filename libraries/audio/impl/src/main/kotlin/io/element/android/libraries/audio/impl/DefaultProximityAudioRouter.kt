/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.audio.impl

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.getSystemService
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.element.android.libraries.audio.api.ProximityAudioRouter
import io.element.android.libraries.di.annotations.ApplicationContext
import timber.log.Timber

/**
 * Default [ProximityAudioRouter] implementation.
 *
 * Keeps normal playback on standard media routing (`USAGE_MEDIA`, preserving high-quality A2DP
 * Bluetooth and normal media volume), and only switches into `MODE_IN_COMMUNICATION` +
 * `TYPE_BUILTIN_EARPIECE` + `PROXIMITY_SCREEN_OFF_WAKE_LOCK` while the device is physically held
 * to the ear.
 */
@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
class DefaultProximityAudioRouter(
    @ApplicationContext private val context: Context,
) : ProximityAudioRouter {
    private val audioManager = context.getSystemService<AudioManager>()
    private val sensorManager = context.getSystemService<SensorManager>()
    private val powerManager = context.getSystemService<PowerManager>()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val lock = Any()
    private var activeOwnerId: String? = null
    private var onRouteToEarpieceChanged: ((Boolean) -> Unit)? = null
    private var proximitySensor: Sensor? = null
    private var isNear: Boolean? = null
    private var isOnEarpiece: Boolean = false
    private var previousAudioMode: Int? = null
    private var previousSpeakerphoneOn: Boolean? = null
    private var earpieceDevice: AudioDeviceInfo? = null

    private val proximityWakeLock: PowerManager.WakeLock? by lazy {
        powerManager
            ?.takeIf { it.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) }
            ?.newWakeLock(
                PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                "${context.packageName}:ProximityAudioWakeLock",
            )
    }

    private val proximityListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            val distance = event?.values?.firstOrNull() ?: return
            val callback: ((Boolean) -> Unit)?
            val routeToEarpiece: Boolean
            synchronized(lock) {
                if (activeOwnerId == null) return
                val maxRange = proximitySensor?.maximumRange?.takeIf { it > 0f } ?: MAX_PROXIMITY_DISTANCE_CM
                val threshold = minOf(maxRange, MAX_PROXIMITY_DISTANCE_CM)
                val near = distance < threshold
                if (isNear == near) return
                isNear = near
                if (near) {
                    if (!enterEarpieceModeLocked()) return
                    routeToEarpiece = true
                } else {
                    if (!isOnEarpiece) return
                    exitEarpieceModeLocked(waitForNoProximity = true)
                    routeToEarpiece = false
                }
                callback = onRouteToEarpieceChanged
            }
            dispatchRouteChange(callback, routeToEarpiece)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    override fun start(ownerId: String, onRouteToEarpieceChanged: (Boolean) -> Unit) {
        val previousCallbackToReset: ((Boolean) -> Unit)?
        synchronized(lock) {
            if (activeOwnerId == ownerId) {
                this.onRouteToEarpieceChanged = onRouteToEarpieceChanged
                return
            }
            previousCallbackToReset = if (activeOwnerId != null && isOnEarpiece) {
                exitEarpieceModeLocked(waitForNoProximity = false)
                this.onRouteToEarpieceChanged
            } else {
                null
            }
            unregisterSensorLocked()

            activeOwnerId = ownerId
            this.onRouteToEarpieceChanged = onRouteToEarpieceChanged
            isNear = null

            val sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
            if (sensor == null) {
                Timber.d("Proximity sensor not available on this device")
                return
            }
            proximitySensor = sensor
            sensorManager.registerListener(
                proximityListener,
                sensor,
                SensorManager.SENSOR_DELAY_NORMAL,
            )
        }
        if (previousCallbackToReset != null) {
            dispatchRouteChange(previousCallbackToReset, false)
        }
    }

    override fun stop(ownerId: String) {
        val callbackToReset: ((Boolean) -> Unit)?
        synchronized(lock) {
            if (activeOwnerId != ownerId) return
            val wasOnEarpiece = isOnEarpiece
            callbackToReset = if (wasOnEarpiece) onRouteToEarpieceChanged else null
            unregisterSensorLocked()
            if (wasOnEarpiece) {
                exitEarpieceModeLocked(waitForNoProximity = false)
            } else {
                releaseWakeLockLocked(waitForNoProximity = false)
            }
            activeOwnerId = null
            onRouteToEarpieceChanged = null
            isNear = null
        }
        if (callbackToReset != null) {
            dispatchRouteChange(callbackToReset, false)
        }
    }

    private fun unregisterSensorLocked() {
        if (proximitySensor != null) {
            sensorManager?.unregisterListener(proximityListener)
            proximitySensor = null
        }
    }

    /**
     * Switches audio routing to the built-in earpiece and acquires the screen-off wake lock.
     * Returns `false` if we should not interfere (e.g. an active cellular call is in progress or
     * the device has no earpiece).
     */
    @Suppress("DEPRECATION")
    private fun enterEarpieceModeLocked(): Boolean {
        val manager = audioManager ?: return false
        if (manager.mode == AudioManager.MODE_IN_CALL || manager.mode == AudioManager.MODE_IN_COMMUNICATION) {
            Timber.d("Skipping earpiece switch while another call owns communication audio")
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val earpiece = manager.availableCommunicationDevices
                .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
            if (earpiece == null) {
                Timber.d("No built-in earpiece available; keeping current route")
                return false
            }
            previousAudioMode = manager.mode
            manager.mode = AudioManager.MODE_IN_COMMUNICATION
            val switched = runCatching { manager.setCommunicationDevice(earpiece) }
                .onFailure { Timber.w(it, "Failed to select built-in earpiece") }
                .getOrDefault(false)
            if (!switched) {
                manager.mode = previousAudioMode ?: AudioManager.MODE_NORMAL
                previousAudioMode = null
                return false
            }
            earpieceDevice = earpiece
        } else {
            previousAudioMode = manager.mode
            previousSpeakerphoneOn = manager.isSpeakerphoneOn
            manager.mode = AudioManager.MODE_IN_COMMUNICATION
            manager.isSpeakerphoneOn = false
        }

        isOnEarpiece = true
        acquireWakeLockLocked()
        return true
    }

    @Suppress("DEPRECATION")
    private fun exitEarpieceModeLocked(waitForNoProximity: Boolean) {
        val manager = audioManager
        if (manager != null && isOnEarpiece) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (manager.communicationDevice == earpieceDevice) {
                    runCatching { manager.clearCommunicationDevice() }
                        .onFailure { Timber.w(it, "Failed to clear communication device") }
                    if (manager.mode == AudioManager.MODE_IN_COMMUNICATION) {
                        manager.mode = previousAudioMode ?: AudioManager.MODE_NORMAL
                    }
                }
                earpieceDevice = null
            } else {
                previousSpeakerphoneOn?.let { manager.isSpeakerphoneOn = it }
                previousSpeakerphoneOn = null
                if (manager.mode == AudioManager.MODE_IN_COMMUNICATION) {
                    manager.mode = previousAudioMode ?: AudioManager.MODE_NORMAL
                }
            }
            previousAudioMode = null
        }
        isOnEarpiece = false
        releaseWakeLockLocked(waitForNoProximity = waitForNoProximity)
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireWakeLockLocked() {
        runCatching {
            val wakeLock = proximityWakeLock ?: return
            if (!wakeLock.isHeld) {
                wakeLock.acquire(MAX_WAKE_LOCK_TIMEOUT_MS)
            }
        }.onFailure { Timber.w(it, "Failed to acquire proximity wake lock") }
    }

    private fun releaseWakeLockLocked(waitForNoProximity: Boolean) {
        runCatching {
            val wakeLock = proximityWakeLock ?: return
            if (wakeLock.isHeld) {
                if (waitForNoProximity) {
                    wakeLock.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY)
                } else {
                    wakeLock.release()
                }
            }
        }.onFailure { Timber.w(it, "Failed to release proximity wake lock") }
    }

    private fun dispatchRouteChange(callback: ((Boolean) -> Unit)?, useEarpiece: Boolean) {
        if (callback == null) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            callback(useEarpiece)
        } else {
            mainHandler.post { callback(useEarpiece) }
        }
    }

    private companion object {
        const val MAX_PROXIMITY_DISTANCE_CM = 5.0f
        const val MAX_WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L // 30 minutes safety ceiling
    }
}
