package org.openfactor.app

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SyncVaultTest {
    private fun context(): Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun sample(token: String = "secret-token-value") = SyncSession(
        server = "https://sync.example.com",
        username = "athlete",
        serverId = "server-1",
        accountId = "account-1",
        sessionId = "session-1",
        token = token,
        generation = "gen-1",
    )

    @Test
    fun saveLoadOverwriteAndClear() {
        val context = context()
        val vault = SyncVault(context)
        vault.clear()
        try {
            assertFalse(SyncVault.exists(context))
            assertNull(vault.load())
            val first = sample()
            vault.save(first)
            assertTrue(SyncVault.exists(context))
            assertEquals(first, SyncVault(context).load())
            val stored = File(context.noBackupFilesDir, "sync-session.bin").readBytes()
            assertFalse(String(stored, Charsets.ISO_8859_1).contains(first.token))
            assertFalse(String(stored, Charsets.ISO_8859_1).contains(first.username))
            val second = sample(token = "rotated-token-value")
            vault.save(second)
            assertEquals(second, vault.load())
            vault.clear()
            assertFalse(SyncVault.exists(context))
            assertNull(vault.load())
        } finally {
            vault.clear()
        }
    }

    @Test
    fun damagedStoredBytesAreRejected() {
        val context = context()
        val vault = SyncVault(context)
        vault.clear()
        try {
            vault.save(sample())
            val file = File(context.noBackupFilesDir, "sync-session.bin")
            val bytes = file.readBytes()
            bytes[bytes.lastIndex] = (bytes.last() + 1).toByte()
            file.writeBytes(bytes)
            assertNull(vault.load())
        } finally {
            vault.clear()
        }
    }
}
