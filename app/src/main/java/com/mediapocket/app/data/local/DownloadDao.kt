package com.mediapocket.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: DownloadEntity): Long

    @Query("UPDATE downloads SET workId = :workId WHERE id = :id")
    suspend fun attachWorkId(id: Long, workId: String)

    @Query(
        "UPDATE downloads SET status = :status, progressPercent = :progressPercent, etaSeconds = :etaSeconds WHERE id = :id",
    )
    suspend fun updateProgress(
        id: Long,
        status: String,
        progressPercent: Int,
        etaSeconds: Long,
    )

    @Query(
        """
        UPDATE downloads
        SET status = 'COMPLETED',
            progressPercent = 100,
            etaSeconds = 0,
            mediaStoreUri = :mediaStoreUri,
            mimeType = :mimeType,
            displayName = :displayName,
            fileSizeBytes = :fileSizeBytes,
            errorMessage = NULL
        WHERE id = :id
        """,
    )
    suspend fun markCompleted(
        id: Long,
        mediaStoreUri: String,
        mimeType: String,
        displayName: String,
        fileSizeBytes: Long,
    )

    @Query(
        "UPDATE downloads SET status = 'FAILED', etaSeconds = -1, errorMessage = :errorMessage WHERE id = :id",
    )
    suspend fun markFailed(id: Long, errorMessage: String?)

    @Query(
        "UPDATE downloads SET status = 'CANCELLED', etaSeconds = -1 WHERE id = :id",
    )
    suspend fun markCancelled(id: Long)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM downloads")
    suspend fun clearAll()
}
