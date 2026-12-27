package io.github.sayururehan.wally.core

import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Also runs on Android, whose encryption code is a different one. */
class SealedFileTest {
    private val text = "{\"app\":\"wally\",\"note\":\"රුපියල් ₨\"}\n".repeat(2000)
    private val key = SealedFile.Key.of("a good password", rounds = 1000)
    private val file = SealedFile.seal(text, key)

    @Test fun opensWithTheRightPassword() {
        assertTrue(SealedFile.isSealed(file)); assertEquals(text, SealedFile.open(file, "a good password"))
        assertTrue("is compressed", file.size < text.length / 10)
    }
    @Test fun staysShutOtherwise() {
        for (p in listOf("a good passwor", "A good password", "")) assertThrows(SealedFile.CannotOpen::class.java) { SealedFile.open(file, p) }
    }
    @Test fun noticesAnyChange() {
        for (i in listOf(0, 9, 14, 30, 45, file.size / 2, file.size - 1)) {
            val changed = file.copyOf().also { it[i] = (it[i] + 1).toByte() }
            assertThrows("byte $i", SealedFile.CannotOpen::class.java) { SealedFile.open(changed, "a good password") }
        }
        assertThrows(SealedFile.CannotOpen::class.java) { SealedFile.open(file.copyOf(file.size - 5), "a good password") }
        assertThrows(SealedFile.CannotOpen::class.java) { SealedFile.open(ByteArray(3), "a good password") }
    }
    @Test fun aStoredKeyWritesFilesThePasswordOpens() {
        val stored = SealedFile.Key.decode(key.encode())!!
        assertEquals("x", SealedFile.open(SealedFile.seal("x", stored), "a good password"))
        assertFalse("never the same bytes twice", SealedFile.seal("x", key).contentEquals(SealedFile.seal("x", key)))
        assertEquals(null, SealedFile.Key.decode("nonsense"))
    }
    /** Written by a separate program (Python), so the described layout is the real one. */
    @Test fun opensAFileMadeByOtherSoftware() {
        val made = Base64.getDecoder().decode(
            "V0FMTFlCSzEAAAPoAAECAwQFBgcICQoLDA0ODwABAgMEBQYHCAkKC4Z9nrjm6lRW8EAdXRYKh3oBxLObGjja0CqObmNaYPMqF7gw1CAjwU4c8j5GtXfk5ogf/Q==",
        )
        assertEquals("{\"app\":\"wally\"}", SealedFile.open(made, "pässword රු 1"))
    }
}
