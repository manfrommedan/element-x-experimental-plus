/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.features.call.impl.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.webkit.WebViewAssetLoader
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import io.element.android.compound.colors.SemanticColorsLightDark
import io.element.android.features.call.api.VideoEffectsEntryPoint
import io.element.android.features.call.impl.di.CallBindings
import io.element.android.libraries.architecture.bindings
import io.element.android.libraries.core.meta.BuildMeta
import io.element.android.libraries.designsystem.theme.ElementThemeApp
import io.element.android.libraries.di.annotations.ApplicationContext
import io.element.android.libraries.featureflag.api.FeatureFlagService
import io.element.android.libraries.network.useragent.UserAgentProvider
import io.element.android.libraries.preferences.api.store.AppPreferencesStore
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

private const val PREVIEW_BASE_URL = "https://appassets.androidplatform.net/element-call-plus/index.html"

internal fun createElementCallAssetLoader(context: Context): WebViewAssetLoader = WebViewAssetLoader.Builder()
    .addPathHandler("/", WebViewAssetLoader.AssetsPathHandler(context))
    .build()

class VideoEffectsActivity : AppCompatActivity() {
    @Inject lateinit var appPreferencesStore: AppPreferencesStore
    @Inject lateinit var featureFlagService: FeatureFlagService
    @Inject lateinit var buildMeta: BuildMeta
    @Inject lateinit var userAgentProvider: UserAgentProvider

    private var webView: WebView? = null
    private val cameraPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val request = pendingPermissionRequest ?: return@registerForActivityResult
        pendingPermissionRequest = null
        if (grants.values.all { it }) request.grant(request.resources)
    }
    private var pendingPermissionRequest: PermissionRequest? = null
    private var pendingFilePathCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        pendingFilePathCallback?.onReceiveValue(uri?.let { arrayOf(it) })
        pendingFilePathCallback = null
    }

    companion object {
        fun createIntent(context: Context): Intent {
            return Intent(context, VideoEffectsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bindings<CallBindings>().inject(this)
        setContent {
            ElementThemeApp(
                appPreferencesStore = appPreferencesStore,
                featureFlagService = featureFlagService,
                compoundLight = SemanticColorsLightDark.default.light,
                compoundDark = SemanticColorsLightDark.default.dark,
                buildMeta = buildMeta,
            ) {
                var url by remember { mutableStateOf<String?>(null) }
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    val baseUrl = appPreferencesStore.getCustomElementCallBaseUrlFlow().firstOrNull() ?: PREVIEW_BASE_URL
                    val effect = appPreferencesStore.getBackgroundEffectFlow().firstOrNull() ?: "none"
                    url = "$baseUrl#?videoEffectsPreview=true&backgroundEffect=$effect&theme=dark"
                }
                url?.let { previewUrl ->
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawing),
                        factory = { context ->
                            WebView(context).also { webView = it }.apply {
                                setup(previewUrl)
                            }
                        },
                        onRelease = {
                            it.stopLoading()
                            it.destroy()
                            webView = null
                        },
                    )
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun WebView.setup(url: String) {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.userAgentString = userAgentProvider.provide()
        addJavascriptInterface(BackgroundEffectBridge(), "androidVideoEffects")
        val assetLoader = createElementCallAssetLoader(context)
        webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                val permissions = mapWebkitPermissions(request.resources)
                if (permissions.isEmpty()) {
                    request.deny()
                    return
                }
                pendingPermissionRequest = request
                cameraPermissionLauncher.launch(permissions.toTypedArray())
            }

            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams,
            ): Boolean {
                pendingFilePathCallback?.onReceiveValue(null)
                pendingFilePathCallback = filePathCallback
                fileChooserLauncher.launch("image/*")
                return true
            }
        }
        webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(request.url)
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun shouldInterceptRequest(view: WebView, url: String): WebResourceResponse? {
                return assetLoader.shouldInterceptRequest(Uri.parse(url))
            }

            override fun onPageFinished(view: WebView, url: String) {
                view.evaluateJavascript(
                    "controls.onBackgroundEffectChanged = (effect) => { androidVideoEffects.onBackgroundEffectChanged(effect); };" +
                        "controls.onBackButtonPressed = () => { androidVideoEffects.onBackPressed(); };",
                    null,
                )
            }
        }
        loadUrl(url)
    }

    private inner class BackgroundEffectBridge {
        @JavascriptInterface
        fun onBackgroundEffectChanged(effect: String) {
            lifecycleScope.launch { appPreferencesStore.setBackgroundEffect(effect) }
        }

        @JavascriptInterface
        fun onBackPressed() {
            finish()
        }
    }

    override fun onDestroy() {
        pendingFilePathCallback?.onReceiveValue(null)
        pendingFilePathCallback = null
        webView?.destroy()
        webView = null
        super.onDestroy()
    }
}

@ContributesBinding(AppScope::class)
class DefaultVideoEffectsEntryPoint(
    @ApplicationContext private val context: Context,
) : VideoEffectsEntryPoint {
    override fun startVideoEffects() {
        context.startActivity(VideoEffectsActivity.createIntent(context))
    }
}
