/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.call.impl.utils

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.PowerManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.annotation.RequiresApi
import androidx.core.content.getSystemService
import io.element.android.libraries.core.extensions.runCatchingExceptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration.Companion.seconds

/**
 * This class manages the audio devices for a WebView.
 *
 * It listens for audio device changes and updates the WebView with the available devices.
 * It also handles the selection of the audio device by the user in the WebView and the default audio device based on the device type.
 *
 * See also: [Element Call controls docs.](https://github.com/element-hq/element-call/blob/livekit/docs/controls.md#audio-devices)
 */
internal interface CallWebViewAudioManager {
    val isInCallMode: AtomicBoolean
    fun onCallStarted()
    fun onCallStopped()
}

internal class WebViewAudioManager(
    private val webView: WebView,
    private val coroutineScope: CoroutineScope,
    private val onInvalidAudioDeviceAdded: (InvalidAudioDeviceReason) -> Unit,
    /** Audio-only calls prefer the earpiece over the loudspeaker for the initial route. */
    private val isAudioOnlyCall: Boolean = false,
) : CallWebViewAudioManager {
    private val json by lazy {
        Json {
            encodeDefaults = true
            explicitNulls = false
        }
    }

    /**
     * This flag indicates whether the WebView audio is enabled or not. By default, it is enabled.
     */
    private val isWebViewAudioEnabled = AtomicBoolean(true)

    /**
     * The list of device types that are considered as communication devices, sorted by likelihood of it being used for communication.
     * Audio-only calls reorder the built-ins to prefer the earpiece over the loudspeaker.
     */
    private val wantedDeviceTypes: List<Int> = if (isAudioOnlyCall) {
        listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        )
    } else {
        listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
        )
    }

    private val audioDeviceComparator = Comparator<AudioDeviceInfo> { a, b ->
        // If the device type is not in the wantedDeviceTypes list, we give it a high index, (i.e. low priority)
        val indexOfA = wantedDeviceTypes.indexOf(a.type).let { if (it == -1) Int.MAX_VALUE else it }
        val indexOfB = wantedDeviceTypes.indexOf(b.type).let { if (it == -1) Int.MAX_VALUE else it }
        indexOfA.compareTo(indexOfB)
    }

    private val audioManager = webView.context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val legacyAudioRouter by lazy {
        LegacyAudioRouter(audioManager, coroutineScope) { bluetoothConnected ->
            coroutineScope.launch(Dispatchers.Main) {
                val selected = previousSelectedDevice
                val effectiveDevice = if (bluetoothConnected) {
                    selected?.takeIf { isBluetoothHeadset(it.type) }
                } else {
                    selected?.takeIf { !isBluetoothHeadset(it.type) }
                        ?: listAudioDevices().firstOrNull { !isBluetoothHeadset(it.type) }
                }
                reportEffectiveRoute(effectiveDevice?.id?.toString())
            }
        }
    }
    @Suppress("DEPRECATION")
    private val legacyScoReceiver by lazy {
        object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED) return
                val state = intent.getIntExtra(AudioManager.EXTRA_SCO_AUDIO_STATE, AudioManager.SCO_AUDIO_STATE_DISCONNECTED)
                legacyAudioRouter.onScoAudioStateChanged(state)
            }
        }
    }
    private var isLegacyScoReceiverRegistered = false

    /**
     * This wake lock is used to turn off the screen when the proximity sensor is triggered during a call,
     * if the selected audio device is the built-in earpiece.
     */
    private val proximitySensorWakeLock by lazy {
        webView.context.getSystemService<PowerManager>()
            ?.takeIf { it.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK) }
            ?.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "${webView.context.packageName}:ProximitySensorCallWakeLock")
    }

    /**
     * Used to ensure that only one coroutine can access the proximity sensor wake lock at a time, preventing re-acquiring or re-releasing it.
     */
    private val proximitySensorMutex = Mutex()

    /**
     * True when we route through [AudioManager.setCommunicationDevice] rather than the legacy flags.
     *
     * Available since Android 12. The API requires [AudioManager.MODE_IN_COMMUNICATION];
     * using it in [AudioManager.MODE_NORMAL] silently leaves the previous route active.
     */
    private val usesCommunicationDeviceApi = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    /**
     * This listener tracks the current communication device and updates the WebView when it changes.
     */
    @get:RequiresApi(Build.VERSION_CODES.S)
    private val commsDeviceChangedListener by lazy {
        AudioManager.OnCommunicationDeviceChangedListener { device ->
            // Whoever moved the route, Element Call is told where it actually ended up —
            // debounced so transient intermediate hops during Bluetooth SCO setup/teardown
            // (e.g. BT -> earpiece -> speaker) do not flicker the picker or mute the camera.
            Timber.d("Audio device changed, type: ${device?.id}")
            reportEffectiveRoute(device?.id?.toString(), debounce = true)
        }
    }

    private val routeReportJob = AtomicReference<Job?>(null)

    // Updated by AudioDeviceCallback on the main thread, where routes are also selected.
    private val disconnectedOutputIds = mutableSetOf<Int>()

    /**
     * Tells Element Call which device the audio is really coming out of.
     *
     * Without this the picker only ever reflects what was asked for, so a selection the platform
     * refused still looked applied: the user tapped the earpiece, the UI moved, and the call stayed
     * on the loudspeaker with nothing to say otherwise.
     */
    private fun reportEffectiveRoute(deviceId: String?, debounce: Boolean = false) {
        if (!isInCallMode.get()) return
        val newJob = coroutineScope.launch(Dispatchers.Main) {
            if (debounce) delay(ROUTE_REPORT_DEBOUNCE_MS)
            if (!isInCallMode.get()) return@launch
            if (!playbackRoutingReady) {
                setAvailableAudioDevices()
            } else if (deviceId != null) {
                Timber.d("Audio: reporting effective route $deviceId to Element Call")
                webView.evaluateJavascript("controls.setAudioDevice(\"$deviceId\");", null)
            }
        }
        routeReportJob.getAndSet(newJob)?.cancel()
    }

    /**
     * This callback is used to listen for audio device changes coming from the OS.
     */
    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            if (!isInCallMode.get()) return
            val addedOutputs = addedDevices.orEmpty().filter { it.isSink }
            addedOutputs.forEach { disconnectedOutputIds.remove(it.id) }
            val validNewDevices = addedOutputs.filter { it.type in wantedDeviceTypes && supportsDevice(it) }
            if (validNewDevices.isEmpty()) return

            // We need to calculate the available devices ourselves, since calling `listAudioDevices` will return an outdated list
            val audioDevices = (listAudioDevices() + validNewDevices).distinctBy { it.id }.sortedWith(audioDeviceComparator)
            setAvailableAudioDevices(audioDevices.map(SerializableAudioDevice::fromAudioDeviceInfo))
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            if (!isInCallMode.get()) return
            // The platform list can lag behind the callback, including when a queued selection arrives.
            removedDevices.orEmpty().filter { it.isSink }.mapTo(disconnectedOutputIds) { it.id }
            setAvailableAudioDevices()
        }
    }

    /**
     * Previously selected device, used to restore the selection when the selected device is removed.
     */
    private var previousSelectedDevice: AudioDeviceInfo? = null

    /**
     * Device we pinned for the ringback ourselves, while nobody owned the route yet.
     *
     * The pin exists only for the dialing phase: as soon as the call's own media starts,
     * Element Call's WebRTC stack becomes the sole owner of the communication device (same
     * as in the shipping build), and [releasePinnedRingRoute] hands the route back. Holding
     * a pin past that point made the two stacks fight on MIUI and the mic went silent.
     */
    private var pinnedRingRoute: AudioDeviceInfo? = null

    private var playbackRoutingReady = false
    private val playbackSetupJob = AtomicReference<Job?>(null)

    /** Held for the duration of the call so other apps don't yank our stream. Only set on API 26+. */
    private var audioFocusRequest: AudioFocusRequest? = null

    /** We never pause on focus loss, but the pre-26 API needs a listener to hand back later. */
    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { /* no-op, we don't pause */ }

    /**
     * Marks if the WebView audio is in call mode or not.
     */
    override val isInCallMode = AtomicBoolean(false)

    init {
        Timber.d("Audio: WebViewAudioManager init - isAudioOnlyCall=$isAudioOnlyCall")
        // Apparently, registering the javascript interface takes a while, so registering and immediately using it doesn't work
        // We register it ahead of time to avoid this issue
        registerWebViewDeviceSelectedCallback()
    }

    /**
     * Call this method when the call starts to enable in-call audio mode.
     *
     * It'll set the audio mode to [AudioManager.MODE_IN_COMMUNICATION] if possible, register the audio device callback and set the available audio devices.
     */
    @Suppress("DEPRECATION")
    override fun onCallStarted() {
        if (!isInCallMode.compareAndSet(false, true)) {
            Timber.w("Audio: tried to enable webview in-call audio mode while already in it")
            return
        }

        Timber.d("Audio: enabling webview in-call audio mode")

        // Communication mode is required by setCommunicationDevice on Android 12+.
        // Older releases use the legacy speakerphone and SCO flags instead.
        val targetMode = if (usesCommunicationDeviceApi) {
            AudioManager.MODE_IN_COMMUNICATION
        } else {
            AudioManager.MODE_NORMAL
        }
        Timber.d("Audio: setting mode to $targetMode (SDK_INT = ${Build.VERSION.SDK_INT})")
        audioManager.mode = targetMode

        claimVoipAudioFocus()
        ensureCallVolumeIsAudible()
        setWebViewAndroidNativeBridge()
        setAvailableAudioDevices()
        audioManager.registerAudioDeviceCallback(audioDeviceCallback, null)
        registerLegacyScoReceiver()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.addOnCommunicationDeviceChangedListener(webView.context.mainExecutor, commsDeviceChangedListener)
        }
    }

    /** AUDIOFOCUS_GAIN_TRANSIENT so background music auto-resumes after hangup. */
    private fun claimVoipAudioFocus() {
        runCatchingExceptions {
            // AudioFocusRequest is API 26; below that only the stream-based call exists, and
            // touching the class at all would throw NoClassDefFoundError, which is an Error and
            // would sail straight past runCatchingExceptions.
            val focusResult = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener(audioFocusChangeListener)
                    .build()
                audioManager.requestAudioFocus(request).also { audioFocusRequest = request }
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    audioFocusChangeListener,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT,
                )
            }
            Timber.d("Audio: VoIP focus request returned $focusResult")
        }.onFailure { Timber.w(it, "Failed to claim VoIP audio focus") }
    }

    /** Bumps a quietly-set call stream up to AUDIBLE_CALL_VOLUME_TARGET_RATIO of max. */
    private fun ensureCallVolumeIsAudible() {
        runCatchingExceptions {
            val stream = AudioManager.STREAM_VOICE_CALL
            val maxVolume = audioManager.getStreamMaxVolume(stream)
            val currentVolume = audioManager.getStreamVolume(stream)
            val floor = (maxVolume * QUIET_CALL_VOLUME_FLOOR_RATIO).toInt().coerceAtLeast(1)
            val target = (maxVolume * AUDIBLE_CALL_VOLUME_TARGET_RATIO).toInt().coerceAtMost(maxVolume)
            if (currentVolume < floor) {
                Timber.d("Audio: call stream at $currentVolume / $maxVolume - bumping to $target")
                audioManager.setStreamVolume(stream, target, 0)
            } else {
                Timber.d("Audio: call stream at $currentVolume / $maxVolume - leaving alone")
            }
        }.onFailure { Timber.w(it, "Failed to adjust call stream volume") }
    }

    private fun abandonVoipAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { request ->
                runCatchingExceptions { audioManager.abandonAudioFocusRequest(request) }
                    .onFailure { Timber.w(it, "Failed to abandon VoIP audio focus") }
                audioFocusRequest = null
            }
        } else {
            runCatchingExceptions {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(audioFocusChangeListener)
            }.onFailure { Timber.w(it, "Failed to abandon VoIP audio focus") }
        }
    }

    /**
     * Call this method when the call stops to disable in-call audio mode.
     *
     * It's the counterpart of [onCallStarted], and should be called as a pair with it once the call has ended.
     */
    override fun onCallStopped() {
        if (!isInCallMode.compareAndSet(true, false)) {
            Timber.w("Audio: tried to disable webview in-call audio mode while already disabled")
            return
        }

        // Since this should run when the call is no longer running, it should be OK to not use the mutex here
        if (proximitySensorWakeLock?.isHeld == true) {
            proximitySensorWakeLock?.release()
        }

        routeReportJob.getAndSet(null)?.cancel()
        playbackSetupJob.getAndSet(null)?.cancel()
        disconnectedOutputIds.clear()
        setRingbackPlaying(false)
        callFeedbackJob?.cancel()
        releasePinnedRingRoute(force = true)

        abandonVoipAudioFocus()

        if (usesCommunicationDeviceApi) {
            audioManager.clearCommunicationDevice()
            audioManager.mode = AudioManager.MODE_NORMAL
        } else {
            legacyAudioRouter.stop()
        }
        unregisterLegacyScoReceiver()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.removeOnCommunicationDeviceChangedListener(commsDeviceChangedListener)
        }

        audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
        playbackRoutingReady = false
        previousSelectedDevice = null
    }

    @Suppress("DEPRECATION")
    private fun registerLegacyScoReceiver(): Boolean {
        if (usesCommunicationDeviceApi || isLegacyScoReceiverRegistered) return true
        return runCatchingExceptions {
            webView.context.registerReceiver(legacyScoReceiver, IntentFilter(AudioManager.ACTION_SCO_AUDIO_STATE_UPDATED))
        }.onSuccess {
            isLegacyScoReceiverRegistered = true
        }.onFailure {
            Timber.w(it, "Audio: failed to register Bluetooth SCO receiver")
        }.isSuccess
    }

    private fun unregisterLegacyScoReceiver() {
        if (!isLegacyScoReceiverRegistered) return
        isLegacyScoReceiverRegistered = false
        runCatchingExceptions {
            webView.context.unregisterReceiver(legacyScoReceiver)
        }.onFailure {
            Timber.w(it, "Audio: failed to unregister Bluetooth SCO receiver")
        }
    }

    /**
     * Plays the ringback while a call waits to be answered.
     *
     * The dialler used to play it from the WebView through Web Audio, which Android treats as media
     * and sends to the loudspeaker until the call's own audio pulls the route to the earpiece. A
     * tone on the voice call stream follows the call route from the first pulse.
     */
    private var ringbackTone: ToneGenerator? = null
    private val ringbackJob = AtomicReference<Job?>(null)
    private var callFeedbackJob: Job? = null

    private fun playCallFeedback(feedback: String) {
        if (!isInCallMode.get()) return
        val tone = when (feedback) {
            "connected" -> ToneGenerator.TONE_PROP_ACK
            "reconnecting", "left" -> ToneGenerator.TONE_PROP_BEEP
            "timeout", "decline" -> ToneGenerator.TONE_PROP_NACK
            else -> return
        }
        setRingbackPlaying(false)
        callFeedbackJob?.cancel()
        callFeedbackJob = coroutineScope.launch(Dispatchers.Main) {
            if (!isInCallMode.get()) return@launch
            val generator = runCatchingExceptions {
                ToneGenerator(AudioManager.STREAM_VOICE_CALL, CALL_FEEDBACK_VOLUME)
            }.onFailure { Timber.w(it, "Audio: could not create a call feedback tone") }.getOrNull() ?: return@launch
            try {
                val started = runCatchingExceptions {
                    generator.startTone(tone, CALL_FEEDBACK_DURATION_MS)
                }.onFailure { Timber.w(it, "Audio: could not start a call feedback tone") }.getOrDefault(false)
                if (started) {
                    delay(CALL_FEEDBACK_DURATION_MS.toLong())
                }
            } finally {
                generator.release()
            }
        }
    }

    private fun setRingbackPlaying(playing: Boolean) {
        if (playing) {
            if (!isInCallMode.get()) return
            if (ringbackTone != null || ringbackJob.get()?.isActive == true) return
            // Nothing has picked a route yet at this point, so the first pulses would follow
            // whatever the system was doing before the call, which is the loudspeaker. Pin the
            // call route for the dialing phase and wait briefly for setCommunicationDevice to
            // settle before starting ToneGenerator so the very first pulse lands on the earpiece
            // or headset instead of leaking onto the loudspeaker.
            var targetRoute: AudioDeviceInfo? = null
            if (previousSelectedDevice == null && pinnedRingRoute == null) {
                listAudioDevices().firstOrNull()?.let { device ->
                    Timber.d("Audio: pinning route for ringback: ${deviceName(device.type, device.productName.toString())}")
                    if (audioManager.selectAudioDevice(device)) {
                        pinnedRingRoute = device
                        targetRoute = device
                    }
                }
            }
            val newJob = coroutineScope.launch(Dispatchers.Main) {
                targetRoute?.let { awaitCommunicationDeviceRoute(it) }
                if (!isInCallMode.get()) return@launch
                ringbackTone = runCatchingExceptions {
                    ToneGenerator(AudioManager.STREAM_VOICE_CALL, RINGBACK_VOLUME).apply {
                        startTone(ToneGenerator.TONE_SUP_RINGTONE)
                    }
                }.onFailure { Timber.w(it, "Audio: could not start the ringback tone") }.getOrNull()
            }
            ringbackJob.getAndSet(newJob)?.cancel()
        } else {
            ringbackJob.getAndSet(null)?.cancel()
            ringbackTone?.runCatchingExceptions {
                stopTone()
                release()
            }
            ringbackTone = null
        }
    }

    /**
     * Waits briefly for Android's asynchronous [AudioManager.setCommunicationDevice] transition
     * to apply so the first ringback pulse does not play on the previous route (loudspeaker).
     */
    private suspend fun awaitCommunicationDeviceRoute(target: AudioDeviceInfo) {
        if (!usesCommunicationDeviceApi) {
            delay(LEGACY_RINGBACK_SETTLE_MS)
            return
        }
        var waitedMs = 0L
        while (waitedMs < RINGBACK_ROUTE_SETTLE_TIMEOUT_MS) {
            if (audioManager.communicationDevice?.id == target.id) return
            delay(RINGBACK_ROUTE_POLL_INTERVAL_MS)
            waitedMs += RINGBACK_ROUTE_POLL_INTERVAL_MS
        }
    }

    /**
     * Hands the communication route back to Element Call's own audio stack.
     *
     * If Element Call (or the user through its picker) has already named a device, the pin we
     * placed for the ringback is obsolete and simply forgotten; otherwise it is actively
     * cleared so that whoever controls audio from here owns it alone. Bluetooth SCO pins are
     * kept across media startup because tearing down and re-opening SCO mid-handshake breaks
     * hardware AEC and causes echo for the remote party.
     */
    private fun releasePinnedRingRoute(force: Boolean = false) {
        val pinned = pinnedRingRoute ?: return
        pinnedRingRoute = null
        if (!force && previousSelectedDevice != null) {
            Timber.d("Audio: keeping route, Element Call picked a device by itself")
            return
        }
        if (!force && isBluetoothHeadset(pinned.type)) {
            Timber.d("Audio: keeping pinned Bluetooth route across media startup")
            return
        }
        Timber.d("Audio: releasing ring route pin")
        audioManager.selectAudioDevice(null)
    }

    /**
     * Registers the WebView audio device selected callback.
     *
     * This should be called when the WebView is created to ensure that the callback is set before any audio device selection is made.
     */
    private fun registerWebViewDeviceSelectedCallback() {
        val webViewAudioDeviceSelectedCallback = AndroidWebViewAudioBridge(
            onAudioDeviceSelected = { selectedDeviceId ->
                coroutineScope.launch(Dispatchers.Main) {
                    if (!isInCallMode.get()) return@launch
                    // A queued WebView selection can outlive the device. It is not a request
                    // to clear the route Android or the user has already switched to.
                    val device = listAudioDevices().find { it.id.toString() == selectedDeviceId } ?: return@launch
                    if (audioManager.selectAudioDevice(device)) previousSelectedDevice = device
                }
            },
            onRingingChanged = { ringing ->
                coroutineScope.launch(Dispatchers.Main) { setRingbackPlaying(ringing) }
            },
            onCallFeedback = { feedback ->
                coroutineScope.launch(Dispatchers.Main) { playCallFeedback(feedback) }
            },
            onAudioPlaybackStarted = {
                val job = coroutineScope.launch(Dispatchers.Main) {
                    if (!isInCallMode.get() || playbackRoutingReady) return@launch
                    releasePinnedRingRoute()

                    // Preserve the host's settling window before automatic selection, not before showing the picker.
                    delay(2.seconds)
                    if (!isInCallMode.get() || playbackRoutingReady) return@launch
                    playbackRoutingReady = true
                    setAvailableAudioDevices()
                }
                playbackSetupJob.getAndSet(job)?.cancel()
            },
        )
        Timber.d("Setting androidNativeBridge javascript interface in webview")
        webView.addJavascriptInterface(webViewAudioDeviceSelectedCallback, "androidNativeBridge")
    }

    /**
     * Assigns the callback in the WebView to be called when the user selects an audio device.
     *
     * It should be called with some delay after [registerWebViewDeviceSelectedCallback].
     */
    private fun setWebViewAndroidNativeBridge() {
        // Older bundles only signal audio setup, which can include a local call tone.
        webView.evaluateJavascript(
            "(() => { const onTrackReady = () => androidNativeBridge.onTrackReady();" +
                "if ('onRemoteAudioPlaybackStarted' in controls) { controls.onRemoteAudioPlaybackStarted = onTrackReady; }" +
                "else { controls.onAudioPlaybackStarted = onTrackReady; } })();",
            null,
        )
        Timber.d("Adding callback in controls.onAudioDeviceSelect")
        webView.evaluateJavascript("controls.onAudioDeviceSelect = (id) => { androidNativeBridge.setAudioDevice(id); };", null)
        // Always register onRingingChanged: only Element Call's phoneVoiceLayout dialler calls it,
        // and group voice calls may enter with isAudioOnlyCall=false while still passing phoneVoiceLayout=true.
        Timber.d("Adding callback in controls.onRingingChanged")
        webView.evaluateJavascript(
            "controls.onRingingChanged = (ringing) => { androidNativeBridge.setRinging(ringing); };",
            null,
        )
        webView.evaluateJavascript(
            "controls.onCallFeedback = (feedback) => { androidNativeBridge.playCallFeedback(feedback); };",
            null,
        )
    }

    /**
     * Returns the list of available audio devices, sorted by likelihood of it being used for communication.
     *
     * On Android 11 ([Build.VERSION_CODES.R]) and lower, it returns the list of output devices as a fallback.
     */
    private fun listAudioDevices(): List<AudioDeviceInfo> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.availableCommunicationDevices
        } else {
            val rawAudioDevices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            rawAudioDevices.filter { it.type in wantedDeviceTypes && it.isSink }
        }.filter { supportsDevice(it) && it.id !in disconnectedOutputIds }.sortedWith(audioDeviceComparator)
    }

    private fun supportsDevice(device: AudioDeviceInfo): Boolean =
        device.type != AudioDeviceInfo.TYPE_BLE_HEADSET || usesCommunicationDeviceApi

    /**
     * Sets the available audio devices in the WebView.
     *
     * @param devices The list of audio devices to set. If not provided, it will use the current list of audio devices.
     */
    private fun setAvailableAudioDevices(
        devices: List<SerializableAudioDevice> = listAudioDevices().map(SerializableAudioDevice::fromAudioDeviceInfo),
        rejectedDeviceId: String? = null,
    ) {
        Timber.d("Updating available audio devices")
        val deviceList = json.encodeToString(devices)
        val script = if (playbackRoutingReady) {
            "controls.setAvailableAudioDevices($deviceList);"
        } else {
            // Before playback, show the picker without asking EC to choose a default route.
            val activeDeviceId = if (usesCommunicationDeviceApi) {
                audioManager.communicationDevice?.id?.toString()
            } else {
                null
            }
            "controls.setAudioDeviceSnapshot?.($deviceList, ${json.encodeToString(activeDeviceId)}, ${json.encodeToString(rejectedDeviceId)});"
        }
        webView.evaluateJavascript(script, {
            Timber.d("Audio: setAvailableAudioDevices result: $it")
        })
    }

    /**
     * Selects the audio device on the OS based on the provided device info.
     *
     * @param device The info of the audio device to select, or none to clear the selected device.
     */
    private fun AudioManager.selectAudioDevice(device: AudioDeviceInfo?): Boolean {
        if (usesCommunicationDeviceApi) {
            if (device != null) {
                if (communicationDevice?.id == device.id) {
                    Timber.d("Audio: communication device ${device.id} is already active, skipping re-select")
                } else {
                    val applied = runCatchingExceptions {
                        Timber.d("Setting communication device: ${device.id} - ${deviceName(device.type, device.productName.toString())}")
                        setCommunicationDevice(device)
                    }.onFailure {
                        Timber.e(it, "Could not set communication device.")
                    }.getOrDefault(false)
                    if (!applied) {
                        // Don't mix legacy SCO flags with the communication-device API during a handover.
                        Timber.w("Audio: setCommunicationDevice refused ${device.id}")
                        val effectiveDevice = communicationDevice
                        if (playbackRoutingReady) {
                            reportEffectiveRoute(effectiveDevice?.id?.toString())
                        } else {
                            setAvailableAudioDevices(rejectedDeviceId = device.id.toString())
                        }
                        updateProximityForDevice(effectiveDevice)
                        return false
                    }
                }
                reportEffectiveRoute(communicationDevice?.id?.toString())
            } else {
                runCatchingExceptions {
                    clearCommunicationDevice()
                }.onFailure {
                    Timber.e(it, "Could not clear communication device.")
                }
            }
        } else {
            if (!selectAudioDeviceLegacy(device)) return false
            // Legacy flags request a route but do not confirm where WebRTC is playing.
            // Do not send the request back as a platform route event.
        }

        updateProximityForDevice(device)
        return true
    }

    private fun AudioManager.selectAudioDeviceLegacy(device: AudioDeviceInfo?): Boolean {
        if (device?.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO && !registerLegacyScoReceiver()) {
            setAvailableAudioDevices(rejectedDeviceId = device.id.toString())
            return false
        }
        setAudioEnabled(true)
        legacyAudioRouter.select(device)
        if (device?.type != AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
            reportEffectiveRoute(device?.id?.toString())
        }
        return true
    }

    /** Holds the proximity wake lock only on the earpiece route. */
    private fun updateProximityForDevice(device: AudioDeviceInfo?) {
        coroutineScope.launch {
            proximitySensorMutex.withLock {
                @Suppress("WakeLock", "WakeLockTimeout")
                if (device?.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE) {
                    if (proximitySensorWakeLock?.isHeld == false) {
                        Timber.d("Audio: acquiring proximity wake lock for earpiece route")
                        proximitySensorWakeLock?.acquire()
                    }
                } else if (proximitySensorWakeLock?.isHeld == true) {
                    Timber.d("Audio: releasing proximity wake lock - route is ${device?.type}")
                    proximitySensorWakeLock?.release()
                }
            }
        }
    }

    /**
     * Sets whether the audio is enabled for Element Call in the WebView.
     * It will only perform the change if the audio state has changed.
     */
    private fun setAudioEnabled(enabled: Boolean) {
        coroutineScope.launch(Dispatchers.Main) {
            Timber.d("Setting audio enabled in Element Call: $enabled")
            if (isWebViewAudioEnabled.getAndSet(enabled) != enabled) {
                webView.evaluateJavascript("controls.setAudioEnabled($enabled);", null)
            }
        }
    }

    private companion object {
        const val QUIET_CALL_VOLUME_FLOOR_RATIO = 0.5f
        const val AUDIBLE_CALL_VOLUME_TARGET_RATIO = 0.8f
        const val ROUTE_REPORT_DEBOUNCE_MS = 180L
        const val RINGBACK_ROUTE_SETTLE_TIMEOUT_MS = 300L
        const val RINGBACK_ROUTE_POLL_INTERVAL_MS = 25L
        const val LEGACY_RINGBACK_SETTLE_MS = 150L
    }
}

