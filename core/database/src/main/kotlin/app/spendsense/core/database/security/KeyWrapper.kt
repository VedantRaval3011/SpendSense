package app.spendsense.core.database.security

/** Encrypts small secrets with a key the app cannot export (Android Keystore in production). */
interface KeyWrapper {
    fun wrap(plaintext: ByteArray): SealedBox
    fun unwrap(box: SealedBox): ByteArray
}

class SealedBox(val iv: ByteArray, val ciphertext: ByteArray)

/** The database key exists but cannot be read, or the database exists without its key. */
class DatabaseKeyException(message: String, cause: Throwable? = null) : Exception(message, cause)
