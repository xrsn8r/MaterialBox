package app.materialbox.server

import io.ktor.server.routing.Route
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.response.header
import io.ktor.server.routing.post
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.server.response.respondBytes

/** Syncing for every app, and a copy of everything. */
internal fun Route.syncRoutes(access: Access, music: MusicLive, jsonFormat: Json) = with(access) {
    get("/backup") {
        if (call.needsConfirming()) return@get
        val name = "materialbox-${java.time.LocalDate.now()}.db"
        call.response.header(HttpHeaders.ContentDisposition, ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, name).toString())
        call.respondBytes(store.export(), ContentType.Application.OctetStream)
    }

    post("/sync") {
        val req = call.receive<SyncRequest>()
        if (req.profile != ACCOUNT_SCOPE && store.profile(req.profile) == null) {
            call.respond(HttpStatusCode.NotFound, ApiError("No such profile"))
            return@post
        }
        validate(req, jsonFormat)
        val result = store.sync(req.profile, req.since, req.changes)
        call.respond(SyncResponse(result.seq, result.changes, result.more))
    }

    // The same for MB Music, MB Tube and MB Books, each in a space of its own (see musicScope).
    for ((app, scope) in mapOf("music" to ::musicScope, "tube" to ::tubeScope, "books" to ::booksScope)) {
        post("/$app/sync") {
            val req = call.receive<SyncRequest>()
            if (store.profile(req.profile) == null) { call.respond(HttpStatusCode.NotFound, ApiError("No such profile")); return@post }
            validate(req, jsonFormat)
            val result = store.sync(scope(req.profile), req.since, req.changes)
            call.respond(SyncResponse(result.seq, result.changes, result.more))
        }
        // Starting over, when the key to what's there is lost.
        delete("/$app/{profile}") {
            val id = call.parameters["profile"]!!
            if (store.profile(id) == null) { call.respond(HttpStatusCode.NotFound, ApiError("No such profile")); return@delete }
            store.clear(scope(id))
            if (app == "music") music.clear(id)
            call.respond(HttpStatusCode.NoContent)
        }
    }
}

private fun validate(req: SyncRequest, json: Json) {
    require(req.since >= 0) { "since must be 0 or more" }
    require(req.changes.size <= Limits.MAX_CHANGES) { "At most ${Limits.MAX_CHANGES} changes per request" }
    for (c in req.changes) {
        require(c.kind.isNotEmpty() && c.kind.length <= Limits.MAX_KIND) { "Bad kind" }
        require(c.key.isNotEmpty() && c.key.length <= Limits.MAX_KEY) { "Bad key" }
        require(c.updatedAt > 0) { "Bad updatedAt" }
        c.value?.let { v ->
            require(json.encodeToString(JsonElement.serializer(), v).length <= Limits.MAX_VALUE_CHARS) { "Value too large" }
        }
    }
}
