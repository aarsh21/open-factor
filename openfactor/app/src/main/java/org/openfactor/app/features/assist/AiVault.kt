package org.openfactor.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONException
import org.json.JSONObject

internal sealed interface AiKept {
    data object Nothing : AiKept
    /** The settings are here but the phone can no longer read the key. */
    data class Lost(val connection: AiConnection) : AiKept
    class Whole(val connection: AiConnection, val key: String) : AiKept
}

/**
 * Where a provider key lives: one file outside every backup, encrypted by a key that never leaves the phone's key
 * store. The settings beside it are readable but sealed with it, so a key can only ever go to the server it was given for.
 */
internal class AiVault(context: Context) {
    private val file = File((context.applicationContext ?: context).noBackupFilesDir, FILE_NAME)

    @Synchronized fun save(connection: AiConnection, key: String) {
        val about = connection.json().toString().toByteArray()
        val (iv, sealed) = try { seal(key, about) } catch (_: GeneralSecurityException) { again(key, about) } catch (_: ProviderException) { again(key, about) }
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).run { writeByte(VERSION); block(about); block(iv); block(sealed) }
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try { output.write(bytes.toByteArray()); atomic.finishWrite(output) } catch (failure: IOException) { atomic.failWrite(output); throw failure }
    }

    @Synchronized fun load(): AiKept {
        if (!there()) return AiKept.Nothing
        var connection: AiConnection? = null
        try {
            val input = DataInputStream(ByteArrayInputStream(AtomicFile(file).readFully()))
            if (input.readByte().toInt() != VERSION) return AiKept.Nothing
            val about = input.block()
            connection = JSONObject(String(about)).connection() ?: return AiKept.Nothing
            val iv = input.block()
            val sealed = input.block()
            val secret = secret() ?: return AiKept.Lost(connection)
            val key = Cipher.getInstance(CIPHER).run { init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, iv)); updateAAD(about); doFinal(sealed) }
            return AiKept.Whole(connection, String(key))
        } catch (_: IOException) {
        } catch (_: JSONException) {
        } catch (_: IllegalArgumentException) {
        } catch (_: GeneralSecurityException) {
        } catch (_: ProviderException) { }
        return connection?.let(AiKept::Lost) ?: AiKept.Nothing
    }

    /** The file goes, and so does the only thing that could ever read a copy of it. */
    @Synchronized fun clear() {
        AtomicFile(file).delete()
        runCatching { store().deleteEntry(ALIAS) }
    }

    private fun there() = file.exists() || File(file.path + ".bak").exists()

    /** A key store that was reset holds an entry it can no longer use. A fresh one replaces it, once. */
    private fun again(key: String, about: ByteArray): Pair<ByteArray, ByteArray> { store().deleteEntry(ALIAS); return seal(key, about) }

    private fun seal(key: String, about: ByteArray): Pair<ByteArray, ByteArray> = Cipher.getInstance(CIPHER).run {
        init(Cipher.ENCRYPT_MODE, secret() ?: newSecret())
        updateAAD(about)
        iv to doFinal(key.toByteArray())
    }

    private fun store() = KeyStore.getInstance(KEYSTORE).apply { load(null) }
    private fun secret() = store().getKey(ALIAS, null) as? SecretKey
    private fun newSecret(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).run {
        init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        generateKey()
    }

    private fun DataOutputStream.block(bytes: ByteArray) { writeInt(bytes.size); write(bytes) }
    private fun DataInputStream.block(): ByteArray {
        val size = readInt()
        if (size !in 1..16_384) throw IOException("Not a kept key")
        return ByteArray(size).also(::readFully)
    }

    private fun AiConnection.json() = JSONObject().put("provider", provider.name).put("server", server).put("model", model.id).put("name", model.name).put("photos", model.readsPhotos)
    /** A provider a later version dropped is no connection at all. */
    private fun JSONObject.connection() = AiProvider.named(getString("provider"))?.let {
        AiConnection(it, AiModel(getString("model"), getString("name"), getBoolean("photos")), getString("server"))
    }

    internal companion object {
        const val FILE_NAME = "ai-key.bin"
        const val ALIAS = "openfactor.ai.key.v1"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val VERSION = 1
    }
}
