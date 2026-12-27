package io.github.sayururehan.wally.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * A text file locked with a password. The layout, so that anyone can open their own file without Wally:
 *
 *     8 bytes   "WALLYBK1"
 *     4 bytes   PBKDF2 rounds, big-endian
 *     16 bytes  salt
 *     12 bytes  nonce
 *     the rest  AES-256-GCM of the gzipped text, with the 40 bytes above as associated data
 *
 * The key is PBKDF2-HMAC-SHA256 of the password.
 */
object SealedFile {
    private val MAGIC = "WALLYBK1".toByteArray()
    private const val SALT = 16
    private const val NONCE = 12
    private const val HEADER = 8 + 4 + SALT + NONCE
    const val ROUNDS = 600_000
    const val MIN_PASSWORD = 8

    /** Can't open the file: the password is wrong, or the file was changed. There is no telling which. */
    class CannotOpen : Exception()

    /** Made once from a password, which is slow on purpose. Keeping this instead of the password lets backups run by themselves. */
    class Key(val bytes: ByteArray, val salt: ByteArray, val rounds: Int) {
        fun encode(): String = listOf(bytes, salt).joinToString(":") { Base64.getEncoder().encodeToString(it) } + ":$rounds"

        companion object {
            fun of(password: String, salt: ByteArray = random(SALT), rounds: Int = ROUNDS): Key {
                val spec = PBEKeySpec(password.toCharArray(), salt, rounds, 256)
                return Key(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, salt, rounds)
            }
            fun decode(s: String): Key? = try {
                s.split(":").let { (k, salt, rounds) -> Key(Base64.getDecoder().decode(k), Base64.getDecoder().decode(salt), rounds.toInt()) }
            } catch (_: RuntimeException) { null }
        }
    }

    fun isSealed(file: ByteArray) = file.size > HEADER && file.copyOf(MAGIC.size).contentEquals(MAGIC)

    fun seal(text: String, key: Key): ByteArray {
        val nonce = random(NONCE)
        val header = ByteBuffer.allocate(HEADER).put(MAGIC).putInt(key.rounds).put(key.salt).put(nonce).array()
        val zipped = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(text.toByteArray()) } }.toByteArray()
        return header + cipher(Cipher.ENCRYPT_MODE, key, nonce, header).doFinal(zipped)
    }

    fun open(file: ByteArray, password: String): String {
        if (!isSealed(file)) throw CannotOpen()
        val header = file.copyOf(HEADER)
        val b = ByteBuffer.wrap(header, MAGIC.size, HEADER - MAGIC.size)
        val rounds = b.getInt()
        if (rounds !in 1..10_000_000) throw CannotOpen() // A damaged number would keep the phone busy for hours.
        val salt = ByteArray(SALT).also { b.get(it) }
        val nonce = ByteArray(NONCE).also { b.get(it) }
        return try {
            val zipped = cipher(Cipher.DECRYPT_MODE, Key.of(password, salt, rounds), nonce, header).doFinal(file, HEADER, file.size - HEADER)
            GZIPInputStream(ByteArrayInputStream(zipped)).use { it.readBytes().decodeToString() }
        } catch (_: GeneralSecurityException) {
            throw CannotOpen()
        } catch (_: IOException) {
            throw CannotOpen()
        }
    }

    private fun cipher(mode: Int, key: Key, nonce: ByteArray, header: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, SecretKeySpec(key.bytes, "AES"), GCMParameterSpec(128, nonce)); updateAAD(header)
    }
    private fun random(n: Int) = ByteArray(n).also { SecureRandom().nextBytes(it) }
}
