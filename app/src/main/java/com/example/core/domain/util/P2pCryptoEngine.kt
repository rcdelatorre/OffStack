package com.example.core.domain.util

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.experimental.xor

/**
 * Pure JVM authenticated encryption utility for Wi-Fi Direct P2P chat frames.
 *
 * Uses `AES-256-GCM` with a fresh 12-byte IV and 16-byte salt per message.
 * Key derivation implements RFC 2898 `PBKDF2-HMAC-SHA256` directly over
 * `javax.crypto.Mac("HmacSHA256")` so it runs identically on Android API 24+
 * without depending on API 26-only `SecretKeyFactory` algorithms.
 *
 * Wire format: `ENC1:<saltB64>:<ivB64>:<cipherAndTagB64>`
 */
object P2pCryptoEngine {

    const val PREFIX = "ENC1:"
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BYTES = 32
    private const val GCM_TAG_BITS = 128
    private const val PBKDF2_ITERATIONS = 10_000
    private const val MAX_CACHE_ENTRIES = 16

    private val secureRandom = SecureRandom()
    private val keyCache = object : LinkedHashMap<String, ByteArray>(MAX_CACHE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ByteArray>?): Boolean {
            return size > MAX_CACHE_ENTRIES
        }
    }

    /** Returns true when a wire payload carries the [PREFIX] envelope header. */
    fun isEncryptedFrame(rawLine: String): Boolean = rawLine.startsWith(PREFIX)

    /**
     * Encrypts [plaintext] under [passphrase] with authenticated AES-256-GCM.
     * Uses a unique random salt and IV for every invocation.
     */
    fun encrypt(plaintext: String, passphrase: String): String {
        require(passphrase.isNotEmpty()) { "Passphrase must not be empty." }

        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { secureRandom.nextBytes(it) }
        val keyBytes = deriveKey(passphrase, salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        val encoder = Base64.getEncoder().withoutPadding()
        return buildString {
            append(PREFIX)
            append(encoder.encodeToString(salt))
            append(':')
            append(encoder.encodeToString(iv))
            append(':')
            append(encoder.encodeToString(ciphertext))
        }
    }

    /**
     * Attempts to verify and decrypt an `ENC1:` envelope with [passphrase].
     * Returns `null` if the format is invalid, tag verification fails, or the
     * passphrase does not match.
     */
    fun decrypt(envelope: String, passphrase: String): String? {
        if (!isEncryptedFrame(envelope) || passphrase.isEmpty()) return null

        val parts = envelope.removePrefix(PREFIX).split(':')
        if (parts.size != 3) return null

        return runCatching {
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(parts[0])
            val iv = decoder.decode(parts[1])
            val ciphertext = decoder.decode(parts[2])

            if (salt.size != SALT_BYTES || iv.size != IV_BYTES || ciphertext.size < 16) {
                return null
            }

            val keyBytes = deriveKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    /**
     * Computes a compact 4-character hex safety tag from a passphrase so peers
     * can visually confirm they entered matching keys without revealing secrets.
     */
    fun passphraseFingerprint(passphrase: String): String {
        if (passphrase.isBlank()) return ""
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec("offstack-p2p-fingerprint".toByteArray(Charsets.UTF_8), "HmacSHA256"))
        val digest = mac.doFinal(passphrase.toByteArray(Charsets.UTF_8))
        return digest.take(2).joinToString("") { "%02X".format(it) }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray): ByteArray {
        val saltHex = salt.joinToString("") { "%02x".format(it) }
        val cacheKey = "$saltHex:${passphrase.hashCode()}:${passphrase.length}"
        synchronized(keyCache) {
            keyCache[cacheKey]?.let { return it }
        }

        val derived = pbkdf2HmacSha256(
            password = passphrase.toByteArray(Charsets.UTF_8),
            salt = salt,
            iterations = PBKDF2_ITERATIONS,
            keyLengthBytes = KEY_BYTES,
        )
        synchronized(keyCache) {
            keyCache[cacheKey] = derived
        }
        return derived
    }

    private fun pbkdf2HmacSha256(
        password: ByteArray,
        salt: ByteArray,
        iterations: Int,
        keyLengthBytes: Int,
    ): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(password, "HmacSHA256"))

        val hashLen = mac.macLength
        val blocks = (keyLengthBytes + hashLen - 1) / hashLen
        val output = ByteArray(blocks * hashLen)

        for (blockIndex in 1..blocks) {
            val blockInput = ByteArray(salt.size + 4)
            System.arraycopy(salt, 0, blockInput, 0, salt.size)
            blockInput[salt.size] = (blockIndex ushr 24).toByte()
            blockInput[salt.size + 1] = (blockIndex ushr 16).toByte()
            blockInput[salt.size + 2] = (blockIndex ushr 8).toByte()
            blockInput[salt.size + 3] = blockIndex.toByte()

            var u = mac.doFinal(blockInput)
            val t = u.copyOf()

            for (round in 1 until iterations) {
                u = mac.doFinal(u)
                for (i in t.indices) {
                    t[i] = t[i] xor u[i]
                }
            }

            System.arraycopy(t, 0, output, (blockIndex - 1) * hashLen, hashLen)
        }

        return output.copyOf(keyLengthBytes)
    }
}
