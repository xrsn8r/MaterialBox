package app.materialbox.server

import java.util.Base64

/**
 * Lets the MaterialBox and MB Music apps on Android use this server's passkeys. Android asks the server
 * which apps may ([assetLinks]), and then signs with one of [origins] where a browser would use the
 * page's address.
 */
internal object AndroidApp {
    /** Each app with the SHA-256 of the certificate its releases are signed with. It's public: every APK carries it. */
    private val apps = mapOf(
        "app.materialbox" to "388bf69740f247843a1f586fdc9963de8f915d5f23a2addc61ecbc32ba76c144",
        "app.materialbox.music" to "19fec805f2c2cf5512a58317ca3342338bc9c8176968eca666db28a643defdfc",
    )

    val origins: Set<String> = apps.values.map { "android:apk-key-hash:" + Base64.getUrlEncoder().withoutPadding().encodeToString(it.hexToByteArray()) }.toSet()

    /** Served at /.well-known/assetlinks.json. */
    val assetLinks = apps.entries.joinToString(",", "[", "]") { (name, certificate) ->
        """{"relation":["delegate_permission/common.handle_all_urls","delegate_permission/common.get_login_creds"],""" +
            """"target":{"namespace":"android_app","package_name":"$name","sha256_cert_fingerprints":["${certificate.uppercase().chunked(2).joinToString(":")}"]}}"""
    }
}