/**
 * This class is used to handle the audio device selection in the WebView.
 * It listens for the audio device selection event and calls the callback with the selected device ID.
 */
private class AndroidWebViewAudioBridge(
    private val onAudioDeviceSelected: (String) -> Unit,
    private val onRingingChanged: (Boolean) -> Unit,
    private val onCallFeedback: (String) -> Unit,
    private val onAudioPlaybackStarted: () -> Unit,
) {
    @JavascriptInterface
    fun setRinging(ringing: Boolean) {
        Timber.d("Ringing changed in webview: $ringing")
        onRingingChanged(ringing)
    }

    @JavascriptInterface
    fun playCallFeedback(feedback: String) = onCallFeedback(feedback)

    @JavascriptInterface
    fun setAudioDevice(id: String) {
        Timber.d("Audio device selected in webview, id: $id")
        onAudioDeviceSelected(id)
    }

    @JavascriptInterface
    fun onTrackReady() {
        // This method can be used to notify the WebView that the audio track is ready
        // It can be used to start playing audio or to update the UI
        Timber.d("Audio track is ready")

        onAudioPlaybackStarted()
    }
}

private fun deviceName(type: Int, name: String): String {
    // TODO maybe translate these?
    val typePart = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth"
        AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB accessory"
        AudioDeviceInfo.TYPE_USB_DEVICE -> "USB device"
        AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
        AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headset"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headphones"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Built-in speaker"
        AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Built-in earpiece"
        else -> "Unknown"
    }
    return if (isBuiltIn(type)) {
        typePart
    } else {
        "$typePart - $name"
    }
}

