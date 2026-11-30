package app.spendsense.core.security

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom

/**
 * Creates and keeps the SQLCipher passphrase.
 *
 * On first use a random 256-bit secret is generated, hex-encoded, encrypted by [wrapper] and
 * written to [file] (in no-backup storage). The plain passphrase never touches disk.
 * If the stored key can't be read, this fails instead of creating a new key, because a new
 * key would silently orphan the existing encrypted database.
 */
class PassphraseStore(
    private val file: File,
    private val wrapper: KeyWrapper,
    private val random: SecureRandom = SecureRandom(),
) {

    fun hasKey(): Boolean = file.exists()

    /** Deletes the key file and the Keystore key that wraps it. Used by "Delete all data". */
    @Synchronized
    fun destroy() {
        file.delete()
        File(file.parentFile, "${file.name}.tmp").delete()
        wrapper.destroy()
    }

    @Synchronized
    fun getOrCreate(): ByteArray = if (file.exists()) read() else create()

    private fun create(): ByteArray {
        val secret = ByteArray(SECRET_BYTES).also(random::nextBytes)
        val passphrase = secret.toHex().toByteArray(Charsets.US_ASCII)
        secret.fill(0)
        val box = wrapper.wrap(passphrase)
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        DataOutputStream(tmp.outputStream().buffered()).use { out ->
            out.writeByte(FORMAT_VERSION)
            out.writeShort(box.iv.size)
            out.write(box.iv)
            out.writeInt(box.ciphertext.size)
            out.write(box.ciphertext)
        }
        if (!tmp.renameTo(file)) {
            tmp.delete()
            throw DatabaseKeyException("Could not save the database key")
        }
        return passphrase
    }

    private fun read(): ByteArray = try {
        DataInputStream(file.inputStream().buffered()).use { input ->
            val version = input.readUnsignedByte()
            if (version != FORMAT_VERSION) throw DatabaseKeyException("Unknown key file version $version")
            val iv = ByteArray(input.readUnsignedShort()).also(input::readFully)
            val ciphertextSize = input.readInt()
            if (ciphertextSize !in 1..MAX_CIPHERTEXT) throw DatabaseKeyException("Corrupt key file")
            val ciphertext = ByteArray(ciphertextSize).also(input::readFully)
            wrapper.unwrap(SealedBox(iv, ciphertext))
        }
    } catch (e: DatabaseKeyException) {
        throw e
    } catch (e: IOException) {
        throw DatabaseKeyException("Database key file is unreadable", e)
    } catch (e: GeneralSecurityException) {
        throw DatabaseKeyException("Database key could not be decrypted", e)
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private companion object {
        const val FORMAT_VERSION = 1
        const val SECRET_BYTES = 32
        const val MAX_CIPHERTEXT = 4096
    }
}
