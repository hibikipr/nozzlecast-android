package com.victormanuel.nozzlecast.storage

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.victormanuel.nozzlecast.core.model.AlertCursor
import com.victormanuel.nozzlecast.core.model.AlertFeedState
import com.victormanuel.nozzlecast.core.model.AlertHistoryEntry
import com.victormanuel.nozzlecast.core.network.RelayAlertClient
import com.victormanuel.nozzlecast.core.storage.ReadResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class StoragePersistenceTests {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var filesRoot: File
    private lateinit var cacheRoot: File
    private lateinit var noBackupRoot: File
    private lateinit var isolatedContext: Context

    @Before
    fun setUp() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()
        filesRoot = tempFolder.newFolder("files")
        cacheRoot = tempFolder.newFolder("cache")
        noBackupRoot = tempFolder.newFolder("nobackup")
        isolatedContext = object : ContextWrapper(baseContext) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = filesRoot
            override fun getCacheDir(): File = cacheRoot
            override fun getNoBackupFilesDir(): File = noBackupRoot
        }
    }

    @Test
    fun `FileAlertPersistence returns empty state when file missing or corrupt`() {
        val persistence = FileAlertPersistence(isolatedContext)
        assertEquals(AlertFeedState(), persistence.loadState())

        File(filesRoot, "alert_feed_state.json").writeText("{not valid json")
        assertEquals(AlertFeedState(), persistence.loadState())
    }

    @Test
    fun `FileAlertPersistence round trips state and cleans temp files`() {
        val persistence = FileAlertPersistence(isolatedContext)
        val expected = AlertFeedState(
            history = listOf(
                AlertHistoryEntry(
                    id = "entry-1",
                    title = "Print Completed",
                    body = "Benchy finished",
                    receivedAtEpochMs = 1_700_000_000_000L,
                    isRead = false,
                    printerName = "Vic H2C",
                    timeSensitive = true,
                    hasPhoto = true,
                ),
            ),
            mutedAlerts = listOf(
                RelayAlertClient.MutedAlert(title = "Noisy", body = "Ignorable"),
            ),
            bambuddyCursor = AlertCursor(sourceKey = "https://bambuddy.local", lastId = 42),
            relayCursor = AlertCursor(sourceKey = "https://relay.local", lastId = 99),
            deviceKey = "android-test-device",
            unifiedPushEndpoint = "https://ntfy.local/up-topic",
            unifiedPushDistributor = "io.heckel.ntfy",
        )

        persistence.saveState(expected)

        assertEquals(expected, persistence.loadState())
        assertFalse(File(filesRoot, "alert_feed_state.json.tmp").exists())
    }

    @Test
    fun `FileAlertPersistence saves loads deletes and clears photos safely`() {
        val persistence = FileAlertPersistence(isolatedContext)
        val bytes = byteArrayOf(0x01, 0x02, 0x7F, 0x10)

        persistence.saveImage("alert/../id:42", bytes)
        assertArrayEquals(bytes, persistence.loadImage("alert/../id:42"))
        assertNull(persistence.loadImage("missing-id"))

        val photosDir = File(filesRoot, "alert_photos")
        assertTrue(photosDir.listFiles().orEmpty().all { it.parentFile == photosDir })

        persistence.deleteImage("alert/../id:42")
        assertNull(persistence.loadImage("alert/../id:42"))

        persistence.saveImage("a", byteArrayOf(1))
        persistence.saveImage("b", byteArrayOf(2))
        persistence.clearImages()
        assertNull(persistence.loadImage("a"))
        assertNull(persistence.loadImage("b"))
    }

    @Test
    fun `FileLookupCacheStorage round trips content and sanitizes keys`() {
        val cache = FileLookupCacheStorage(isolatedContext)
        assertNull(cache.read("ofd_all.json"))

        cache.write("../unsafe/key:name.json", """{"ok":true}""")
        assertEquals("""{"ok":true}""", cache.read("../unsafe/key:name.json"))

        val lookupDir = File(cacheRoot, "filament_lookup")
        val files = lookupDir.listFiles().orEmpty().toList()
        assertEquals(1, files.size)
        assertEquals(lookupDir, files.single().parentFile)
        assertFalse(files.single().name.contains("/"))
    }

    @Test
    fun `TinkEncryptedCredentialStore returns NotFound when absent and Unavailable without erasing ciphertext`() = runTest {
        val emptyStore = TinkEncryptedCredentialStore(isolatedContext)
        assertEquals(ReadResult.NotFound, emptyStore.read("bambuddy_server_url"))

        val ciphertext = "opaque-tink-ciphertext-do-not-wipe".encodeToByteArray()
        val credFile = File(noBackupRoot, "nozzlecast_credentials.pb")
        credFile.writeBytes(ciphertext)

        val relaunchedStore = TinkEncryptedCredentialStore(isolatedContext)
        val result = relaunchedStore.read("bambuddy_server_url")
        assertTrue("Expected ReadResult.Unavailable when AndroidKeyStore is missing, got $result", result is ReadResult.Unavailable)
        assertArrayEquals(ciphertext, credFile.readBytes())
    }
}
