rootProject.name = "materialbox-server"

dependencyResolutionManagement {
    repositories { mavenCentral() }
    // Versions come from the list shared with the other builds.
    versionCatalogs { create("libs") { from(files("../gradle/libs.versions.toml")) } }
}
