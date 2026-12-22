package com.mediapocket.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.mediapocket.app.MediaPocketApp
import com.mediapocket.app.data.engine.EngineInitState
import com.mediapocket.app.data.engine.EngineUpdateOutcome
import com.mediapocket.app.data.local.DownloadEntity
import com.mediapocket.app.data.update.AppUpdateCheckResult
import com.mediapocket.app.data.update.AppUpdateInfo
import com.mediapocket.app.data.update.AppUpdater
import com.mediapocket.app.data.update.InstallLaunchOutcome
import com.mediapocket.app.domain.model.DrmProtectedException
import com.mediapocket.app.domain.model.EngineError
import com.mediapocket.app.domain.model.MediaFormatOption
import com.mediapocket.app.domain.model.MediaPreview
import com.mediapocket.app.domain.model.NetworkMediaException
import com.mediapocket.app.domain.model.PrivateOrRestrictedException
import com.mediapocket.app.domain.model.UnsupportedMediaException
import com.mediapocket.app.domain.url.UrlSanitizer
import com.mediapocket.app.worker.DownloadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface PreviewUiState {
    data object Idle : PreviewUiState
    data object Loading : PreviewUiState
    data class Loaded(
        val preview: MediaPreview,
        val selectedFormat: MediaFormatOption,
    ) : PreviewUiState

    data class Error(val error: EngineError) : PreviewUiState
}

