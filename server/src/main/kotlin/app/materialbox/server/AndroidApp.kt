package app.materialbox.server

import java.util.Base64

/**
 * Lets the MaterialBox app on Android use this server's passkeys. Android asks the server which apps
 * may ([assetLinks]), and then signs with [ORIGIN] where a browser would use the page's address.
 */
internal object AndroidApp {
    private const val PACKAGE = "app.materialbox"
    /** SHA-256 of the certificate releases are signed with. It's public: every APK carries it. */
    private const val CERTIFICATE = "388bf69740f247843a1f586fdc9963de8f915d5f23a2addc61ecbc32ba76c144"

    val ORIGIN = "android:apk-key-hash:" + Base64.getUrlEncoder().withoutPadding().encodeToString(CERTIFICATE.hexToByteArray())

    /** Served at /.well-known/assetlinks.json. */
    val assetLinks = """[{"relation":["delegate_permission/common.handle_all_urls","delegate_permission/common.get_login_creds"],""" +
        """"target":{"namespace":"android_app","package_name":"$PACKAGE","sha256_cert_fingerprints":["${CERTIFICATE.uppercase().chunked(2).joinToString(":")}"]}}]"""
}
