import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

fun properties(file: String) = Properties().apply {
    rootProject.file(file).takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val localProps = properties("local.properties")
val signing = properties("keystore.properties")

// The one place to change the version is gradle.properties. 1.2.3 becomes version code 10203.
val appVersion = providers.gradleProperty("omnipay.version").get()
val (major, minor, patch) = appVersion.split(".").map { it.toInt() }

android {
    namespace = "com.jumergeconflict.omnipay"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.jumergeconflict.omnipay"
        minSdk = 26
        targetSdk = 37
        versionCode = major * 10_000 + minor * 100 + patch
        versionName = appVersion
        // The bundled scanners are large. For a smaller APK to share: ./gradlew assembleRelease -Pabi=arm64-v8a,armeabi-v7a
        providers.gradleProperty("abi").orNull?.let { ndk.abiFilters += it.split(",") }
        // The server in /backend. An address, not a secret: nothing secret may go into BuildConfig, because anyone can read an APK.
        buildConfigField("String", "BACKEND_URL", "\"${localProps.getProperty("BACKEND_URL", "https://omnipay-vigil.onrender.com")}\"")
    }
    // Without keystore.properties (git-ignored) a release build is unsigned and can't be installed.
    if (!signing.isEmpty) signingConfigs.create("release") {
        storeFile = rootProject.file(signing.getProperty("storeFile"))
        storePassword = signing.getProperty("password")
        keyAlias = signing.getProperty("keyAlias")
        keyPassword = signing.getProperty("password")
    }
    buildTypes.named("release") { signingConfig = signingConfigs.findByName("release") }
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

// Parts of Material 3 Expressive still carry this marker, also in stable releases.
kotlin.compilerOptions.optIn.addAll("androidx.compose.material3.ExperimentalMaterial3ExpressiveApi", "androidx.compose.material3.ExperimentalMaterial3Api")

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
    // Push notifications. No google-services plugin: the settings come from our server at run time (notify/Push.kt).
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)

    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.compose.ui.test)
}
