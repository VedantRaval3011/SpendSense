package app.spendsense.core.database.security

import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PassphraseStoreTest {

    /** Reversible stand-in for the Android Keystore. */
    private class FakeKeyWrapper(private val mask: Byte = 0x5A) : KeyWrapper {
        override fun wrap(plaintext: ByteArray) =
            SealedBox(iv = ByteArray(12) { it.toByte() }, ciphertext = plaintext.map { (it.toInt() xor mask.toInt()).toByte() }.toByteArray())

        override fun unwrap(box: SealedBox) = box.ciphertext.map { (it.toInt() xor mask.toInt()).toByte() }.toByteArray()
    }

    private fun tempKeyFile(): File = File(Files.createTempDirectory("keys").toFile(), "database.key")

    @Test
    fun createsA64CharacterHexPassphraseOnce() {
        val file = tempKeyFile()
        val store = PassphraseStore(file, FakeKeyWrapper())
        assertFalse(store.hasKey())

        val first = store.getOrCreate()
        assertTrue(store.hasKey())
        assertEquals(64, first.size)
        assertTrue(String(first, Charsets.US_ASCII).matches(Regex("[0-9a-f]{64}")))

        val again = PassphraseStore(file, FakeKeyWrapper()).getOrCreate()
        assertContentEquals(first, again)
    }

    @Test
    fun neverWritesThePlainPassphraseToDisk() {
        val file = tempKeyFile()
        val passphrase = String(PassphraseStore(file, FakeKeyWrapper()).getOrCreate(), Charsets.US_ASCII)
        val onDisk = file.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(onDisk.contains(passphrase))
    }

    @Test
    fun corruptKeyFileFailsInsteadOfCreatingANewKey() {
        val file = tempKeyFile()
        PassphraseStore(file, FakeKeyWrapper()).getOrCreate()
        file.writeBytes(byteArrayOf(9, 9, 9))
        assertFailsWith<DatabaseKeyException> { PassphraseStore(file, FakeKeyWrapper()).getOrCreate() }
        assertContentEquals(byteArrayOf(9, 9, 9), file.readBytes(), "the damaged file must be left for recovery")
    }

    @Test
    fun keystoreFailureIsReportedAsKeyException() {
        val file = tempKeyFile()
        PassphraseStore(file, FakeKeyWrapper()).getOrCreate()
        val broken = object : KeyWrapper {
            override fun wrap(plaintext: ByteArray) = error("unused")
            override fun unwrap(box: SealedBox): ByteArray = throw javax.crypto.AEADBadTagException("tag mismatch")
        }
        assertFailsWith<DatabaseKeyException> { PassphraseStore(file, broken).getOrCreate() }
    }
}
