package org.openfactor.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What is kept on the phone: a key that can be used but not read, and a photo with nothing but a plate in it. */
class AiVaultTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val file get() = File(context.noBackupFilesDir, AiVault.FILE_NAME)
    private val vault = AiVault(context)
    private val key = "sk-test-0123456789abcdef"
    private val claude = AiConnection(AiProvider.ANTHROPIC, AiModel("claude-sonnet-5-6", "Claude Sonnet 5.6"))

    @Before @After fun empty() = vault.clear()

    @Test fun aKeyComesBackWholeAndIsNowhereToBeRead() {
        vault.save(claude, key)
        val kept = AiVault(context).load() as AiKept.Whole
        assertEquals(claude to key, kept.connection to kept.key)
        assertTrue("outside every backup", file.exists())
        context.dataDir.walkTopDown().filter { it.isFile && it.length() < 5_000_000 }.forEach { assertFalse(it.path, key in String(it.readBytes(), Charsets.ISO_8859_1)) }
    }

    @Test fun removingAKeyLeavesNothingToOpenACopyWith() {
        vault.save(claude, key)
        val copy = file.readBytes()
        vault.clear()
        assertEquals(AiKept.Nothing, vault.load())
        assertFalse(file.exists())
        assertFalse(KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias(AiVault.ALIAS))
        file.writeBytes(copy)
        assertEquals(AiKept.Lost(claude), vault.load())
    }

    @Test fun aPhoneThatLostItsKeyStoreSaysSoAndCanStartAgain() {
        vault.save(claude, key)
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(AiVault.ALIAS)
        assertEquals(AiKept.Lost(claude), vault.load())
        vault.save(claude, "another-key-123")
        assertEquals("another-key-123", (vault.load() as AiKept.Whole).key)
    }

    @Test fun aKeyCannotBePointedAtAnotherServer() {
        val mine = AiConnection(AiProvider.CUSTOM, AiModel("plate"), "https://mine.example")
        vault.save(mine, key)
        file.writeBytes(String(file.readBytes(), Charsets.ISO_8859_1).replace("mine.example", "evil.example").toByteArray(Charsets.ISO_8859_1))
        assertTrue(vault.load() is AiKept.Lost)
        file.writeBytes(byteArrayOf(1, 0, 0, 9, 9))
        assertEquals(AiKept.Nothing, vault.load())
    }

    private fun photo(width: Int, height: Int): ByteArray {
        val pixels = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE); for (x in 0 until width / 2) for (y in 0 until height / 2) setPixel(x, y, Color.RED) }
        return ByteArrayOutputStream().also { pixels.compress(Bitmap.CompressFormat.JPEG, 95, it) }.toByteArray()
    }

    @Test fun aPhotoIsSentSmallUprightAndWithoutItsStory() {
        val file = File(context.cacheDir, "story.jpg").apply { writeBytes(photo(2400, 1200)) }
        ExifInterface(file.path).run {
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_ROTATE_90.toString())
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "23/1,1/1,0/1"); setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "N"); setAttribute(ExifInterface.TAG_MODEL, "SecretPhone")
            saveAttributes()
        }
        assertTrue("SecretPhone" in String(file.readBytes(), Charsets.ISO_8859_1))
        val sent = mealPhoto(file.readBytes())!!
        assertFalse("SecretPhone" in String(sent, Charsets.ISO_8859_1) || "Exif" in String(sent, Charsets.ISO_8859_1))
        val seen = BitmapFactory.decodeByteArray(sent, 0, sent.size)
        assertEquals(640 to 1280, seen.width to seen.height)
        // The red quarter was top left; turned upright it is top right.
        assertTrue(Color.red(seen.getPixel(560, 80)) > 200 && Color.blue(seen.getPixel(80, 80)) > 200)
        file.delete()
    }

    @Test fun onlyWhatTheScreenShowedIsSentAndNonsenseIsNot() {
        val part = mealPhoto(photo(800, 400), 0, android.graphics.Rect(0, 0, 400, 200))!!.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        assertEquals(400 to 200, part.width to part.height)
        assertTrue(Color.red(part.getPixel(390, 190)) > 200)
        assertNull(mealPhoto("not a picture".toByteArray()))
        assertNull(mealPhoto(ByteArray(0)))
    }
}
