plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.privateai.gallery"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.privateai.gallery"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a") }
        // AppAuth's RedirectUriReceiverActivity needs the OAuth redirect scheme
        // baked into the manifest so the OS routes the post-consent intent back
        // to our process. Google installed/desktop clients only accept the
        // "reversed client ID" custom scheme, which is per-client — so this is
        // the reversed form of the developer's current OAuth client ID.
        // GmailConfig.redirectUri() derives the matching redirect at runtime
        // from whatever client ID the user entered; for the redirect to route
        // home that derived scheme must equal this baked one. Switching Google
        // projects = update this line + rebuild.
        manifestPlaceholders["appAuthRedirectScheme"] =
            "com.googleusercontent.apps.975440053214-lnhlir71g0uucd707lncou5ag8h7rvjm"
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)
    implementation(libs.workmanager)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.pdfbox.android)
    implementation(libs.sqlcipher)
    implementation(libs.androidx.sqlite)
    implementation(libs.security.crypto)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.androidx.core.splashscreen)
    implementation(project(":llama"))
    implementation(project(":mlc4j"))
    implementation(libs.litertlm)
    implementation(libs.appauth)
    implementation(libs.androidx.browser)
    implementation(libs.sherpa.onnx)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.truth)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.work.testing)
    testImplementation(libs.mockwebserver)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
