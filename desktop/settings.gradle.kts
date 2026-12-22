rootProject.name = "materialbox-desktop"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google()
    }
    // Versions come from the list shared with the other builds.
    versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }
}
