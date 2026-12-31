package app.materialbox.server

import io.ktor.server.routing.Route
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post

/** Signing in without a session: passkeys, codes and recovery codes. Each has a limit of its own, see [module]. */
internal fun Route.signInRoutes(access: Access) = with(access) {
    rateLimit(RateLimitName("pair")) {
        post("/pair/start") {
            val p = call.receive<PairStart>().let {
                require((it.key?.length ?: 0) <= Limits.MAX_HANDOVER) { "That key is too long" }
                pairing.start(it.deviceName, it.web, it.key)
            }
            call.respond(PairCode(Pairing.display(p.code), p.secret, Pairing.TTL_MS / 1000, 3))
        }
        post("/pair/poll") {
            when (val r = pairing.poll(call.receive<PairPoll>().secret)) {
                Pairing.Poll.Waiting -> call.respond(HttpStatusCode.Accepted, ApiError("Waiting for approval"))
                Pairing.Poll.Gone -> call.respond(HttpStatusCode.Gone, ApiError("This code has expired"))
                is Pairing.Poll.Approved -> call.respond(r.login)
            }
        }
        post("/passkeys/login/start") {
            val (id, options) = passkeys.startSignIn()
            call.respond(PasskeyStart(id, options))
        }
        post("/passkeys/login/finish") {
            val req = call.receive<PasskeyFinish>()
            passkeys.finishSignIn(req.id, req.credential)
            call.respond(signIn(req.deviceName, web = req.web, confirm = true))
        }
        authenticate("device") {
            // A code for this device to show, which signs in whoever types it on a new one.
            post("/pair/offer") {
                if (store.isWeb(call.deviceId()) && call.needsConfirming()) return@post
                val o = pairing.offer(call.deviceId(), call.receive<PairOffer>().direct)
                call.respond(PairCode(Pairing.display(o.code), o.secret, Pairing.OFFER_MS / 1000, 2))
            }
            post("/pair/offered") {
                val o = pairing.offered(call.receive<PairPoll>().secret, call.deviceId())
                val taker = o?.taker
                if (o == null) call.respond(HttpStatusCode.Gone, ApiError("This code has expired"))
                else if (taker == null) call.respond(HttpStatusCode.Accepted, ApiError("Waiting for the code to be typed"))
                else call.respond(PairInfo(taker.deviceName, taker.key))
            }
            post("/confirm/passkey") {
                val req = call.receive<PasskeyFinish>()
                passkeys.finishSignIn(req.id, req.credential)
                confirm(call.deviceId())
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
    rateLimit(RateLimitName("claim")) {
        post("/pair/claim") {
            val req = call.receive<PairClaim>()
            require((req.key?.length ?: 0) <= Limits.MAX_HANDOVER) { "That key is too long" }
            val p = pairing.claim(req.code, req.deviceName, web = false, req.key) { signIn(it.deviceName, it.web, confirm = false) }
            if (p == null) call.respond(HttpStatusCode.BadRequest, ApiError("That code is wrong or has expired"))
            else call.respond(PairCode(Pairing.display(p.code), p.secret, Pairing.TTL_MS / 1000, 1))
        }
    }
    rateLimit(RateLimitName("pin")) {
        authenticate("device") {
            // Look a code up first so the approving screen can say which device it is.
            post("/pair/lookup") {
                val p = pairing.find(call.receive<PairApprove>().code)
                if (p == null) call.respond(HttpStatusCode.NotFound, ApiError("No device is waiting with that code"))
                else call.respond(PairInfo(p.deviceName, p.key))
            }
            post("/pair/approve") {
                // A browser's sign-in expires; it mustn't be able to quietly make itself one that doesn't.
                if (store.isWeb(call.deviceId()) && call.needsConfirming()) return@post
                val req = call.receive<PairApprove>()
                require((req.box?.length ?: 0) <= Limits.MAX_HANDOVER) { "That's too long to pass on" }
                val ok = pairing.approve(req.code) { p -> signIn(p.deviceName, p.web, confirm = false).copy(box = req.box) }
                if (ok) call.respond(HttpStatusCode.NoContent)
                else call.respond(HttpStatusCode.NotFound, ApiError("No device is waiting with that code"))
            }
        }
    }

    rateLimit(RateLimitName("login")) {
        // The password's old address, so that apps from before 1.27.0 can say what to do instead.
        post("/login") { call.respond(HttpStatusCode.Forbidden, ApiError("There's no password any more. Use a passkey or a code, and update MaterialBox.")) }
        post("/recovery") {
            val req = call.receive<RecoveryLogin>()
            if (store.useOwnersCode(req.code)) call.respond(signIn(req.deviceName, web = true, confirm = true))
            else call.respond(HttpStatusCode.Forbidden, ApiError(WRONG_CODE))
        }
        authenticate("device") {
            post("/confirm") {
                if (!store.useOwnersCode(call.receive<ConfirmCode>().code)) {
                    call.respond(HttpStatusCode.Forbidden, ApiError(WRONG_CODE))
                    return@post
                }
                confirm(call.deviceId())
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}

/** For a device that is signed in: its account's passkeys, recovery codes and devices. */
internal fun Route.securityRoutes(access: Access) = with(access) {
    // Signing in: passkeys and recovery codes.
    get("/security") {
        val list = store.passkeys().map { PasskeyInfo(it.id, it.name, it.createdAt, it.lastUsed) }
        call.respond(Security(list, store.recoveryCodesLeft(), isConfirmed(call.deviceId())))
    }
    post("/passkeys/add/start") {
        if (call.needsConfirming()) return@post
        val (id, options) = passkeys.startAdding(call.deviceId())
        call.respond(PasskeyStart(id, options))
    }
    post("/passkeys/add/finish") {
        val req = call.receive<PasskeyFinish>()
        passkeys.finishAdding(req.id, call.deviceId(), req.credential, req.name)
        call.respond(HttpStatusCode.NoContent)
    }
    patch("/passkeys/{id}") {
        if (store.renamePasskey(call.parameters["id"]!!, call.receive<PasskeyName>().name)) call.respond(HttpStatusCode.NoContent)
        else call.respond(HttpStatusCode.NotFound, ApiError("No such passkey"))
    }
    delete("/passkeys/{id}") {
        if (call.needsConfirming()) return@delete
        if (store.removePasskey(call.parameters["id"]!!)) call.respond(HttpStatusCode.NoContent)
        else call.respond(HttpStatusCode.Conflict, ApiError("One passkey you've signed in with has to stay"))
    }
    post("/recovery-codes") {
        if (call.needsConfirming()) return@post
        call.respond(RecoveryCodeList(store.newRecoveryCodes()))
    }
    post("/logout") {
        kick(call.deviceId())
        store.removeDevice(call.deviceId())
        call.respond(HttpStatusCode.NoContent)
    }

    get("/devices") {
        val me = call.deviceId()
        call.respond(store.devices().map { it.copy(current = it.id == me) })
    }
    delete("/devices/{id}") {
        kick(call.parameters["id"]!!)
        if (store.removeDevice(call.parameters["id"]!!)) call.respond(HttpStatusCode.NoContent)
        else call.respond(HttpStatusCode.NotFound, ApiError("No such device"))
    }
}

private const val WRONG_CODE = "That code isn't right, has expired or was used before"
