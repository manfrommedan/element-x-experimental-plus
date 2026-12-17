/*
 * Copyright (c) 2025 Element Creations Ltd.
 * Copyright 2025 New Vector Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */

package io.element.android.libraries.matrix.impl.auth

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import io.element.android.libraries.core.coroutine.CoroutineDispatchers
import io.element.android.libraries.core.extensions.runCatchingExceptions
import io.element.android.libraries.matrix.api.auth.HomeServerLoginCompatibilityChecker
import io.element.android.libraries.matrix.impl.ClientBuilderProvider
import io.element.android.libraries.matrix.impl.certificates.UserCertificatesProvider
import io.element.android.libraries.matrix.impl.proxy.ProxyProvider
import kotlinx.coroutines.withContext
import org.matrix.rustcomponents.sdk.HttpCertificate
import org.matrix.rustcomponents.sdk.HttpSettings
import timber.log.Timber

@ContributesBinding(AppScope::class)
class RustHomeServerLoginCompatibilityChecker(
    private val clientBuilderProvider: ClientBuilderProvider,
    private val userCertificatesProvider: UserCertificatesProvider,
    private val proxyProvider: ProxyProvider,
    private val coroutineDispatchers: CoroutineDispatchers,
) : HomeServerLoginCompatibilityChecker {
    override suspend fun check(url: String): Result<Boolean> = withContext(coroutineDispatchers.io) {
        runCatchingExceptions {
            clientBuilderProvider.provide()
                .inMemoryStore()
                .serverNameOrHomeserverUrl(url)
                // mxtr-proxy: route the /.well-known probe through the local
                // CONNECT listener with the fork's root certificates so the
                // homeserver name doesn't leak in clear before login completes.
                .httpSettings(
                    HttpSettings(
                        disableSslVerification = false,
                        proxy = proxyProvider.provides(),
                        userAgent = null,
                        additionalRootCertificates = userCertificatesProvider.provides()
                            .map(HttpCertificate::fromBytes)
                            .takeIf { it.isNotEmpty() },
                        disableBuiltInRootCertificates = false,
                    )
                )
                .build()
                .use {
                    it.homeserverLoginDetails()
                }
                .use {
                    Timber.d("Homeserver $url | OAuth: ${it.supportsOauthLogin()} | Password: ${it.supportsPasswordLogin()} | SSO: ${it.supportsSsoLogin()}")
                    it.supportsOauthLogin() || it.supportsPasswordLogin()
                }
        }
    }
}
