package app.spendsense.core.security

/** Encrypts small secrets with a key the app cannot export (Android Keystore in production). */
interface KeyWrapper {
    fun wrap(plaintext: ByteArray): SealedBox
    fun unwrap(box: SealedBox): ByteArray

    /** Deletes the key for good. Anything it protected can never be read again. */
    fun destroy() {}
}

class SealedBox(val iv: ByteArray, val ciphertext: ByteArray)

/** The database key exists but cannot be read, or the database exists without its key. */
class DatabaseKeyException(message: String, cause: Throwable? = null) : Exception(message, cause)