sealed interface ExtractorUpdateState {
    data object Idle : ExtractorUpdateState
    data object Updating : ExtractorUpdateState
    data object Updated : ExtractorUpdateState
    data object AlreadyUpToDate : ExtractorUpdateState
    data class Failed(val message: String) : ExtractorUpdateState
}

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class Available(val info: AppUpdateInfo) : AppUpdateState
    data class Downloading(val info: AppUpdateInfo, val progressPercent: Int) : AppUpdateState
    data object UpToDate : AppUpdateState
    data object PermissionNeeded : AppUpdateState
    data object InstallerLaunched : AppUpdateState
    data class Failed(val message: String) : AppUpdateState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as MediaPocketApp
    private val dao = app.container.database.downloadDao()
    private val engine = app.container.engine
    private val preferences = app.container.preferences
    private val exporter = app.container.mediaStoreExporter
    private val workManager = WorkManager.getInstance(application)

    private val _urlInput = MutableStateFlow("")
    val urlInput: StateFlow<String> = _urlInput.asStateFlow()

    private val _previewState = MutableStateFlow<PreviewUiState>(PreviewUiState.Idle)
    val previewState: StateFlow<PreviewUiState> = _previewState.asStateFlow()

    private val _engineVersion = MutableStateFlow<String?>(null)
    val engineVersion: StateFlow<String?> = _engineVersion.asStateFlow()

    private val _updateState = MutableStateFlow<ExtractorUpdateState>(ExtractorUpdateState.Idle)
    val updateState: StateFlow<ExtractorUpdateState> = _updateState.asStateFlow()

    private val _appUpdateState = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val appUpdateState: StateFlow<AppUpdateState> = _appUpdateState.asStateFlow()

    private val _shareNavigateEvent = MutableStateFlow(0)
    val shareNavigateEvent: StateFlow<Int> = _shareNavigateEvent.asStateFlow()

    val engineInitState: StateFlow<EngineInitState> = app.engineInitState

    val hasAcceptedTerms: StateFlow<Boolean?> = preferences.acceptedResponsibleUse
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    val historyItems: StateFlow<List<DownloadEntity>> = dao.observeAll()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    private var analyzeJob: Job? = null
    private var pendingAutoAnalyzeUrl: String? = null

    init {
        viewModelScope.launch {
            app.engineInitState.collect { initState ->
                if (initState is EngineInitState.Ready) {
                    refreshEngineVersion()
                    val pending = pendingAutoAnalyzeUrl
                    if (pending != null) {
                        pendingAutoAnalyzeUrl = null
                        _urlInput.value = pending
                        analyzeUrl()
                    }
                }
            }
        }
    }

    fun onUrlInputChanged(value: String) {
        _urlInput.value = value
        if (value.isBlank()) {
            _previewState.value = PreviewUiState.Idle
        }
    }

    fun clearUrl() {
        analyzeJob?.cancel()
        pendingAutoAnalyzeUrl = null
        _urlInput.value = ""
        _previewState.value = PreviewUiState.Idle
    }

    fun retryEngineInit() {
        app.initializeEngine()
    }

    /**
     * Called when the user shares text to MediaPocket via `ACTION_SEND`.
     * Extracts a clean public HTTPS URL, populates the input field, and automatically fetches preview.
     */
    fun onSharedTextReceived(sharedText: String) {
        _shareNavigateEvent.value += 1
        val sanitized = UrlSanitizer.extractAndSanitize(sharedText)
        if (sanitized == null) {
            _urlInput.value = sharedText.trim()
            _previewState.value = PreviewUiState.Error(EngineError.InvalidUrl)
            return
        }

        _urlInput.value = sanitized
        if (engineInitState.value is EngineInitState.Ready) {
            analyzeUrl()
        } else {
            pendingAutoAnalyzeUrl = sanitized
            _previewState.value = PreviewUiState.Loading
        }
    }

    fun analyzeUrl() {
        val sanitized = UrlSanitizer.extractAndSanitize(_urlInput.value)
        if (sanitized == null) {
            _previewState.value = PreviewUiState.Error(EngineError.InvalidUrl)
            return
        }
        _urlInput.value = sanitized

        if (engineInitState.value !is EngineInitState.Ready) {
            pendingAutoAnalyzeUrl = sanitized
            _previewState.value = PreviewUiState.Error(EngineError.EngineNotReady)
            return
        }

        analyzeJob?.cancel()
        analyzeJob = viewModelScope.launch {
            _previewState.value = PreviewUiState.Loading
            runCatching {
                engine.fetchPreview(sanitized)
            }.onSuccess { preview ->
                val defaultFormat = preview.formats.first()
                _previewState.value = PreviewUiState.Loaded(
                    preview = preview,
                    selectedFormat = defaultFormat,
                )
            }.onFailure { throwable ->
                val mapped = when (throwable) {
                    is DrmProtectedException -> EngineError.DrmProtected
                    is PrivateOrRestrictedException -> EngineError.PrivateOrRestricted
                    is NetworkMediaException -> EngineError.Network
                    is UnsupportedMediaException -> EngineError.Unsupported
                    else -> EngineError.Generic(throwable.message ?: "Unknown error")
                }
                _previewState.value = PreviewUiState.Error(mapped)
            }
        }
    }

    fun selectFormat(format: MediaFormatOption) {
        val current = _previewState.value as? PreviewUiState.Loaded ?: return
        _previewState.value = current.copy(selectedFormat = format)
    }

    fun startDownload(onEnqueued: () -> Unit = {}) {
        val current = _previewState.value as? PreviewUiState.Loaded ?: return
        val preview = current.preview
        val format = current.selectedFormat
        val labelText = format.labelKey.resolveLabel(app)

        viewModelScope.launch(Dispatchers.IO) {
            val entity = DownloadEntity(
                sourceUrl = preview.sourceUrl,
                title = preview.title,
                author = preview.author,
                authorUrl = preview.authorUrl,
                thumbnailUrl = preview.thumbnailUrl,
                formatLabel = labelText,
                formatSelector = format.formatSelector,
                containerExt = format.containerExt,
                isAudioOnly = format.isAudioOnly,
            )
            val downloadId = dao.insert(entity)

            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build(),
                )
                .setInputData(
                    workDataOf(
                        DownloadWorker.KEY_DOWNLOAD_ID to downloadId,
                        DownloadWorker.KEY_SOURCE_URL to preview.sourceUrl,
                        DownloadWorker.KEY_TITLE to preview.title,
                        DownloadWorker.KEY_FORMAT_SELECTOR to format.formatSelector,
                        DownloadWorker.KEY_CONTAINER_EXT to format.containerExt,
                        DownloadWorker.KEY_IS_AUDIO_ONLY to format.isAudioOnly,
                    ),
                )
                .addTag("download_$downloadId")
                .build()

            dao.attachWorkId(downloadId, request.id.toString())
            workManager.enqueue(request)

            launch(Dispatchers.Main) {
                onEnqueued()
            }
        }
    }

    fun cancelDownload(item: DownloadEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            item.workId?.let { rawId ->
                runCatching { workManager.cancelWorkById(UUID.fromString(rawId)) }
            }
            engine.cancelProcess("mp_dl_${item.id}")
            dao.markCancelled(item.id)
        }
    }

    fun deleteHistoryItem(item: DownloadEntity, deleteFile: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            if (item.downloadStatus.isActive) {
                item.workId?.let { rawId ->
                    runCatching { workManager.cancelWorkById(UUID.fromString(rawId)) }
                }
                engine.cancelProcess("mp_dl_${item.id}")
            }
            if (deleteFile && !item.mediaStoreUri.isNullOrBlank()) {
                exporter.deleteUri(item.mediaStoreUri)
            }
            dao.deleteById(item.id)
        }
    }

    fun clearHistory(onCleared: () -> Unit = {}) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.clearAll()
            launch(Dispatchers.Main) {
                onCleared()
            }
        }
    }

    fun acceptResponsibleUse() {
        viewModelScope.launch {
            preferences.setAcceptedResponsibleUse(true)
        }
    }

    fun refreshEngineVersion() {
        viewModelScope.launch(Dispatchers.IO) {
            _engineVersion.value = engine.getVersion()
        }
    }

    fun updateExtractor() {
        if (_updateState.value is ExtractorUpdateState.Updating) return
        if (engineInitState.value !is EngineInitState.Ready) {
            _updateState.value = ExtractorUpdateState.Failed("Engine is not initialized yet.")
            return
        }

        _updateState.value = ExtractorUpdateState.Updating
        viewModelScope.launch {
            runCatching {
                engine.updateEngine()
            }.onSuccess { outcome ->
                preferences.recordExtractorUpdate()
                refreshEngineVersion()
                _updateState.value = when (outcome) {
                    EngineUpdateOutcome.UPDATED -> ExtractorUpdateState.Updated
                    EngineUpdateOutcome.ALREADY_UP_TO_DATE -> ExtractorUpdateState.AlreadyUpToDate
                }
            }.onFailure { throwable ->
                _updateState.value = ExtractorUpdateState.Failed(
                    throwable.message ?: "Unknown update error",
                )
            }
        }
    }

    fun checkForAppUpdate() {
        val current = _appUpdateState.value
        if (current is AppUpdateState.Checking || current is AppUpdateState.Downloading) return

        _appUpdateState.value = AppUpdateState.Checking
        viewModelScope.launch {
            runCatching {
                AppUpdater.checkForUpdate()
            }.onSuccess { result ->
                _appUpdateState.value = when (result) {
                    is AppUpdateCheckResult.Available -> AppUpdateState.Available(result.info)
                    AppUpdateCheckResult.UpToDate -> AppUpdateState.UpToDate
                }
            }.onFailure { throwable ->
                _appUpdateState.value = AppUpdateState.Failed(
                    throwable.message ?: "Network error",
                )
            }
        }
    }

    fun downloadAndInstallAppUpdate(info: AppUpdateInfo) {
        if (_appUpdateState.value is AppUpdateState.Downloading) return

        _appUpdateState.value = AppUpdateState.Downloading(info, 0)
        viewModelScope.launch {
            runCatching {
                val apkFile = AppUpdater.downloadApk(app, info) { percent ->
                    _appUpdateState.value = AppUpdateState.Downloading(info, percent)
                }
                AppUpdater.launchInstaller(app, apkFile)
            }.onSuccess { outcome ->
                _appUpdateState.value = when (outcome) {
                    InstallLaunchOutcome.LAUNCHED_INSTALLER -> AppUpdateState.InstallerLaunched
                    InstallLaunchOutcome.OPENED_PERMISSION_SETTINGS -> AppUpdateState.PermissionNeeded
                }
            }.onFailure { throwable ->
                _appUpdateState.value = AppUpdateState.Failed(
                    throwable.message ?: "Download error",
                )
            }
        }
    }
}
