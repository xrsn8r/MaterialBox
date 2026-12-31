import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Release signing: CI passes these as environment variables (see RELEASING.md);
// locally they can live in keystore.properties, which is gitignored.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(key: String): String? =
    System.getenv(key)?.takeIf { it.isNotBlank() } ?: keystoreProps.getProperty(key)

// Version: version.txt at the repo root (bumping it on main publishes a release, see RELEASING.md).
// CI can override it with MB_VERSION_NAME (tag pushes and manual runs).
val versionNameValue = System.getenv("MB_VERSION_NAME")?.takeIf { it.isNotBlank() }
    ?: rootProject.file("version.txt").readText().trim()
val versionCodeValue = versionNameValue.split(".", "-").take(3)
    .map { it.toIntOrNull() ?: 0 }
    .let { (it + listOf(0, 0, 0)).take(3) }
    .let { (major, minor, patch) -> major * 10000 + minor * 100 + patch }

android {
    // Code shared with the Windows app (desktop/): addon client, models, sync.
    sourceSets.getByName("main").kotlin.srcDir("../shared/src/main/kotlin")
    // Code all three of my apps use (common/README.md).
    for (part in listOf("core", "ui", "glass", "android", "liquid", "pages", "player", "family")) sourceSets.getByName("main").kotlin.srcDir("../common/$part")
    sourceSets.getByName("test").kotlin.srcDir("../common/tests")

    namespace = "app.materialbox"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "app.materialbox"
        // Android 12+: dynamic color; the Pixel 9 Pro ships with Android 14 and updates past 16.
        minSdk = 31
        targetSdk = 36
        versionCode = versionCodeValue
        versionName = versionNameValue
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Simkl app client ID (public by design: Simkl's PIN sign-in uses no secret). From the
        // MB_SIMKL_CLIENT_ID repository secret in CI; when empty, it can be entered in Settings.
        val simklClientId = (System.getenv("MB_SIMKL_CLIENT_ID") ?: "").replace("\"", "")
        buildConfigField("String", "SIMKL_CLIENT_ID", "\"$simklClientId\"")
    }

    signingConfigs {
        create("release") {
            val storePath = signingValue("MB_KEYSTORE_PATH")
            if (storePath != null) {
                storeFile = file(storePath)
                storePassword = signingValue("MB_KEYSTORE_PASSWORD")
                keyAlias = signingValue("MB_KEY_ALIAS")
                keyPassword = signingValue("MB_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val release = signingConfigs.getByName("release")
            signingConfig = if (release.storeFile != null) release else signingConfigs.getByName("debug")
        }
    }

    // Release builds come as one APK per processor type (about half the size each) plus a universal
    // one: arm64 for phones such as the Pixel 9 Pro, armeabi-v7a for TV boxes such as the onn 4K,
    // which run a 32-bit system on 64-bit chips. Debug builds stay single-APK.
    // -Pemulator: one APK that an emulator can run as well, for scripts/try-app.py.
    val releaseBuild = !providers.gradleProperty("emulator").isPresent && gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
    splits {
        abi {
            isEnable = releaseBuild
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = true
        }
    }
    if (releaseBuild) {
        // The universal APK takes every ABI the libraries ship; phones and TV boxes need only these two.
        packaging { jniLibs { excludes += listOf("lib/x86/**", "lib/x86_64/**") } }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        jniLibs { useLegacyPackaging = false }
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.datastore.preferences)
    // Passkeys. The second one is what Android 12 and 13 use.
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.glance.appwidget)
    implementation(libs.glance.material3)
    implementation(libs.libmpv)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.haze.blur.materials)
    implementation(libs.backdrop)
    implementation(libs.material.color.utilities)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
