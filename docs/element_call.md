# Element Call

<!--- TOC -->

* [Overview](#overview)
* [Trying the native phone layout](#trying-the-native-phone-layout)
* [Setting a custom base URL](#setting-a-custom-base-url)
* [Why the application does not add the room path itself](#why-the-application-does-not-add-the-room-path-itself)
* [Where the value is read](#where-the-value-is-read)

<!--- END -->

## Overview

Element X embeds a copy of [Element Call](https://github.com/element-hq/element-call) in the
application assets and loads it from
`https://appassets.androidplatform.net/element-call/index.html`. Calls therefore work out of the box
with no extra deployment, and the embedded copy is the one every user gets.

Developers can point the application at another Element Call deployment instead — a local
development server, a staging deployment, or a self-hosted one — with the **Element Call base URL**
developer option.

## Trying the native phone layout

In **Labs**, enable **Native calls (experimental)** and **Native+**, then place a
voice call from a direct chat. The compact screen uses the existing native call controller. The
labelled controls sit at the bottom in portrait when space allows, and the connection state is
shown alongside the elapsed time. The camera button upgrades the same call to the standard video
layout; the overflow button also opens the standard controls for features like screen sharing.

**Native+** is off by default. With native calls enabled and Native+ off, the standard call UI,
incoming notification, lock-screen behaviour and room actions take precedence over saved custom
call preferences. Switching Native+ back on restores those preferences. Web calls are unaffected.
With the companion below, each new call reads Native+ once, so changing Labs cannot remove a
background mid-call.

With **Phone-style incoming calls** enabled, the Native+ ringing screen and the direct voice
screen share a pulsing background. Once connected, the glow follows the other person's audio.
This is a local UI effect, separate from the camera effects sent over MatrixRTC.
For a foreground ring, check the selected ringtone and Silent mode. Answer, decline and answer
on another device while the tone is loading: the ringtone must not start after the ring ends.
For a notification-launched screen, Android's notification channel owns the ringtone.

**Face light** is available in Native+ video calls: turn on your front camera and use the toggle at
the side of the video. As in the web client, it illuminates your face using the display, rather
than filtering the video. It is hidden when the front camera is off or the call is in
picture-in-picture.

The published native stack does not include the fork's virtual backgrounds or blur.
The companion adds native blur and the Arc and Glow backgrounds; see below.
The native stack has its own ringback. Its phone layout switches between earpiece and
speaker in one tap if those are the only outputs, otherwise it opens the native audio device
picker. Bluetooth device selection is not the same as answering from a headset button or holding
a call through Android Telecom. On Android 9–11 (API 28–30), use a classic Bluetooth headset with
a hands-free call profile, not an A2DP-only speaker. Native+ waits for SCO confirmation; if the
headset never answers, the companion falls back to a non-Bluetooth output after five seconds.
Test hanging up and switching to the speaker during negotiation, then check the microphone and
playback on a second call. On Android 12 and later, test both Bluetooth SCO and LE Audio
headsets exposed by Android as communication devices. Select the speaker manually, connect an
unrelated device, switch back to the headset, enable the camera and disconnect the headset.
Compare the highlighted route with the actual audio, and check the proximity sensor each time.
Verify that denying camera permission leaves audio running, and that granting it in Settings
does not transmit video until the camera is requested again.

### Testing native blur and backgrounds

The manual `build-experimental.yml` workflow builds the [Native+ companion](https://github.com/manfrommedan/element-android-call-experimental-plus)
at a pinned commit before assembling F-Droid Plus. To reproduce it locally, check out the same
revision in the companion repository and run `./gradlew publishToMavenLocal -PVERSION_NAME=0.2.0-effects-local`.
Pass `-PelementCallLocalVersion=0.2.0-effects-local -PelementCallNativePlus=true` when building
Element X. Without those flags Gradle still selects the upstream release. Native+ remains opt-in
in Labs even in a build containing the companion. This branch reuses the
segmentation model and built-in background assets from the bundled Element Call Plus AAR; it does
not load the WebView, change Rust, or download a model at runtime.

The fork is not a binary drop-in replacement for 0.2.0. The Kotlin constructors and `copy`
methods of `ElementCallData` and `ElementCallSnapshot` have different JVM descriptors. Publish
the API, implementation, UI, test fixtures and BOM from the same revision under one local version
and recompile consumers against it. Do not mix precompiled upstream modules with the fork.

The branch uses bundled LiteRT, not MediaPipe Tasks or its DataTransport logger. It runs the
bundled selfie model locally and rejects a different model until its preprocessing and output
contract have been reviewed. The temporary telemetry opt-in manifest entry is no longer needed.
Verify final dependency resolution, manifest merge and network behavior in the release build.

The pinned `element-call-android` 0.2.0 stack sends camera frames through
`CameraVideoCapture` → `VideoFramePublisher` → `FfiLocalTrack.captureVideo`.
`ownCameraFrames` is a copy for the local preview. The native media session also requires a
`RustMatrixRtcLocalCamera`, so replacing that preview flow or wrapping the camera interface does
not transform the transmitted video.

With both devices in a native video call, open **Video effects** and choose **Blur background**,
**Arc background**, **Glow background**, or a photo from Android's photo picker (with a document
picker fallback on older devices). The bottom sheet shows background thumbnails and your processed
camera preview while you change effects. One worker
processes frames before they reach the preview or outgoing track. An invalid mask drops the frame;
it does not forward the unprocessed image. A valid mask can still misclassify parts of the room.
The same controls are available with the camera on in the native pre-join lobby. This does not
add a lobby to direct calls that normally start without one.
Screen sharing bypasses the processor. Choose a photo for one call or choose **Save a photo for
future calls** to keep a local copy. The native gallery holds up to 12 images, uses app-private
storage excluded from backups, and does not read the web widget's storage. Removing the active
saved image switches to blur instead of exposing the unprocessed camera feed.

On the receiving device, check rapid effect toggles, both cameras, portrait and landscape,
camera off/on, an unreadable photo, and hanging up then redialing while frames are processing.
Also check screen sharing and PiP. Measure delivered frame rate and device heat during a sustained
call on a low-end device before enabling effects in a release.

### Native call parity checklist

| Area | Where it stands | Before calling it ready |
| --- | --- | --- |
| Camera effects and preview | Native test branch; in-call and in the existing lobby, including Face Light. | Verify the actual received frames, including rotate, switch lens, PiP, denied permission, and a failed model. Measure dropped frames and heat on a low-end device. |
| Personal backgrounds | Native branch has a per-call picker and a device-local gallery with explicit save and remove. No standalone settings preview yet. | Verify save, reopen, selection after app restart, delete active image and an unreadable import. Add a dedicated off-call preview without joining a call. |
| Audio and tones | Native picker and existing ringback, decline and timeout. The local companion branch adds the fork's connect, reconnect and end cues for direct calls through the same call-audio renderer. Reconnect is a one-shot cue after 1.5 seconds; shorter interruptions are silent. | Verify no duplicate or late cues, route changes during ringing, and Bluetooth disconnect. Do not equate «ring sent» with Telegram's remote receive acknowledgement. |
| Video and groups | Tap the small video or its swap button to switch views in a native direct call when both cameras are on. Drag still moves the small video. Group layout and Android PiP are unchanged. | Verify swap, drag, rotation, camera-off and screen share, and that Android PiP still shows the peer even when their video is small. |
| System calling | No promised headset answer, hold or network busy signal. | Use Android Telecom only when the native stack can honor hold in both directions. Report remote busy only if Matrix actually provides that signal. |

With the matching companion and Native+ enabled, the incoming video screen offers **Answer without
camera**. This stays a video call; neither an existing camera permission nor a delayed grant starts
local video. Verify the peer can see video only after an explicit camera tap. The published 0.2.0
library and embedded widget do not support this choice, so the button is hidden there.

The companion build adds the `mediaProjection` service type and `FOREGROUND_SERVICE_MEDIA_PROJECTION`
permission to the merged manifest. Review the Play declaration before release. Only an opted-in
call exposes sharing. Test Android's consent prompt, refusal, rotation, stopping from the system
notification and enabling the camera during a share. A new share requires a fresh grant.
The controller waits up to five seconds for the service to confirm its foreground type before
claiming a grant. End a call while the consent dialog is open, redial the same room and verify
that a result from the previous attempt cannot start sharing or enable the camera.

On a direct voice call, tap the connected status to see remote microphone jitter and packet loss
between successive MatrixRTC reports. Sampling stops when hidden. Jitter is not latency. A homeserver outage is shown
separately while media is connected. Ending a connected Native+ call in the foreground shows a
short, dismissible duration summary without delaying teardown. Check that the summary is skipped
in PiP and on the lock screen, and that immediately answering another call replaces it.

The visual phases follow the controller: blue while setting up, green once media connects, amber
while reconnecting. “Waiting for an answer” means the ring event was sent, not that a remote device
acknowledged it. The rings around the avatar respond to the peer's audio, not the local microphone.

To check on two Android devices, place and answer a direct voice call, then rotate the device,
switch audio output, and minimise and reopen the call. The timer should start once media connects
and keep the same elapsed time across layout changes. With microphone permission missing, or for
video and group calls, the native path should use its standard screen.

For incoming calls, answer or decline the same call on another Matrix device and check that this
phone stops ringing without creating a missed-call notification. A second call during a conversation
or connection attempt is reported locally as missed; this is not a network `BUSY` signal.

## Setting a custom base URL

The option lives in *Settings* → *Developer options* → *Element Call*, under "Element Call base
URL". On a release build the *Developer options* entry is hidden until the version number at the
bottom of *Settings* is tapped seven times. Leaving the field empty restores the embedded copy.

The value is used verbatim as the widget base URL, so it must be the URL of the page that joins a
room, not the URL of the deployment root. For the public deployments that means:

| Deployment | Value to enter |
|---|---|
| `call.element.io` | `https://call.element.io/room` |
| `call.element.dev` | `https://call.element.dev/room` |

Entering `https://call.element.io` without the `/room` suffix loads the Element Call lobby rather
than the room, so the call is never joined.

## Why the application does not add the room path itself

The path that joins a room is a property of the deployment, not of Element Call. Unpacking the
Element Call release tarball behind a reverse proxy can put it at any path — `https://call.foo.tld`,
`https://call.foo.tld/some/path/somewhere` — and a proxy that already maps a subdomain onto
`https://1.2.3.4/room` would end up with the suffix twice. The application passes the value through
unchanged so that every one of those deployments can be reached.

## Where the value is read

`AppDeveloperSettingsView` renders the field and sends
`AppDeveloperSettingsEvent.SetCustomElementCallBaseUrl`, which `DefaultAppPreferencesStore` persists.
`DefaultCallWidgetProvider.getWidget` reads it back and falls back to the embedded copy when it is
unset.
