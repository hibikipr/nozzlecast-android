package com.victormanuel.nozzlecast.storage

import android.content.Context
import com.victormanuel.nozzlecast.core.scan.LookupCacheStorage
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class FileLookupCacheStorage(context: Context) : LookupCacheStorage {
    private val cacheDir = File(context.applicationContext.cacheDir, "filament_lookup").apply { mkdirs() }
    private val lock = Any()

    override fun read(key: String): String? = synchronized(lock) {
        val file = targetFile(key)
        if (!file.exists()) return null
        runCatching { file.readText() }.getOrNull()
    }

    override fun write(key: String, content: String) {
        synchronized(lock) {
            cacheDir.mkdirs()
            val target = targetFile(key)
            val tmp = File(cacheDir, "${target.name}.tmp")
            tmp.writeText(content)
            Files.move(
                tmp.toPath(),
                target.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        }
    }

    private fun targetFile(key: String): File {
        val safe = key.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "cache.json" }
        return File(cacheDir, safe)
    }
}
