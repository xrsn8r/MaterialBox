package app.materialbox.server

import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import java.io.File
import java.time.Duration
import java.time.LocalDateTime
import kotlin.concurrent.thread

/**
 * Settings come from the environment (the `.env` file next to docker-compose.yml):
 * - MB_DATA: folder for the database and backups (default /data).
 * - MB_PORT: port to listen on inside the container (default 8080).
 * - MB_COVERS: where the cover finder answers, set by docker-compose.yml.
 * - MB_SOLVER: where FlareSolverr answers, set by docker-compose.yml.
 * - MB_DOMAIN: the address people open. Passkeys only work there.
 *
 * With the argument `code` (see sign-in-code.sh) it only prints a code that signs in once.
 */
fun main(args: Array<String>) {
    val dataDir = File(System.getenv("MB_DATA") ?: "/data")
    val port = System.getenv("MB_PORT")?.toIntOrNull() ?: 8080

    val store = Store(File(dataDir, "materialbox.db"))
    if (args.firstOrNull() == "code") { println(store.newServerCode()); store.close(); return }
    // Left by restore.sh.
    File(dataDir, "restored").let { if (it.exists()) { store.afterRestore(); it.delete() } }
    // From when there was a password.
    store.setMeta("password_hash", null)
    startNightlyBackups(store, File(dataDir, "backups"))

    println("MaterialBox server $SERVER_VERSION listening on port $port")
    if (store.passkeys().isEmpty()) println("No passkey yet. Run sign-in-code.sh in the server folder for a code to sign in with.")
    embeddedServer(Netty, port = port, host = "0.0.0.0") { module(store, covers = Covers(System.getenv("MB_COVERS")), solver = Solver(System.getenv("MB_SOLVER")), domain = System.getenv("MB_DOMAIN")) }.start(wait = true)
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
