package com.victormanuel.nozzlecast.core.network

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Bambuddy File Manager (library folders and files) and Projects. */
@Serializable
data class BambuddyLibraryFolderDto(
    val id: Int,
    val name: String = "",
    @SerialName("parent_id") val parentId: Int? = null,
    @SerialName("project_id") val projectId: Int? = null,
    @SerialName("project_name") val projectName: String? = null,
    @SerialName("is_external") val isExternal: Boolean? = null,
    @SerialName("external_readonly") val externalReadonly: Boolean? = null,
    @SerialName("file_count") val fileCount: Int? = null,
    val children: List<BambuddyLibraryFolderDto>? = null,
)

@Serializable
data class BambuddyLibraryFileDto(
    val id: Int,
    @SerialName("folder_id") val folderId: Int? = null,
    val filename: String = "",
    @SerialName("file_type") val fileType: String = "",
    @SerialName("file_size") val fileSize: Long = 0,
    @SerialName("thumbnail_path") val thumbnailPath: String? = null,
    @SerialName("print_count") val printCount: Int? = null,
    @SerialName("print_name") val printName: String? = null,
    @SerialName("print_time_seconds") val printTimeSeconds: Int? = null,
    @SerialName("filament_used_grams") val filamentUsedGrams: Double? = null,
    @SerialName("sliced_for_model") val slicedForModel: String? = null,
)

@Serializable
data class BambuddyProjectDto(
    val id: Int,
    val name: String = "",
    val description: String? = null,
    val color: String? = null,
    val status: String = "",
    @SerialName("target_count") val targetCount: Int? = null,
    @SerialName("completed_count") val completedCount: Int? = null,
    @SerialName("failed_count") val failedCount: Int? = null,
    @SerialName("queue_count") val queueCount: Int? = null,
    @SerialName("archive_count") val archiveCount: Int? = null,
    @SerialName("progress_percent") val progressPercent: Double? = null,
)
