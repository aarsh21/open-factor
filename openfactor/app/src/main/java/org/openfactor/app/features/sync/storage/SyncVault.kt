package org.openfactor.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONException
import org.json.JSONObject

internal data class SyncSession(
    val server: String,
    val username: String,
    val serverId: String,
    val accountId: String,
    val sessionId: String,
    val token: String,
    val generation: String,
)

internal class SyncVault(context: Context) {
    private val appContext = context.applicationContext ?: context
    private val file = sessionFile(appContext)

    @Synchronized
    fun save(session: SyncSession) {
        synchronized(FILE_LOCK) {
            val encrypted = encrypt(serialize(session))
            val directory = file.parentFile
            if (directory != null && !directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
                throw IOException("Sync storage unavailable")
            }
            val atomic = AtomicFile(file)
            val output = atomic.startWrite()
            try {
                output.write(encrypted)
                atomic.finishWrite(output)
            } catch (failure: Exception) {
                atomic.failWrite(output)
                throw failure
            }
        }
    }

    @Synchronized
    fun load(): SyncSession? {
        synchronized(FILE_LOCK) {
            if (!sessionExists(appContext)) return null
            val encrypted = try {
                AtomicFile(file).openRead().use { readBounded(it) }
            } catch (_: IOException) {
                return null
            }
            return try {
                val key = existingKey() ?: return null
                val plain = decrypt(key, encrypted)
                val json = JSONObject(String(plain, Charsets.UTF_8))
                SyncSession(
                    server = requiredString(json, "server"),
                    username = requiredString(json, "username"),
                    serverId = requiredString(json, "serverId"),
                    accountId = requiredString(json, "accountId"),
                    sessionId = requiredString(json, "sessionId"),
                    token = requiredString(json, "token"),
                    generation = requiredString(json, "generation"),
                )
            } catch (_: GeneralSecurityException) {
                null
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }

    @Synchronized
    fun clear() {
        synchronized(FILE_LOCK) {
            AtomicFile(file).delete()
            file.delete()
            File(file.path + ".bak").delete()
        }
    }

    private fun serialize(session: SyncSession): ByteArray =
        JSONObject()
            .put("server", session.server)
            .put("username", session.username)
            .put("serverId", session.serverId)
            .put("accountId", session.accountId)
            .put("sessionId", session.sessionId)
            .put("token", session.token)
            .put("generation", session.generation)
            .toString()
            .toByteArray(Charsets.UTF_8)

    private fun requiredString(json: JSONObject, name: String): String {
        if (!json.has(name) || json.isNull(name)) throw IllegalArgumentException("Missing field")
        return json.opt(name) as? String ?: throw IllegalArgumentException("Invalid field")
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val key = keyForWrite()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain)
        val result = ByteArray(2 + iv.size + ciphertext.size)
        result[0] = FORMAT_VERSION
        result[1] = iv.size.toByte()
        System.arraycopy(iv, 0, result, 2, iv.size)
        System.arraycopy(ciphertext, 0, result, 2 + iv.size, ciphertext.size)
        return result
    }

    private fun decrypt(key: SecretKey, encrypted: ByteArray): ByteArray {
        if (encrypted.size < 3 || encrypted[0] != FORMAT_VERSION) throw GeneralSecurityException("Invalid data")
        val ivSize = encrypted[1].toInt() and 0xff
        if (ivSize !in 12..16 || encrypted.size <= 2 + ivSize) throw GeneralSecurityException("Invalid data")
        val iv = encrypted.copyOfRange(2, 2 + ivSize)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return cipher.doFinal(encrypted, 2 + ivSize, encrypted.size - 2 - ivSize)
    }

    private fun existingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun keyForWrite(): SecretKey {
        existingKey()?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun readBounded(input: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > MAX_ENCRYPTED_BYTES) throw IOException("Stored session too large")
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    companion object {
        private const val FORMAT_VERSION: Byte = 1
        private const val KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "openfactor.sync.session.v1"
        private const val FILE_NAME = "sync-session.bin"
        private const val MAX_ENCRYPTED_BYTES = 65_536
        private val FILE_LOCK = Any()

        private fun sessionFile(context: Context): File =
            File((context.applicationContext ?: context).noBackupFilesDir, FILE_NAME)

        private fun sessionExists(context: Context): Boolean {
            val file = sessionFile(context)
            return file.exists() || File(file.path + ".bak").exists()
        }

        fun exists(context: Context): Boolean = synchronized(FILE_LOCK) { sessionExists(context) }
    }
}
