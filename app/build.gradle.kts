import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// GEMINI_API_KEY lives in local.properties (git-ignored). See README for why this is demo-only.
val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "com.jumergeconflict.omnipay"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.jumergeconflict.omnipay"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0-mvp"
        // The bundled scanners are large. For a smaller APK to share: ./gradlew assembleDebug -Pabi=arm64-v8a,armeabi-v7a
        providers.gradleProperty("abi").orNull?.let { ndk.abiFilters += it.split(",") }
        buildConfigField("String", "GEMINI_API_KEY", "\"${localProps.getProperty("GEMINI_API_KEY", "")}\"")
        buildConfigField("String", "GEMINI_MODEL", "\"${localProps.getProperty("GEMINI_MODEL", "gemini-3.5-flash-lite")}\"")
        // The fraud backend in /backend. Leave the URL empty to run without fraud checks.
        buildConfigField("String", "VIGIL_URL", "\"${localProps.getProperty("VIGIL_URL", "")}\"")
        buildConfigField("String", "VIGIL_APP_KEY", "\"${localProps.getProperty("VIGIL_APP_KEY", "")}\"")
        // Tried in order when the main model is overloaded (HTTP 429/5xx).
        buildConfigField("String", "GEMINI_FALLBACK_MODELS", "\"gemini-3.8-flash,gemini-3.6-flash\"")
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all { it.inputs.property("live", providers.environmentVariable("OMNIPAY_LIVE").orElse("0")) }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.activity.compose)
    implementation(libs.appcompat)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.runtime)
    implementation(libs.navigation.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore)
    implementation(libs.biometric)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.mlkit.barcode)
    implementation(libs.mlkit.face)
    implementation(libs.mlkit.text)
    implementation(libs.litert)
    implementation(libs.zxing)
    implementation(libs.okhttp)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.android)

    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.compose.ui.test)
}
