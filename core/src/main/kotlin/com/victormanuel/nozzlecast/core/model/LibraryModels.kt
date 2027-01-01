package com.victormanuel.nozzlecast.core.model

import com.victormanuel.nozzlecast.core.network.BambuddyLibraryFileDto
import com.victormanuel.nozzlecast.core.network.BambuddyLibraryFolderDto
import com.victormanuel.nozzlecast.core.network.BambuddyProjectDto

data class LibraryFolder(
    val id: Int,
    val name: String,
    val parentId: Int?,
    val projectName: String?,
    val isExternal: Boolean,
    val fileCount: Int,
    val children: List<LibraryFolder>,
) {
    companion object {
        fun find(id: Int, tree: List<LibraryFolder>): LibraryFolder? {
            for (folder in tree) {
                if (folder.id == id) return folder
                find(id, folder.children)?.let { return it }
            }
            return null
        }

        fun map(dto: BambuddyLibraryFolderDto): LibraryFolder = LibraryFolder(
            id = dto.id,
            name = dto.name,
            parentId = dto.parentId,
            projectName = dto.projectName,
            isExternal = dto.isExternal ?: false,
            fileCount = dto.fileCount ?: 0,
            children = dto.children.orEmpty().map(::map),
        )
    }
}

data class LibraryFile(
    val id: Int,
    val folderId: Int?,
    val filename: String,
    val fileType: String,
    val fileSize: Long,
    val printName: String?,
    val printTimeSeconds: Int?,
    val filamentUsedGrams: Double?,
    val slicedForModel: String?,
) {
    val displayName: String get() = printName?.takeIf { it.isNotEmpty() } ?: filename

    val isPrintable: Boolean
        get() {
            val type = fileType.lowercase()
            val name = filename.lowercase()
            return type == "gcode" || type == "3mf" || type == "gcode.3mf" || name.endsWith(".gcode") || name.endsWith(".3mf")
        }

    /** `2h 5m` or `12m`; null when the file has no estimate. */
    val formattedDuration: String?
        get() {
            val seconds = printTimeSeconds?.takeIf { it > 0 } ?: return null
            val hours = seconds / 3600
            val minutes = (seconds % 3600) / 60
            return if (hours > 0) "${hours}h ${minutes}m" else "${maxOf(minutes, 1)}m"
        }

    companion object {
        fun map(dto: BambuddyLibraryFileDto) = LibraryFile(
            id = dto.id,
            folderId = dto.folderId,
            filename = dto.filename,
            fileType = dto.fileType,
            fileSize = dto.fileSize,
            printName = dto.printName,
            printTimeSeconds = dto.printTimeSeconds,
            filamentUsedGrams = dto.filamentUsedGrams,
            slicedForModel = dto.slicedForModel,
        )
    }
}

data class LibraryProject(
    val id: Int,
    val name: String,
    val description: String?,
    val colorHex: String?,
    val status: String,
    val targetCount: Int?,
    val completedCount: Int,
    val queueCount: Int,
    val archiveCount: Int,
    val progressPercent: Double?,
) {
    /** 0..1, from the server's percentage or completed/target. */
    val effectiveProgress: Double?
        get() {
            progressPercent?.let { return (it / 100.0).coerceIn(0.0, 1.0) }
            val target = targetCount?.takeIf { it > 0 } ?: return null
            return (completedCount.toDouble() / target).coerceIn(0.0, 1.0)
        }

    companion object {
        fun map(dto: BambuddyProjectDto) = LibraryProject(
            id = dto.id,
            name = dto.name,
            description = dto.description,
            colorHex = dto.color,
            status = dto.status,
            targetCount = dto.targetCount,
            completedCount = dto.completedCount ?: 0,
            queueCount = dto.queueCount ?: 0,
            archiveCount = dto.archiveCount ?: 0,
            progressPercent = dto.progressPercent,
        )
    }
}
