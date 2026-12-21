package com.mediapocket.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.mediapocket.app.domain.model.DownloadStatus

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val sourceUrl: String,
    val title: String,
    val author: String?,
    val authorUrl: String?,
    val thumbnailUrl: String?,
    val formatLabel: String,
    val formatSelector: String,
    val containerExt: String,
    val isAudioOnly: Boolean,
    val status: String = DownloadStatus.QUEUED.name,
    val progressPercent: Int = 0,
    val etaSeconds: Long = -1L,
    val mediaStoreUri: String? = null,
    val mimeType: String? = null,
    val displayName: String? = null,
    val fileSizeBytes: Long = 0L,
    val errorMessage: String? = null,
    val workId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val downloadStatus: DownloadStatus
        get() = runCatching { DownloadStatus.valueOf(status) }.getOrDefault(DownloadStatus.FAILED)
}
