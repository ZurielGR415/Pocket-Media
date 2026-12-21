package com.mediapocket.app.domain.parser

import com.mediapocket.app.domain.model.DrmProtectedException
import com.mediapocket.app.domain.model.FormatLabel
import com.mediapocket.app.domain.model.MediaFormatOption
import com.mediapocket.app.domain.model.MediaPreview
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Parses JSON emitted by `yt-dlp --dump-single-json` into a clean [MediaPreview].
 * Strictly refuses any entry or format marked as DRM-protected.
 */
object MediaInfoParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val STANDARD_BUCKETS = listOf(2160, 1440, 1080, 720, 480, 360)

    fun parse(rawJson: String, fallbackUrl: String): MediaPreview {
        val payload = json.decodeFromString(RawMediaInfo.serializer(), rawJson)

        if (payload.hasDrm == true) {
            throw DrmProtectedException("The media entry is marked as DRM-protected.")
        }

        val allFormats = payload.formats.orEmpty()
        val hasOnlyDrmFormats = allFormats.isNotEmpty() && allFormats.all { it.hasDrm == true }
        if (hasOnlyDrmFormats) {
            throw DrmProtectedException("All available streams are DRM-protected.")
        }

        val nonDrmFormats = allFormats.filter { it.hasDrm != true }
        val formatOptions = buildFormatOptions(nonDrmFormats)

        val title = payload.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Untitled media"
        val author = (payload.uploader ?: payload.channel ?: payload.creator)?.trim()?.takeIf { it.isNotEmpty() }
        val authorUrl = (payload.uploaderUrl ?: payload.channelUrl)?.trim()?.takeIf { it.startsWith("https://") }
        val sourceUrl = payload.webpageUrl?.trim()?.takeIf { it.startsWith("https://") } ?: fallbackUrl
        val thumbnailUrl = payload.thumbnail?.trim()?.takeIf { it.startsWith("https://") }
        val durationSeconds = payload.duration?.toLong()?.takeIf { it >= 0L }

        return MediaPreview(
            sourceUrl = sourceUrl,
            title = title,
            author = author,
            authorUrl = authorUrl,
            thumbnailUrl = thumbnailUrl,
            durationSeconds = durationSeconds,
            formats = formatOptions,
        )
    }

    private fun buildFormatOptions(formats: List<RawMediaFormat>): List<MediaFormatOption> {
        val options = mutableListOf<MediaFormatOption>()

        val videoFormats = formats.filter { fmt ->
            val vcodec = fmt.vcodec
            val nominalHeight = fmt.effectiveResolutionLabelHeight()
            val hasVideo = (vcodec != null && vcodec != "none") || nominalHeight != null
            hasVideo && nominalHeight != null
        }

        val audioFormats = formats.filter { fmt ->
            val acodec = fmt.acodec
            val vcodec = fmt.vcodec
            acodec != null && acodec != "none" && (vcodec == null || vcodec == "none")
        }

        val bestAudioSize = audioFormats
            .mapNotNull { it.effectiveSizeBytes() }
            .maxOrNull()

        if (videoFormats.isNotEmpty()) {
            val matchedBuckets = LinkedHashMap<Int, RawMediaFormat>()

            for (bucket in STANDARD_BUCKETS) {
                val exactOrNearest = videoFormats
                    .filter { (it.effectiveResolutionLabelHeight() ?: 0) in (bucket - 40)..(bucket + 40) }
                    .maxByOrNull { fmt ->
                        val mp4Bonus = if (fmt.ext.equals("mp4", ignoreCase = true)) 1 else 0
                        val sizeScore = fmt.effectiveSizeBytes() ?: 0L
                        (mp4Bonus * 1_000_000_000_000L) + sizeScore
                    }
                if (exactOrNearest != null) {
                    matchedBuckets[bucket] = exactOrNearest
                }
            }

            if (matchedBuckets.isNotEmpty()) {
                for ((bucket, fmt) in matchedBuckets) {
                    val isMuxed = fmt.acodec != null && fmt.acodec != "none"
                    val videoSize = fmt.effectiveSizeBytes()
                    val approxTotal = when {
                        videoSize == null -> null
                        isMuxed || bestAudioSize == null -> videoSize
                        else -> videoSize + bestAudioSize
                    }
                    // Use shorter-edge-aware selector so vertical media matches the chosen quality bucket too.
                    val selector = if ((fmt.width ?: 0) > 0 && (fmt.height ?: 0) > (fmt.width ?: 0)) {
                        "bestvideo[width<=$bucket][ext=mp4]+bestaudio[ext=m4a]/best[width<=$bucket][ext=mp4]/best[height<=$bucket][ext=mp4]/best"
                    } else {
                        "bestvideo[height<=$bucket][ext=mp4]+bestaudio[ext=m4a]/best[height<=$bucket][ext=mp4]/best[height<=$bucket]"
                    }
                    options += MediaFormatOption(
                        id = "video_${bucket}p",
                        labelKey = FormatLabel.VideoResolution(bucket),
                        resolutionHeight = bucket,
                        containerExt = "mp4",
                        formatSelector = selector,
                        isAudioOnly = false,
                        approxSizeBytes = approxTotal,
                    )
                }
            }
        }

        // Always offer a reliable Best MP4 fallback when no standard bucket matched (or as general option)
        if (options.isEmpty()) {
            val bestVideoSize = videoFormats.mapNotNull { it.effectiveSizeBytes() }.maxOrNull()
            options += MediaFormatOption(
                id = "video_best_mp4",
                labelKey = FormatLabel.BestMp4,
                resolutionHeight = null,
                containerExt = "mp4",
                formatSelector = "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best",
                isAudioOnly = false,
                approxSizeBytes = bestVideoSize,
            )
        }

        // Audio-only options
        options += MediaFormatOption(
            id = "audio_m4a",
            labelKey = FormatLabel.AudioM4a,
            resolutionHeight = null,
            containerExt = "m4a",
            formatSelector = "bestaudio[ext=m4a]/bestaudio/best",
            isAudioOnly = true,
            approxSizeBytes = bestAudioSize,
        )
        options += MediaFormatOption(
            id = "audio_mp3",
            labelKey = FormatLabel.AudioMp3,
            resolutionHeight = null,
            containerExt = "mp3",
            formatSelector = "bestaudio/best",
            isAudioOnly = true,
            approxSizeBytes = bestAudioSize,
        )

        return options
    }
}

