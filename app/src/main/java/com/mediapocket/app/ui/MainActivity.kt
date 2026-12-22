package com.mediapocket.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    val appUpdateState by viewModel.appUpdateState.collectAsStateWithLifecycle()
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
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    title = {
                        val titleText = when (currentTab) {
                            AppTab.HOME -> stringResource(R.string.app_name)
                            AppTab.HISTORY -> stringResource(R.string.nav_history)
                            AppTab.SETTINGS -> stringResource(R.string.nav_settings)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF0F766E)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                                    contentDescription = null,
                                    tint = Color.Unspecified,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                            Text(
                                text = titleText,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                ) {
                    AppTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = {
                                if (tab == AppTab.HISTORY && activeDownloadCount > 0) {
                                    BadgedBox(
                                        badge = {
                                            Badge(
                                                containerColor = MaterialTheme.colorScheme.primary,
                                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                            ) {
                                                Text(text = activeDownloadCount.toString())
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = stringResource(tab.labelRes),
                                        )
                                    }
                                } else {
                                    Icon(
                                        imageVector = tab.icon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                }
                            },
                            label = { Text(stringResource(tab.labelRes)) },
                        )
                    }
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
                appUpdateState = appUpdateState,
                onCheckAppUpdate = viewModel::checkForAppUpdate,
                onDownloadAppUpdate = viewModel::downloadAndInstallAppUpdate,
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
