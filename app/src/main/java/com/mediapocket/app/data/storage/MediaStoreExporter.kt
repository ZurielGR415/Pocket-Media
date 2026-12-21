package com.mediapocket.app.data.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File

data class ExportedMedia(
    val uri: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
)

/**
 * Pure Android 10+ (Scoped Storage) exporter using MediaStore and IS_PENDING transactions.
 * Videos go to `Movies/MediaPocket`, audio files go to `Music/MediaPocket`.
 */
class MediaStoreExporter(
    private val context: Context,
) {
    private val resolver = context.contentResolver

    fun exportFile(
        sourceFile: File,
        displayName: String,
        isAudioOnly: Boolean,
        containerExt: String,
    ): ExportedMedia {
        val mimeType = resolveMimeType(isAudioOnly, containerExt)
        val collectionUri = if (isAudioOnly) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }
        val relativePath = if (isAudioOnly) {
            "${Environment.DIRECTORY_MUSIC}/MediaPocket"
        } else {
            "${Environment.DIRECTORY_MOVIES}/MediaPocket"
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(collectionUri, values)
            ?: throw IllegalStateException("Failed to create MediaStore entry for $displayName")

        try {
            resolver.openOutputStream(itemUri)?.use { outputStream ->
                sourceFile.inputStream().use { inputStream ->
                    inputStream.copyTo(outputStream, bufferSize = 64 * 1024)
                }
            } ?: throw IllegalStateException("Could not open MediaStore output stream.")

            val finalizeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, finalizeValues, null, null)

            return ExportedMedia(
                uri = itemUri.toString(),
                displayName = displayName,
                mimeType = mimeType,
                sizeBytes = sourceFile.length(),
            )
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw t
        }
    }

    fun deleteUri(uriString: String): Boolean {
        return runCatching {
            val uri = Uri.parse(uriString)
            resolver.delete(uri, null, null) > 0
        }.getOrDefault(false)
    }

    private fun resolveMimeType(isAudioOnly: Boolean, containerExt: String): String {
        return when {
            isAudioOnly && containerExt.equals("mp3", ignoreCase = true) -> "audio/mpeg"
            isAudioOnly && containerExt.equals("m4a", ignoreCase = true) -> "audio/mp4"
            isAudioOnly -> "audio/*"
            containerExt.equals("webm", ignoreCase = true) -> "video/webm"
            else -> "video/mp4"
        }
    }
}
