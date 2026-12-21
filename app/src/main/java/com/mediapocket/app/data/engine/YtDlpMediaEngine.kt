package com.mediapocket.app.data.engine

import android.content.Context
import com.mediapocket.app.domain.model.DrmProtectedException
import com.mediapocket.app.domain.model.MediaPreview
import com.mediapocket.app.domain.model.NetworkMediaException
import com.mediapocket.app.domain.model.PrivateOrRestrictedException
import com.mediapocket.app.domain.model.UnsupportedMediaException
import com.mediapocket.app.domain.parser.MediaInfoParser
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * On-device implementation backed by `youtubedl-android` (yt-dlp + FFmpeg).
 *
 * Security and legal guardrails:
 * - Strict TLS verification (no `--no-check-certificates`).
 * - No session cookies, passwords, or authentication bypass options.
 * - No `--allow-unplayable-formats` or watermark-removal extractor arguments.
 * - Refuses DRM-protected or private/login-restricted media.
 */
class YtDlpMediaEngine(
    private val context: Context,
) : MediaExtractorEngine {

    private val instance: YoutubeDL
        get() = YoutubeDL.getInstance()

    override suspend fun fetchPreview(url: String): MediaPreview = withContext(Dispatchers.IO) {
        val request = YoutubeDLRequest(url).apply {
            addOption("--dump-single-json")
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--skip-download")
            addOption("--socket-timeout", "20")
        }

        val response = try {
            instance.execute(request)
        } catch (t: Throwable) {
            throw mapFailure(t.message.orEmpty(), t)
        }

        val stdout = response.out.orEmpty().trim()
        if (response.exitCode != 0 || stdout.isEmpty()) {
            val stderr = response.err.orEmpty()
            throw mapFailure(stderr.ifBlank { stdout })
        }

        try {
            MediaInfoParser.parse(stdout, fallbackUrl = url)
        } catch (e: DrmProtectedException) {
            throw e
        } catch (t: Throwable) {
            throw UnsupportedMediaException(t.message ?: "Failed to parse media metadata")
        }
    }

    override suspend fun downloadMedia(
        url: String,
        formatSelector: String,
        containerExt: String,
        isAudioOnly: Boolean,
        tempDir: File,
        processId: String,
        onProgress: (progressPercent: Float, etaSeconds: Long, line: String) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        if (!tempDir.exists() && !tempDir.mkdirs()) {
            throw IllegalStateException("Could not create temporary download directory.")
        }

        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("--no-warnings")
            addOption("--no-mtime")
            addOption("--socket-timeout", "25")
            addOption("-o", "${tempDir.absolutePath}/output.%(ext)s")

            if (isAudioOnly) {
                addOption("-f", formatSelector)
                addOption("-x")
                addOption("--audio-format", containerExt.lowercase())
                addOption("--audio-quality", "0")
            } else {
                addOption("-f", formatSelector)
                addOption("--merge-output-format", "mp4")
            }
        }

        val response = try {
            instance.execute(request, processId) { progress, etaInSeconds, line ->
                onProgress(progress, etaInSeconds, line)
            }
        } catch (t: Throwable) {
            throw mapFailure(t.message.orEmpty(), t)
        }

        if (response.exitCode != 0) {
            throw mapFailure(response.err.orEmpty().ifBlank { response.out.orEmpty() })
        }

        val outputFile = tempDir.listFiles()
            ?.filter { it.isFile && it.length() > 0L && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
            ?.maxByOrNull { it.length() }
            ?: throw IllegalStateException("Engine finished without producing a media file.")

        outputFile
    }

    override fun cancelProcess(processId: String) {
        runCatching { instance.destroyProcessById(processId) }
    }

    override fun getVersion(): String? {
        return runCatching { instance.version(context) }.getOrNull()
    }

    override suspend fun updateEngine(): EngineUpdateOutcome = withContext(Dispatchers.IO) {
        when (instance.updateYoutubeDL(context, YoutubeDL.UpdateChannel._STABLE)) {
            YoutubeDL.UpdateStatus.DONE -> EngineUpdateOutcome.UPDATED
            YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> EngineUpdateOutcome.ALREADY_UP_TO_DATE
            null -> throw IllegalStateException("Update returned no status.")
        }
    }

    private fun mapFailure(rawMessage: String, cause: Throwable? = null): Throwable {
        val msg = rawMessage.lowercase()
        return when {
            msg.contains("drm") ||
                msg.contains("widevine") ||
                msg.contains("fairplay") ||
                msg.contains("playready") ||
                msg.contains("encrypted") -> DrmProtectedException(rawMessage.take(300))

            msg.contains("private") ||
                msg.contains("login required") ||
                msg.contains("sign in") ||
                msg.contains("cookies") ||
                msg.contains("members-only") ||
                msg.contains("members only") ||
                msg.contains("age-restricted") ||
                msg.contains("confirm your age") ||
                msg.contains("not available in your country") ||
                msg.contains("authorization") ||
                msg.contains("http error 401") ||
                msg.contains("http error 403") -> PrivateOrRestrictedException(rawMessage.take(300))

            msg.contains("unable to download webpage") ||
                msg.contains("timed out") ||
                msg.contains("connection reset") ||
                msg.contains("failed to resolve") ||
                msg.contains("temporary failure") ||
                msg.contains("network is unreachable") -> NetworkMediaException(rawMessage.take(300))

            msg.contains("unsupported url") ||
                msg.contains("no video formats") ||
                msg.contains("requested format is not available") -> UnsupportedMediaException(rawMessage.take(300))

            cause != null -> cause
            else -> IllegalStateException(rawMessage.take(300).ifBlank { "Extraction failed" })
        }
    }
}
