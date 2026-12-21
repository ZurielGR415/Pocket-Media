package com.mediapocket.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mediapocket.app.R
import com.mediapocket.app.data.local.DownloadEntity
import com.mediapocket.app.ui.history.HistoryScreen
import com.mediapocket.app.ui.home.HomeScreen
import com.mediapocket.app.ui.onboarding.ResponsibleUseDialog
import com.mediapocket.app.ui.settings.SettingsScreen
import com.mediapocket.app.ui.theme.MediaPocketTheme
import kotlinx.coroutines.launch

private enum class AppTab(
    val labelRes: Int,
    val icon: ImageVector,
) {
    HOME(R.string.nav_home, Icons.Rounded.Home),
    HISTORY(R.string.nav_history, Icons.Rounded.History),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings),
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            MediaPocketTheme {
                MediaPocketRoot(
                    viewModel = viewModel,
                    onOpenExternalUrl = ::openExternalUrl,
                    onOpenMediaItem = ::openMediaItem,
                    onShareMediaItem = ::shareMediaItem,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            if (sharedText.isNotBlank()) {
                viewModel.onSharedTextReceived(sharedText)
            }
        }
    }

    private fun openExternalUrl(url: String): Boolean {
        return runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            startActivity(viewIntent)
            true
        }.getOrDefault(false)
    }

    private fun openMediaItem(item: DownloadEntity): Boolean {
        val rawUri = item.mediaStoreUri ?: return false
        return runCatching {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse(rawUri), item.mimeType ?: "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(viewIntent)
            true
        }.getOrDefault(false)
    }

    private fun shareMediaItem(item: DownloadEntity): Boolean {
        val rawUri = item.mediaStoreUri ?: return false
        return runCatching {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = item.mimeType ?: "*/*"
                putExtra(Intent.EXTRA_STREAM, Uri.parse(rawUri))
                putExtra(Intent.EXTRA_TEXT, item.sourceUrl)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(shareIntent, item.title))
            true
        }.getOrDefault(false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MediaPocketRoot(
    viewModel: MainViewModel,
    onOpenExternalUrl: (String) -> Boolean,
    onOpenMediaItem: (DownloadEntity) -> Boolean,
    onShareMediaItem: (DownloadEntity) -> Boolean,
) {
    val urlInput by viewModel.urlInput.collectAsStateWithLifecycle()
    val previewState by viewModel.previewState.collectAsStateWithLifecycle()
    val engineInitState by viewModel.engineInitState.collectAsStateWithLifecycle()
    val historyItems by viewModel.historyItems.collectAsStateWithLifecycle()
    val hasAcceptedTerms by viewModel.hasAcceptedTerms.collectAsStateWithLifecycle()
    val engineVersion by viewModel.engineVersion.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val shareNavigateEvent by viewModel.shareNavigateEvent.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(AppTab.HOME) }
    var showLegalDialogFromSettings by remember { mutableStateOf(false) }

    LaunchedEffect(shareNavigateEvent) {
        if (shareNavigateEvent > 0) {
            currentTab = AppTab.HOME
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val noAppMessage = stringResource(R.string.no_app_to_open)
    val enqueuedMessage = stringResource(R.string.download_enqueued)
    val historyClearedMessage = stringResource(R.string.history_cleared)

    val showMessage: (String) -> Unit = { message ->
        scope.launch {
            snackbarHostState.showSnackbar(message)
        }
    }

    val activeDownloadCount = historyItems.count { it.downloadStatus.isActive }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val titleText = when (currentTab) {
                        AppTab.HOME -> stringResource(R.string.app_name)
                        AppTab.HISTORY -> stringResource(R.string.nav_history)
                        AppTab.SETTINGS -> stringResource(R.string.nav_settings)
                    }
                    Text(text = titleText)
                },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar {
                AppTab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = currentTab == tab,
                        onClick = { currentTab = tab },
                        icon = {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = stringResource(tab.labelRes),
                            )
                        },
                        label = { Text(stringResource(tab.labelRes)) },
                    )
                }
            }
        },
    ) { contentPadding ->
        when (currentTab) {
            AppTab.HOME -> HomeScreen(
                urlInput = urlInput,
                previewState = previewState,
                engineInitState = engineInitState,
                activeDownloadCount = activeDownloadCount,
                onUrlChange = viewModel::onUrlInputChanged,
                onClearUrl = viewModel::clearUrl,
                onAnalyze = viewModel::analyzeUrl,
                onSelectFormat = viewModel::selectFormat,
                onStartDownload = {
                    viewModel.startDownload(
                        onEnqueued = {
                            showMessage(enqueuedMessage)
                        },
                    )
                },
                onRetryEngineInit = viewModel::retryEngineInit,
                onOpenUrl = { url ->
                    if (!onOpenExternalUrl(url)) showMessage(noAppMessage)
                },
                onOpenHistory = { currentTab = AppTab.HISTORY },
                onShowMessage = showMessage,
                contentPadding = contentPadding,
            )

            AppTab.HISTORY -> HistoryScreen(
                items = historyItems,
                onOpenFile = { item ->
                    if (!onOpenMediaItem(item)) showMessage(noAppMessage)
                },
                onShareFile = { item ->
                    if (!onShareMediaItem(item)) showMessage(noAppMessage)
                },
                onOpenSource = { url ->
                    if (!onOpenExternalUrl(url)) showMessage(noAppMessage)
                },
                onCancelDownload = viewModel::cancelDownload,
                onDeleteItem = viewModel::deleteHistoryItem,
                contentPadding = contentPadding,
            )

            AppTab.SETTINGS -> SettingsScreen(
                engineVersion = engineVersion,
                updateState = updateState,
                onUpdateExtractor = viewModel::updateExtractor,
                onOpenLegalNotice = { showLegalDialogFromSettings = true },
                onClearHistory = {
                    viewModel.clearHistory(onCleared = { showMessage(historyClearedMessage) })
                },
                contentPadding = contentPadding,
            )
        }
    }

    if (hasAcceptedTerms == false) {
        ResponsibleUseDialog(
            requireAcceptance = true,
            onAccept = viewModel::acceptResponsibleUse,
            onDismiss = {},
        )
    } else if (showLegalDialogFromSettings) {
        ResponsibleUseDialog(
            requireAcceptance = false,
            onAccept = {},
            onDismiss = { showLegalDialogFromSettings = false },
        )
    }
}
