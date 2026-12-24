package app.materialbox.server

import io.ktor.http.HttpHeaders
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.header
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Who is asking, for limits on guesses. Every request arrives through Caddy, so the connection's own
 * address is always the same; Caddy puts the visitor's in X-Forwarded-For (and drops one the visitor
 * sent). That header only counts when the connection comes from this machine or a private network.
 */
fun ApplicationCall.visitor(): String {
    val connection = request.local.remoteAddress
    return visitorOf(connection, request.header(HttpHeaders.XForwardedFor))
}

internal fun visitorOf(connection: String, forwardedFor: String?): String {
    val from = address(connection)
    val inside = from == null || from.isLoopbackAddress || from.isSiteLocalAddress || from.isLinkLocalAddress || (from is Inet6Address && (from.address[0].toInt() and 0xfe) == 0xfc)
    val visitor = forwardedFor?.takeIf { inside }?.substringAfterLast(',')?.trim()?.let(::address) ?: from ?: return connection
    // One home gets a whole /64 of IPv6 addresses.
    return if (visitor is Inet6Address) visitor.address.take(8).joinToString("") { "%02x".format(it) } else visitor.hostAddress
}

/** Only addresses, never names: those would be looked up. */
private fun address(text: String): InetAddress? =
    text.removePrefix("[").removeSuffix("]").takeIf { it.isNotEmpty() && (it.all { c -> c.isDigit() || c == '.' } || ':' in it) }
        ?.let { runCatching { InetAddress.getByName(it) }.getOrNull() }
