package app.materialbox.server

import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import java.io.File
import java.time.Duration
import java.time.LocalDateTime
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Settings come from the environment (the `.env` file next to docker-compose.yml):
 * - MB_PASSWORD: the account password, at least 12 characters.
 * - MB_DATA: folder for the database and backups (default /data).
 * - MB_PORT: port to listen on inside the container (default 8080).
 * - MB_DOMAIN: the address people open. Passkeys only work there.
 * - MB_PASSWORD_RESET=1: forget a password changed or turned off on the web page, so MB_PASSWORD works again.
 *   (password-on.sh does this once, by leaving a file.)
 */
fun main() {
    val password = System.getenv("MB_PASSWORD").orEmpty()
    if (password.length < 12) {
        System.err.println("MB_PASSWORD must be set to at least 12 characters (see .env).")
        exitProcess(1)
    }
    val dataDir = File(System.getenv("MB_DATA") ?: "/data")
    val port = System.getenv("MB_PORT")?.toIntOrNull() ?: 8080

    val store = Store(File(dataDir, "materialbox.db"))
    // Left by restore.sh.
    File(dataDir, "restored").let { if (it.exists()) { store.afterRestore(); it.delete() } }
    val passwordOn = File(dataDir, "password-on")
    if (System.getenv("MB_PASSWORD_RESET") in setOf("1", "true", "yes") || passwordOn.exists()) {
        store.passwordOff = false
        passwordOn.delete()
        store.setMeta("password_hash", null)
        println("Password reset: the password in .env is the account password again.")
    }
    startNightlyBackups(store, File(dataDir, "backups"))

    println("MaterialBox server $SERVER_VERSION listening on port $port")
    embeddedServer(Netty, port = port, host = "0.0.0.0") { module(store, password, domain = System.getenv("MB_DOMAIN")) }.start(wait = true)
}

/** A copy of the database every night at 04:00 (and once at start-up), keeping a week of them. */
private fun startNightlyBackups(store: Store, dir: File) {
    thread(isDaemon = true, name = "backups") {
        while (true) {
            runCatching { store.backup(dir) }.onFailure { System.err.println("Backup failed: ${it.message}") }
            val now = LocalDateTime.now()
            var next = now.toLocalDate().atTime(4, 0)
            if (!next.isAfter(now)) next = next.plusDays(1)
            Thread.sleep(Duration.between(now, next).toMillis().coerceAtLeast(60_000))
        }
    }
}
