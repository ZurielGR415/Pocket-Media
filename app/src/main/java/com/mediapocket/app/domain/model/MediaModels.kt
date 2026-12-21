package com.mediapocket.app.domain.model

/**
 * Represents a selectable download option shown in the preview sheet.
 */
data class MediaFormatOption(
    val id: String,
    val labelKey: FormatLabel,
    val resolutionHeight: Int?,
    val containerExt: String,
    val formatSelector: String,
    val isAudioOnly: Boolean,
    val approxSizeBytes: Long? = null,
)

sealed interface FormatLabel {
    data class VideoResolution(val height: Int) : FormatLabel
    data object BestMp4 : FormatLabel
    data object AudioM4a : FormatLabel
    data object AudioMp3 : FormatLabel
}

/**
 * Metadata extracted for a publicly accessible media link.
 */
data class MediaPreview(
    val sourceUrl: String,
    val title: String,
    val author: String?,
    val authorUrl: String?,
    val thumbnailUrl: String?,
    val durationSeconds: Long?,
    val formats: List<MediaFormatOption>,
)

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    SAVING,
    COMPLETED,
    FAILED,
    CANCELLED;

    val isActive: Boolean
        get() = this == QUEUED || this == DOWNLOADING || this == SAVING
}

sealed interface EngineError {
    data object InvalidUrl : EngineError
    data object DrmProtected : EngineError
    data object PrivateOrRestricted : EngineError
    data object Unsupported : EngineError
    data object Network : EngineError
    data object EngineNotReady : EngineError
    data class Generic(val detail: String) : EngineError
}

class DrmProtectedException(message: String = "Media is DRM-protected") : Exception(message)

class PrivateOrRestrictedException(message: String = "Media is private or restricted") : Exception(message)

class UnsupportedMediaException(message: String = "Unsupported media link") : Exception(message)

class NetworkMediaException(message: String = "Network error while fetching media") : Exception(message)
