# Fork Element Call bundle

`element-call-embedded-plus.aar` is the fork's phone-voice build of Element Call,
bundled alongside the stock upstream `io.element.android:element-call-embedded`.
The stock bundle is used by default; Labs → Phone-style voice calls selects this
bundle and its Android audio routing.

It is a pure-assets AAR: `assets/element-call-plus/` is served to the in-call WebView via
`WebViewAssetLoader` (see `DefaultCallWidgetProvider` / `WebViewWidgetMessageInterceptor`).
Keep `assets/element-call/` exclusive to the upstream artifact.
The fork AAR manifest uses `io.element.android.call.embedded.plus` to keep its
namespace distinct from the stock AAR.

## Rebuilding the AAR

From the Element Call fork (`element-call-experimental-plus`):

```sh
# 1. Build the embedded web bundle (relative base for asset loading)
corepack pnpm install
corepack pnpm build:embedded

# 2. Copy the bundle into the AAR project's assets
rm -rf embedded/android/lib/src/main/assets/{element-call,element-call-plus}
mkdir -p embedded/android/lib/src/main/assets/element-call-plus
cp -R dist/. embedded/android/lib/src/main/assets/element-call-plus/

# 3. Set the fork AAR module's Android namespace to io.element.android.call.embedded.plus, then build
#    EC_VERSION is a cosmetic label only (flatDir resolves the AAR by file name,
#    not version). Keep it on the upstream Element Call base tag this fork
#    tracks. The shipped web assets are built from 4e2fbfa6b on top of
#    upstream origin/main (e45b73157 / v0.30.0-rc.1), with the fork's phone-voice
#    UI, .well-known SFU discovery, Android audio route fixes, mobile video
#    effects, and the off-call preview for built-in and uploaded backgrounds.
cd embedded/android
EC_VERSION=0.30.0-plus ./gradlew :lib:assembleRelease

# 4. Drop it here
cp lib/build/outputs/aar/lib-release.aar \
   <element-x>/features/call/impl/libs/element-call-embedded-plus.aar
```

The `pnpm build:embedded` step needs a machine with enough RAM (the Vite build sets
`--max-old-space-size=16384`).

Wired up via `flatDir` in `settings.gradle.kts` and
`implementation(":element-call-embedded-plus@aar")` in this module's `build.gradle.kts`.
