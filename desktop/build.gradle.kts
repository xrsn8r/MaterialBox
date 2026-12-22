import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// MaterialBox for Windows: Compose Desktop, sharing the phone app's addon client, models and sync
// (../shared). Playback is mpv drawing inside the app window (--wid). Versions are stable releases at least two weeks
// old (checked 2026-12-21).
plugins {
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.compose") version "2.5.0"
    kotlin("plugin.serialization") version "2.5.0"
    id("org.jetbrains.compose") version "1.13.0"
}

// The same version as the phone app (CI sets MB_VERSION from version.txt).
val appVersion = (System.getenv("MB_VERSION") ?: rootDir.resolve("../version.txt").readText()).trim()
version = appVersion

kotlin {
    jvmToolchain(21)
    sourceSets.main { kotlin.srcDir("../shared/src/main/kotlin") }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")
    // Builds a full Material palette from the chosen accent colour (same library as the phone).
    implementation("com.materialkolor:material-color-utilities:6.1.0")
    // The video area's native window handle, so mpv can draw inside the app window.
    implementation("net.java.dev.jna:jna:5.18.1")

    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}

tasks.test {
    useJUnitPlatform()
    // Real-mpv test (see MpvSessionTest); only runs when these are set.
    listOf("MB_MPV_VIDEO", "MB_MPV_SHOT", "DISPLAY").forEach { k -> System.getenv(k)?.let { environment(k, it) } }
    testLogging.showStandardStreams = true
}

// Simkl client ID from the MB_SIMKL_CLIENT_ID repository secret in CI; when empty, it can be entered in Settings.
val simklClientId = (System.getenv("MB_SIMKL_CLIENT_ID") ?: "").replace("\"", "").trim()

val generateBuildInfo by tasks.registering {
    val out = layout.buildDirectory.dir("generated/buildinfo")
    inputs.property("version", appVersion)
    inputs.property("simkl", simklClientId)
    outputs.dir(out)
    doLast {
        val f = out.get().file("app/materialbox/desktop/BuildInfo.kt").asFile
        f.parentFile.mkdirs()
        f.writeText("package app.materialbox.desktop\n\nobject BuildInfo {\n    const val VERSION = \"$appVersion\"\n    const val SIMKL_CLIENT_ID = \"$simklClientId\"\n}\n")
    }
}
kotlin.sourceSets.main { kotlin.srcDir(generateBuildInfo) }
// The heading font, shared with the phone app.
tasks.processResources { from("../app/src/main/res/font") { into("font") } }

compose.desktop {
    application {
        mainClass = "app.materialbox.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi)
            packageName = "MaterialBox"
            packageVersion = appVersion.substringBefore('-') // MSI versions are plain numbers
            description = "Anime, shows and movies from your Stremio addons"
            vendor = "MaterialBox"
            // mpv is unpacked into app-resources/windows/mpv by CI and ships inside the installer.
            appResourcesRootDir.set(project.layout.projectDirectory.dir("app-resources"))
            modules("java.net.http", "jdk.unsupported", "java.naming")
            windows {
                menuGroup = "MaterialBox"
                shortcut = true
                perUserInstall = true
                dirChooser = false
                // Must never change: it's how Windows knows a new installer upgrades the old one.
                upgradeUuid = "6f0b3c9e-2d7a-4b1e-9c53-8a4e1f6d2b70"
                iconFile.set(project.layout.projectDirectory.file("icon.ico"))
            }
        }
    }
}
