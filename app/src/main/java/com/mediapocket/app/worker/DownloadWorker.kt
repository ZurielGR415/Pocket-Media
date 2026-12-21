package com.mediapocket.app.worker

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.mediapocket.app.MediaPocketApp
import com.mediapocket.app.R
import com.mediapocket.app.domain.filename.FilenameSanitizer
import com.mediapocket.app.domain.model.DownloadStatus
import com.mediapocket.app.domain.model.DrmProtectedException
import com.mediapocket.app.domain.model.PrivateOrRestrictedException
import com.mediapocket.app.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class DownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as MediaPocketApp
        val dao = app.container.database.downloadDao()
        val engine = app.container.engine
        val exporter = app.container.mediaStoreExporter

        val downloadId = inputData.getLong(KEY_DOWNLOAD_ID, -1L)
        val sourceUrl = inputData.getString(KEY_SOURCE_URL).orEmpty()
        val title = inputData.getString(KEY_TITLE).orEmpty().ifBlank { "media" }
        val formatSelector = inputData.getString(KEY_FORMAT_SELECTOR).orEmpty()
        val containerExt = inputData.getString(KEY_CONTAINER_EXT).orEmpty().ifBlank { "mp4" }
        val isAudioOnly = inputData.getBoolean(KEY_IS_AUDIO_ONLY, false)

        if (downloadId <= 0L || sourceUrl.isBlank() || formatSelector.isBlank()) {
            return Result.failure(workDataOf(KEY_ERROR to "Missing download parameters"))
        }

        val processId = "mp_dl_$downloadId"
        val notificationId = (NOTIFICATION_BASE_ID + (downloadId % 10_000L)).toInt()
        val tempDir = File(applicationContext.cacheDir, "downloads/$downloadId")

        setForeground(createForegroundInfo(notificationId, title, 0, isSaving = false))
        dao.updateProgress(downloadId, DownloadStatus.DOWNLOADING.name, 0, -1L)

        var lastUpdateMs = 0L
        val progressScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        return try {
            val downloadedFile = engine.downloadMedia(
                url = sourceUrl,
                formatSelector = formatSelector,
                containerExt = containerExt,
                isAudioOnly = isAudioOnly,
                tempDir = tempDir,
                processId = processId,
                onProgress = { progress, etaInSeconds, _ ->
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastUpdateMs >= PROGRESS_THROTTLE_MS || progress >= 100f) {
                        lastUpdateMs = now
                        val pct = progress.toInt().coerceIn(0, 100)
                        progressScope.launch {
                            dao.updateProgress(downloadId, DownloadStatus.DOWNLOADING.name, pct, etaInSeconds)
                            setForegroundAsync(createForegroundInfo(notificationId, title, pct, isSaving = false))
                        }
                    }
                },
            )

            progressScope.cancel()
            dao.updateProgress(downloadId, DownloadStatus.SAVING.name, 100, 0L)
            setForeground(createForegroundInfo(notificationId, title, 100, isSaving = true))

            val actualExt = downloadedFile.extension.ifBlank { containerExt }
            val safeFileName = FilenameSanitizer.sanitize(rawTitle = title, extension = actualExt)
            val exported = exporter.exportFile(
                sourceFile = downloadedFile,
                displayName = safeFileName,
                isAudioOnly = isAudioOnly,
                containerExt = actualExt,
            )

            dao.markCompleted(
                id = downloadId,
                mediaStoreUri = exported.uri,
                mimeType = exported.mimeType,
                displayName = exported.displayName,
                fileSizeBytes = exported.sizeBytes,
            )

            postCompletionNotification(notificationId + 20_000, title, exported.uri, exported.mimeType)
            Result.success()
        } catch (cancel: CancellationException) {
            withContext(NonCancellable) {
                engine.cancelProcess(processId)
                dao.markCancelled(downloadId)
            }
            throw cancel
        } catch (t: Throwable) {
            val userError = when (t) {
                is DrmProtectedException -> applicationContext.getString(R.string.error_drm_protected)
                is PrivateOrRestrictedException -> applicationContext.getString(R.string.error_private_restricted)
                else -> t.message?.take(220) ?: applicationContext.getString(R.string.error_download_failed)
            }
            dao.markFailed(downloadId, userError)
            postFailureNotification(notificationId + 20_000, title, userError)
            Result.failure(workDataOf(KEY_ERROR to userError))
        } finally {
            progressScope.cancel()
            runCatching { tempDir.deleteRecursively() }
        }
    }

    private fun createForegroundInfo(
        notificationId: Int,
        title: String,
        progress: Int,
        isSaving: Boolean,
    ): ForegroundInfo {
        val cancelIntent = WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        val openAppIntent = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val contentText = if (isSaving) {
            applicationContext.getString(R.string.notif_saving_text)
        } else {
            applicationContext.getString(R.string.status_downloading, progress)
        }

        val notification = NotificationCompat.Builder(applicationContext, MediaPocketApp.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .setProgress(100, progress, isSaving || progress <= 0)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                applicationContext.getString(R.string.action_cancel),
                cancelIntent,
            )
            .build()

        return ForegroundInfo(
            notificationId,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
    }

    private fun postCompletionNotification(
        notificationId: Int,
        title: String,
        mediaStoreUri: String,
        mimeType: String,
    ) {
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(mediaStoreUri), mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            viewIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification = NotificationCompat.Builder(applicationContext, MediaPocketApp.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(applicationContext.getString(R.string.notif_completed_title))
            .setContentText(title)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { manager.notify(notificationId, notification) }
    }

    private fun postFailureNotification(
        notificationId: Int,
        title: String,
        errorText: String,
    ) {
        val notification = NotificationCompat.Builder(applicationContext, MediaPocketApp.DOWNLOAD_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle(applicationContext.getString(R.string.notif_failed_title))
            .setContentText("$title — $errorText")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$title\n$errorText"))
            .setAutoCancel(true)
            .build()

        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { manager.notify(notificationId, notification) }
    }

    companion object {
        const val KEY_DOWNLOAD_ID = "download_id"
        const val KEY_SOURCE_URL = "source_url"
        const val KEY_TITLE = "title"
        const val KEY_FORMAT_SELECTOR = "format_selector"
        const val KEY_CONTAINER_EXT = "container_ext"
        const val KEY_IS_AUDIO_ONLY = "is_audio_only"
        const val KEY_ERROR = "error"

        private const val NOTIFICATION_BASE_ID = 4100
        private const val PROGRESS_THROTTLE_MS = 500L
    }
}
