package app.materialbox.server

import java.security.SecureRandom

/** One-time codes for signing in when every passkey is lost: 16 characters, far too many to guess. */
object RecoveryCodes {
    private const val LENGTH = 16
    private val random = SecureRandom()

    fun random(): String = String(CharArray(LENGTH) { Pairing.ALPHABET[random.nextInt(Pairing.ALPHABET.length)] })
    fun normalize(input: String) = Pairing.normalize(input)
    fun display(code: String) = code.chunked(4).joinToString("-")
}
