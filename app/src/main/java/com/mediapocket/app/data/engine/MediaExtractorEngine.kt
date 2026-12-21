package com.mediapocket.app.data.engine

import com.mediapocket.app.domain.model.MediaPreview
import java.io.File

enum class EngineUpdateOutcome {
    UPDATED,
    ALREADY_UP_TO_DATE,
}

sealed interface EngineInitState {
    data object Initializing : EngineInitState
    data object Ready : EngineInitState
    data class Failed(val message: String) : EngineInitState
}

/**
 * Abstraction over the local on-device media extraction engine.
 */
interface MediaExtractorEngine {
    suspend fun fetchPreview(url: String): MediaPreview

    suspend fun downloadMedia(
        url: String,
        formatSelector: String,
        containerExt: String,
        isAudioOnly: Boolean,
        tempDir: File,
        processId: String,
        onProgress: (progressPercent: Float, etaSeconds: Long, line: String) -> Unit,
    ): File

    fun cancelProcess(processId: String)

    fun getVersion(): String?

    suspend fun updateEngine(): EngineUpdateOutcome
}
