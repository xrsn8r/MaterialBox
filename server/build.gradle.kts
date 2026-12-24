// MaterialBox sync server: one account with profiles, syncing the library between devices.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

dependencies {
    implementation(libs.ktor.server.core)
    implementation(libs.ktor.server.netty)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.serialization.json)
    implementation(libs.ktor.server.auth)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.server.rate.limit)
    implementation(libs.ktor.server.websockets)
    implementation(libs.sqlite.jdbc)
    implementation(libs.webauthn.server)
    implementation(libs.slf4j.simple)

    testImplementation(kotlin("test"))
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.client.content.negotiation)
}

kotlin {
    sourceSets.test { kotlin.srcDir("src/testFixtures/kotlin") }
    jvmToolchain(21)
}

application { mainClass.set("app.materialbox.server.MainKt") }

tasks.test { useJUnitPlatform() }
