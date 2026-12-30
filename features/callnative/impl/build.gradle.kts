import extension.setupDependencyInjection
import extension.testCommonDependencies

/*
 * Copyright (c) 2026 Element Creations Ltd.
 *
 * SPDX-License-Identifier: AGPL-3.0-only OR LicenseRef-Element-Commercial.
 * Please see LICENSE files in the repository root for full details.
 */
plugins {
    id("io.element.android-compose-library")
}

android {
    namespace = "io.element.android.features.callnative.impl"
    // Keep the published 0.2.0 API usable without referencing the fork's call data.
    val nativePlusApi = providers.gradleProperty("elementCallNativePlus").orNull?.toBooleanStrict() ?: false
    require(!nativePlusApi || !providers.gradleProperty("elementCallLocalVersion").orNull.isNullOrBlank()) {
        "elementCallNativePlus requires elementCallLocalVersion pointing to the Native+ companion."
    }
    sourceSets.getByName("main").kotlin.srcDir(if (nativePlusApi) "src/nativePlus/kotlin" else "src/upstream/kotlin")
    if (nativePlusApi) sourceSets.getByName("main").manifest.srcFile("src/nativePlus/AndroidManifest.xml")
}

setupDependencyInjection(generateNodeFactories = false)

// `-PelementCallLocalVersion` points this at a locally published build of element-call-android.
// Goes with the mavenLocal block in settings.gradle.kts. Only the BOM carries a version; every other artifact follows it.
val elementCallVersion: String = providers.gradleProperty("elementCallLocalVersion")
    .getOrElse(libs.versions.element.call.get())

dependencies {
    api(projects.features.callnative.api)

    implementation(platform("io.element.android:element-call-bom:$elementCallVersion"))
    implementation(libs.element.call.api)
    implementation(libs.element.call.impl)
    implementation(libs.element.call.ui)

    implementation(projects.features.call.api)
    implementation(projects.libraries.androidutils)
    implementation(projects.libraries.designsystem)
    implementation(projects.libraries.architecture)
    implementation(projects.libraries.di)
    implementation(projects.libraries.featureflag.api)
    implementation(projects.features.lockscreen.api)
    implementation(projects.libraries.matrix.api)
    implementation(projects.libraries.preferences.api)
    // For NotificationIdProvider: the ongoing-call notification id is shared with the WebView call's
    // foreground service, so that the two paths cannot leave two call notifications in the shade.
    implementation(projects.libraries.push.api)
    implementation(projects.libraries.uiStrings)
    implementation(projects.services.appnavstate.api)
    // The call's analytics go to the embedded Element Call's PostHog project, through :features:callnative:posthog
    // which only gplay builds include.
    implementation(projects.services.analytics.api)
    implementation(projects.libraries.core)
    implementation(libs.androidx.corektx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)

    testCommonDependencies(libs)
    testImplementation(libs.element.call.test)
    testImplementation(projects.libraries.featureflag.test)
    testImplementation(projects.features.call.test)
    testImplementation(projects.libraries.matrix.test)
    testImplementation(projects.services.appnavstate.test)
    testImplementation(projects.services.analytics.test)
}
