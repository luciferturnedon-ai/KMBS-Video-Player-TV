package com.omniplay.player

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.omniplay.player.data.GoogleDriveClient
import com.omniplay.player.data.GoogleDriveStore
import com.omniplay.player.data.MediaScanner
import com.omniplay.player.data.NetworkServerStore
import com.omniplay.player.data.PlaybackHistoryStore
import com.omniplay.player.data.PlaylistStore
import com.omniplay.player.model.CustomPlaylist
import com.omniplay.player.model.HistoryEntry
import com.omniplay.player.model.MediaItem
import com.omniplay.player.playback.PlaybackService
import com.omniplay.player.playback.PlayerEngine
import com.omniplay.player.ui.library.LibraryScreen
import com.omniplay.player.ui.player.PlayerScreen
import com.omniplay.player.ui.theme.OmniPlayTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private var externalMediaState = mutableStateOf<MediaItem?>(null)
    private var openPlayerSignalState = mutableStateOf(false)
    private var isInPipModeState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        PlayerEngine.initAsync(applicationContext)
        handleIncomingIntent(intent)

        val historyStore = PlaybackHistoryStore(applicationContext)
        val playlistStore = PlaylistStore(applicationContext)
        val driveStore = GoogleDriveStore(applicationContext)
        val serverStore = NetworkServerStore(applicationContext)

        setContent {
            OmniPlayTheme {
                val scope = rememberCoroutineScope()
                var videos by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
                var audioFiles by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
                var history by remember { mutableStateOf<List<HistoryEntry>>(historyStore.loadHistory()) }
                var playlists by remember { mutableStateOf<List<CustomPlaylist>>(playlistStore.loadPlaylists()) }
                var isLoading by remember { mutableStateOf(false) }
                var showPlayer by remember { mutableStateOf(false) }
                var hasPermission by remember { mutableStateOf(checkMediaPermission()) }
                var pendingPickerShuffle by remember { mutableStateOf(false) }

                val incomingExternal by externalMediaState
                val openPlayerSignal by openPlayerSignalState
                val inPip by isInPipModeState

                LaunchedEffect(incomingExternal) {
                    val item = incomingExternal ?: return@LaunchedEffect
                    PlayerEngine.playSingle(applicationContext, item)
                    showPlayer = true
                    externalMediaState.value = null
                    // Resolve real display name off the main thread for Drive / content URIs
                    if (item.uri.scheme == "content") {
                        scope.launch {
                            val resolved = MediaScanner.resolveMediaItemsAsync(applicationContext, listOf(item.uri))
                            PlayerEngine.updateQueueMetadata(resolved)
                        }
                    }
                }

                LaunchedEffect(openPlayerSignal) {
                    if (openPlayerSignal && PlayerEngine.state.value.currentItem != null) {
                        showPlayer = true
                        openPlayerSignalState.value = false
                    }
                }

                fun refreshLibrary() {
                    history = historyStore.loadHistory()
                    playlists = playlistStore.loadPlaylists()
                    if (!checkMediaPermission()) {
                        hasPermission = false
                        return
                    }
                    hasPermission = true
                    scope.launch {
                        isLoading = true
                        videos = MediaScanner.scanVideos(applicationContext)
                        audioFiles = MediaScanner.scanAudio(applicationContext)
                        isLoading = false
                    }
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) {
                    hasPermission = checkMediaPermission()
                    if (hasPermission) refreshLibrary()
                }

                // Multi-file SAF / Google Drive picker — zero main-thread blocking!
                // Immediately creates lightweight placeholders, launches playback, and resolves real Drive names in parallel on IO.
                val openMultipleLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenMultipleDocuments()
                ) { uris: List<Uri> ->
                    if (uris.isNotEmpty()) {
                        val placeholders = uris.mapIndexed { idx, uri ->
                            MediaScanner.buildQuickPlaceholderItem(uri, idx)
                        }
                        PlayerEngine.playQueue(applicationContext, placeholders, 0, shuffle = pendingPickerShuffle)
                        showPlayer = true
                        scope.launch {
                            val resolved = MediaScanner.resolveMediaItemsAsync(applicationContext, uris)
                            PlayerEngine.updateQueueMetadata(resolved)
                        }
                    }
                }

                LaunchedEffect(Unit) {
                    if (hasPermission) refreshLibrary()
                }

                if (showPlayer && PlayerEngine.state.value.currentItem != null) {
                    PlayerScreen(
                        isInPipMode = inPip,
                        onRequestPip = { enterPlayerPip() },
                        onBack = {
                            showPlayer = false
                            history = historyStore.loadHistory()
                        }
                    )
                } else {
                    LibraryScreen(
                        videos = videos,
                        audioFiles = audioFiles,
                        history = history,
                        playlists = playlists,
                        driveStore = driveStore,
                        serverStore = serverStore,
                        hasMediaPermission = hasPermission,
                        isLoading = isLoading,
                        onRequestPermission = {
                            permissionLauncher.launch(requiredPermissions())
                        },
                        onRefresh = { refreshLibrary() },
                        onOpenFilePicker = { shuffle ->
                            pendingPickerShuffle = shuffle
                            openMultipleLauncher.launch(arrayOf("*/*"))
                        },
                        onPickFromDriveApp = { shuffle ->
                            pendingPickerShuffle = shuffle
                            openMultipleLauncher.launch(arrayOf("video/*", "audio/*", "*/*"))
                        },
                        onOpenStreamUrl = { url ->
                            val driveId = if (url.contains("drive.google.com", ignoreCase = true)) {
                                GoogleDriveClient.extractDriveId(url)
                            } else null
                            val finalUrl = if (driveId != null) {
                                GoogleDriveClient.buildStreamUrl(driveId, driveStore.accessToken, driveStore.apiKey)
                            } else url
                            val item = MediaScanner.buildMediaItemFromUri(applicationContext, Uri.parse(finalUrl))
                            val withAuth = if (driveId != null && driveStore.accessToken.isNotBlank()) {
                                item.copy(
                                    vlcOptions = listOf(":http-header=Authorization: Bearer ${driveStore.accessToken}"),
                                    sourceLabel = "DRIVE"
                                )
                            } else if (driveId != null) {
                                item.copy(sourceLabel = "DRIVE")
                            } else item
                            PlayerEngine.playSingle(applicationContext, withAuth)
                            showPlayer = true
                        },
                        onPlayQueue = { items, startIndex, shuffle ->
                            if (items.isNotEmpty()) {
                                PlayerEngine.playQueue(applicationContext, items, startIndex, shuffle)
                                showPlayer = true
                            }
                        },
                        onPlayHistory = { entry ->
                            PlayerEngine.playSingle(
                                applicationContext,
                                MediaItem(
                                    id = "hist_${entry.uriString.hashCode()}",
                                    uriString = entry.uriString,
                                    title = entry.title,
                                    kind = entry.kind,
                                    durationMs = entry.durationMs,
                                    extension = entry.extension
                                )
                            )
                            showPlayer = true
                        },
                        onRemoveHistory = { uriString ->
                            historyStore.removeEntry(uriString)
                            history = historyStore.loadHistory()
                        },
                        onClearHistory = {
                            historyStore.clearHistory()
                            history = emptyList()
                        },
                        onCreatePlaylist = { name ->
                            playlistStore.createPlaylist(name)
                            playlists = playlistStore.loadPlaylists()
                        },
                        onDeletePlaylist = { id ->
                            playlistStore.deletePlaylist(id)
                            playlists = playlistStore.loadPlaylists()
                        },
                        onAddToPlaylist = { id, item ->
                            playlistStore.addItemToPlaylist(id, item)
                            playlists = playlistStore.loadPlaylists()
                        },
                        onRemoveFromPlaylist = { id, uri ->
                            playlistStore.removeItemFromPlaylist(id, uri)
                            playlists = playlistStore.loadPlaylists()
                        },
                        onResumeCurrentPlayer = {
                            if (PlayerEngine.state.value.currentItem != null) {
                                showPlayer = true
                            }
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipModeState.value = isInPictureInPictureMode
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(PlaybackService.EXTRA_OPEN_PLAYER, false) == true) {
            openPlayerSignalState.value = true
            return
        }
        if (intent?.action == Intent.ACTION_VIEW) {
            val uri = intent.data ?: return
            externalMediaState.value = MediaScanner.buildQuickPlaceholderItem(uri, 0).copy(
                mimeType = intent.type
            )
        }
    }

    private fun enterPlayerPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                enterPictureInPictureMode(params)
            }
        }
    }

    private fun requiredPermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    private fun checkMediaPermission(): Boolean {
        val mediaPerms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            listOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        return mediaPerms.any { perm ->
            ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
        }
    }
}
