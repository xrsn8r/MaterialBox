import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

// MaterialBox for Windows: Compose Desktop, sharing the phone app's addon client, models and sync
// (../shared). Playback is mpv drawing inside the app window (--wid).
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.compose.desktop)
}

// The same version as the phone app (CI sets MB_VERSION from version.txt).
val appVersion = (System.getenv("MB_VERSION") ?: rootDir.resolve("../version.txt").readText()).trim()
version = appVersion

kotlin {
    jvmToolchain(21)
    sourceSets.main { kotlin.srcDir("../shared/src/main/kotlin") }
    // Code all three apps use (common/README.md).
    sourceSets.main { for (part in listOf("core", "ui", "desktop")) kotlin.srcDir("../common/$part") }
    // A passkey made in software, for trying the sync code against a real server.
    sourceSets.test { kotlin.srcDir("../server/src/testFixtures/kotlin") }
}

/** The icon library cut down to the icons named in the app's compiled code. */
val allIcons by configurations.creating { isTransitive = false }
val usedIcons by tasks.registering {
    val classes = sourceSets.main.get().output.classesDirs
    val icons: FileCollection = allIcons
    val out = layout.buildDirectory.file("icons/icons.jar")
    inputs.files(classes, icons)
    outputs.file(out)
    doLast {
        val name = Regex("androidx/compose/material/icons/[a-z/]+/[A-Za-z0-9_]+Kt")
        val used = classes.asFileTree.filter { it.extension == "class" }
            .flatMap { f -> name.findAll(f.readText(Charsets.ISO_8859_1)).map { it.value + ".class" } }.toSortedSet()
        ZipOutputStream(out.get().asFile.outputStream()).use { zip ->
            val (extended, core) = icons.partition { "extended" in it.name }.let { (e, c) -> ZipFile(e.single()) to ZipFile(c.single()) }
            used.filter { core.getEntry(it) == null }.forEach { path ->
                val entry = extended.getEntry(path) ?: error("No icon $path in the icon library")
                zip.putNextEntry(ZipEntry(path))
                extended.getInputStream(entry).use { it.copyTo(zip) }
                zip.closeEntry()
            }
            extended.close(); core.close()
        }
    }
}

dependencies {
    allIcons(libs.desktop.icons.core)
    allIcons(libs.desktop.icons.extended)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    // The full icon set is 38 MB. The app is compiled against it, but only ships the icons it uses.
    implementation(libs.desktop.icons.core)
    compileOnly(libs.desktop.icons.extended)
    runtimeOnly(files(usedIcons))
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    // Builds a full Material palette from the chosen accent colour (same library as the phone).
    implementation(libs.material.color.utilities)
    // The video area's native window handle, so mpv can draw inside the app window.
    implementation(libs.jna)

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(compose.desktop.uiTestJUnit4)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("kotlinx.coroutines.test.default_timeout", "3m")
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