private fun isBuiltIn(type: Int): Boolean = when (type) {
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
    AudioDeviceInfo.TYPE_BUILTIN_MIC,
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> true
    else -> false
}

private fun isBluetoothHeadset(type: Int): Boolean =
    type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || type == AudioDeviceInfo.TYPE_BLE_HEADSET

enum class InvalidAudioDeviceReason {
    BT_AUDIO_DEVICE_DISABLED,
}

/**
 * This class is used to serialize the audio device information to JSON.
 */
@Suppress("unused")
@Serializable
internal data class SerializableAudioDevice(
    val id: String,
    val name: String,
    @Transient val type: Int = 0,
    // These have to be part of the constructor for the JSON serializer to pick them up
    val isEarpiece: Boolean = type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
    val isSpeaker: Boolean = type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
    val isExternalHeadset: Boolean = isBluetoothHeadset(type),
) {
    companion object {
        fun fromAudioDeviceInfo(audioDeviceInfo: AudioDeviceInfo): SerializableAudioDevice {
            return SerializableAudioDevice(
                id = audioDeviceInfo.id.toString(),
                name = deviceName(type = audioDeviceInfo.type, name = audioDeviceInfo.productName.toString()),
                type = audioDeviceInfo.type,
            )
        }
    }
}

/** Loud enough to hear against the earpiece, quiet enough not to startle. */
private const val RINGBACK_VOLUME = 80
private const val CALL_FEEDBACK_VOLUME = 30
private const val CALL_FEEDBACK_DURATION_MS = 240