@Serializable
internal data class RawMediaInfo(
    val title: String? = null,
    val uploader: String? = null,
    val channel: String? = null,
    val creator: String? = null,
    @SerialName("uploader_url")
    val uploaderUrl: String? = null,
    @SerialName("channel_url")
    val channelUrl: String? = null,
    @SerialName("webpage_url")
    val webpageUrl: String? = null,
    val thumbnail: String? = null,
    val duration: Double? = null,
    @SerialName("has_drm")
    val hasDrm: Boolean? = null,
    val formats: List<RawMediaFormat>? = null,
)

@Serializable
internal data class RawMediaFormat(
    @SerialName("format_id")
    val formatId: String? = null,
    val ext: String? = null,
    val height: Int? = null,
    val width: Int? = null,
    val vcodec: String? = null,
    val acodec: String? = null,
    val filesize: Long? = null,
    @SerialName("filesize_approx")
    val filesizeApprox: Long? = null,
    @SerialName("has_drm")
    val hasDrm: Boolean? = null,
) {
    fun effectiveSizeBytes(): Long? = filesize?.takeIf { it > 0 } ?: filesizeApprox?.takeIf { it > 0 }

    fun effectiveResolutionLabelHeight(): Int? {
        val h = height?.takeIf { it > 0 }
        val w = width?.takeIf { it > 0 }
        return when {
            h != null && w != null -> minOf(h, w)
            h != null -> h
            else -> null
        }
    }
}
