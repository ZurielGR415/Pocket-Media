package com.mediapocket.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.mediapocket.app.data.engine.EngineInitState
import com.mediapocket.app.data.engine.MediaExtractorEngine
import com.mediapocket.app.data.engine.YtDlpMediaEngine
import com.mediapocket.app.data.local.AppDatabase
import com.mediapocket.app.data.preferences.UserPreferencesRepository
import com.mediapocket.app.data.storage.MediaStoreExporter
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val database: AppDatabase = AppDatabase.getInstance(context)
    val preferences: UserPreferencesRepository = UserPreferencesRepository(context)
    val engine: MediaExtractorEngine = YtDlpMediaEngine(context)
    val mediaStoreExporter: MediaStoreExporter = MediaStoreExporter(context)
}

class MediaPocketApp : Application() {

    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _engineInitState = MutableStateFlow<EngineInitState>(EngineInitState.Initializing)
    val engineInitState: StateFlow<EngineInitState> = _engineInitState.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        createNotificationChannels()
        initializeEngine()
    }

    fun initializeEngine() {
        _engineInitState.value = EngineInitState.Initializing
        appScope.launch {
            runCatching {
                YoutubeDL.getInstance().init(this@MediaPocketApp)
                FFmpeg.getInstance().init(this@MediaPocketApp)
            }.onSuccess {
                _engineInitState.value = EngineInitState.Ready
            }.onFailure { throwable ->
                _engineInitState.value = EngineInitState.Failed(
                    throwable.message ?: "Unknown initialization error",
                )
            }
        }
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            DOWNLOAD_CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val DOWNLOAD_CHANNEL_ID = "downloads_channel"
    }
}
