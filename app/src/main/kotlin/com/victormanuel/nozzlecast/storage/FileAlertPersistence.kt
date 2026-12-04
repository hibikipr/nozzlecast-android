package com.victormanuel.nozzlecast.storage

import android.content.Context
import com.victormanuel.nozzlecast.core.model.AlertFeedState
import com.victormanuel.nozzlecast.core.network.NozzleCastJson
import com.victormanuel.nozzlecast.core.storage.AlertPersistence
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class FileAlertPersistence(context: Context) : AlertPersistence {
    private val appContext = context.applicationContext
    private val stateFile = File(appContext.filesDir, "alert_feed_state.json")
    private val photosDir = File(appContext.filesDir, "alert_photos").apply { mkdirs() }
    private val lock = Any()

    override fun loadState(): AlertFeedState = synchronized(lock) {
        if (!stateFile.exists()) return AlertFeedState()
        return runCatching {
            NozzleCastJson.decodeFromString<AlertFeedState>(stateFile.readText())
        }.getOrElse {
            AlertFeedState()
        }
    }

    override fun saveState(state: AlertFeedState) {
        synchronized(lock) {
            stateFile.parentFile?.mkdirs()
            val tmp = File(stateFile.parentFile, "${stateFile.name}.tmp")
            tmp.writeText(NozzleCastJson.encodeToString(state))
            Files.move(
                tmp.toPath(),
                stateFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        }
    }

    override fun saveImage(entryId: String, bytes: ByteArray) {
        synchronized(lock) {
            photosDir.mkdirs()
            val target = photoFile(entryId)
            val tmp = File(photosDir, "${target.name}.tmp")
            tmp.writeBytes(bytes)
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        }
    }

    override fun loadImage(entryId: String): ByteArray? = synchronized(lock) {
        val file = photoFile(entryId)
        if (!file.exists()) return null
        runCatching { file.readBytes() }.getOrNull()
    }

    override fun deleteImage(entryId: String) {
        synchronized(lock) {
            photoFile(entryId).delete()
        }
    }

    override fun clearImages() {
        synchronized(lock) {
            photosDir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun photoFile(entryId: String): File {
        val sanitized = entryId.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "img" }
        return File(photosDir, "$sanitized.img")
    }
}
