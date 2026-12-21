package com.mediapocket.app.ui

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.mediapocket.app.R
import com.mediapocket.app.domain.model.EngineError
import com.mediapocket.app.domain.model.FormatLabel
import java.util.Locale

fun formatDuration(seconds: Long): String {
    if (seconds < 0) return ""
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val secs = seconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, secs)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, secs)
    }
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return ""
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        else -> String.format(Locale.US, "%.0f KB", bytes / kb)
    }
}

fun formatEta(context: Context, seconds: Long): String {
    if (seconds <= 0L) return ""
    return if (seconds >= 60L) {
        context.getString(R.string.eta_minutes, seconds / 60L, seconds % 60L)
    } else {
        context.getString(R.string.eta_seconds, seconds)
    }
}

fun FormatLabel.resolveLabel(context: Context): String {
    return when (this) {
        is FormatLabel.VideoResolution -> context.getString(R.string.format_video_resolution, height)
        FormatLabel.BestMp4 -> context.getString(R.string.format_best_mp4)
        FormatLabel.AudioM4a -> context.getString(R.string.format_audio_m4a)
        FormatLabel.AudioMp3 -> context.getString(R.string.format_audio_mp3)
    }
}

@Composable
fun FormatLabel.asText(): String {
    return when (this) {
        is FormatLabel.VideoResolution -> stringResource(R.string.format_video_resolution, height)
        FormatLabel.BestMp4 -> stringResource(R.string.format_best_mp4)
        FormatLabel.AudioM4a -> stringResource(R.string.format_audio_m4a)
        FormatLabel.AudioMp3 -> stringResource(R.string.format_audio_mp3)
    }
}

@Composable
fun EngineError.asText(): String {
    return when (this) {
        EngineError.InvalidUrl -> stringResource(R.string.error_invalid_url)
        EngineError.DrmProtected -> stringResource(R.string.error_drm_protected)
        EngineError.PrivateOrRestricted -> stringResource(R.string.error_private_restricted)
        EngineError.Unsupported -> stringResource(R.string.error_unsupported)
        EngineError.Network -> stringResource(R.string.error_network)
        EngineError.EngineNotReady -> stringResource(R.string.error_engine_not_ready)
        is EngineError.Generic -> stringResource(R.string.error_generic, detail)
    }
}
