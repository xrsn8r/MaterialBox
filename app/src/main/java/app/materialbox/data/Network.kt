package app.materialbox.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Whether the phone has a working internet connection, kept up to date. */
class NetworkMonitor(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val _online = MutableStateFlow(check())
    val online: StateFlow<Boolean> = _online

    init {
        runCatching {
            cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { _online.value = check() }
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    _online.value = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                }
                override fun onLost(network: Network) { _online.value = check() }
            })
        }
    }

    private fun check(): Boolean = runCatching {
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork) ?: return@runCatching false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)
}

/** A failure explained for people rather than developers. */
data class Failure(val title: String, val message: String, val offline: Boolean = false)

/**
 * Turns an exception from loading [what] (e.g. "this title", "streams") into a plain message.
 * [online] is the phone's connection state when it failed.
 */
fun explain(error: Throwable, online: Boolean, what: String): Failure {
    if (error is NoAddonsException) return Failure("No addons yet", "Add an addon in Settings to load $what.")
    if (!online) return Failure("You're offline", "Connect to the internet and try again.", offline = true)
    val msg = error.message.orEmpty()
    val http = Regex("""HTTP (\d{3})""").find(msg)?.groupValues?.get(1)?.toIntOrNull()
    return when {
        http == 404 -> Failure("Not found", "Your addon doesn't have $what.")
        http == 401 || http == 403 -> Failure("Addon refused", "Your addon refused the request. Its configuration or debrid key may have expired.")
        http == 429 -> Failure("Too many requests", "Your addon is rate-limiting requests. Wait a moment and try again.")
        http != null && http >= 500 -> Failure("Addon is having trouble", "Your addon's server answered with an error ($http). It may be down; try again shortly.")
        error is SocketTimeoutException || error is InterruptedIOException ->
            Failure("Took too long", "Your addon didn't answer in time. It may be busy; try again.")
        error is UnknownHostException || error is ConnectException ->
            Failure("Couldn't reach your addon", "The addon's server can't be reached right now.")
        error is SSLException -> Failure("Secure connection failed", "The addon's server certificate couldn't be verified.")
        error is SerializationException || error is IllegalArgumentException ->
            Failure("Unexpected answer", "Your addon sent something MaterialBox couldn't read.")
        error is IOException && msg.isNotBlank() -> Failure("Couldn't load $what", msg)
        else -> Failure("Couldn't load $what", msg.ifBlank { "Something went wrong. Try again." })
    }
}
