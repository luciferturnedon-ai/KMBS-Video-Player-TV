package com.omniplay.player.ui.library

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omniplay.player.data.DriveThumbnailLoader
import com.omniplay.player.data.GoogleDriveClient
import com.omniplay.player.data.GoogleDriveStore
import com.omniplay.player.data.GoogleOAuthClient
import com.omniplay.player.data.LocalAuthServer
import com.omniplay.player.data.NetworkServerStore
import com.omniplay.player.model.BrowserViewMode
import com.omniplay.player.model.DriveItem
import com.omniplay.player.model.DriveSavedLink
import com.omniplay.player.model.GridSize
import com.omniplay.player.model.MediaItem
import com.omniplay.player.model.MediaKind
import com.omniplay.player.ui.theme.ElectricCyan
import com.omniplay.player.ui.theme.ErrorCoral
import com.omniplay.player.ui.theme.IndigoAccent
import com.omniplay.player.ui.theme.OutlineSubtle
import com.omniplay.player.ui.theme.SuccessMint
import com.omniplay.player.ui.theme.SurfaceDark
import com.omniplay.player.ui.theme.SurfaceElevated
import com.omniplay.player.ui.theme.TextPrimary
import com.omniplay.player.ui.theme.TextSecondary
import com.omniplay.player.ui.theme.tvFocusHighlight
import com.omniplay.player.util.FormatUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DriveTab(
    driveStore: GoogleDriveStore,
    onPickFromDriveApp: (shuffle: Boolean) -> Unit,
    onPlayQueue: (List<MediaItem>, Int, Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var accessToken by remember { mutableStateOf(driveStore.accessToken) }
    var refreshToken by remember { mutableStateOf(driveStore.refreshToken) }
    var oauthClientId by remember { mutableStateOf(driveStore.oauthClientId) }
    var accountEmail by remember { mutableStateOf(driveStore.accountEmail) }
    var accountName by remember { mutableStateOf(driveStore.accountName) }
    var apiKey by remember { mutableStateOf(driveStore.apiKey) }
    var rootFolderId by remember { mutableStateOf(driveStore.rootFolderId) }
    var savedLinks by remember { mutableStateOf(driveStore.loadSavedLinks()) }

    val serverStore = remember(context) { NetworkServerStore(context) }
    var isSigningInBrowser by remember { mutableStateOf(false) }
    var phoneSetupInfo by remember { mutableStateOf<LocalAuthServer.PhoneSetupInfo?>(null) }

    var viewMode by remember {
        mutableStateOf(
            runCatching { BrowserViewMode.valueOf(driveStore.browserViewModeName) }
                .getOrDefault(BrowserViewMode.LIST)
        )
    }
    var gridSize by remember {
        mutableStateOf(
            runCatching { GridSize.valueOf(driveStore.browserGridSizeName) }
                .getOrDefault(GridSize.MEDIUM)
        )
    }

    val folderStack = remember { mutableStateListOf<Pair<String, String>>() }
    var driveItems by remember { mutableStateOf<List<DriveItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    // Multi-select state (supports selecting BOTH folders & video files together!)
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isGatheringSelection by remember { mutableStateOf(false) }
    var gatheringStatusText by remember { mutableStateOf("") }

    var showConfigDialog by remember { mutableStateOf(false) }
    var showAddLinkDialog by remember { mutableStateOf(false) }

    val isConfigured = accessToken.isNotBlank() || refreshToken.isNotBlank() || apiKey.isNotBlank()
    val isSignedInGoogle = refreshToken.isNotBlank() || (accessToken.isNotBlank() && accountEmail.isNotBlank())

    fun syncStoreState() {
        accessToken = driveStore.accessToken
        refreshToken = driveStore.refreshToken
        oauthClientId = driveStore.oauthClientId
        accountEmail = driveStore.accountEmail
        accountName = driveStore.accountName
        apiKey = driveStore.apiKey
        rootFolderId = driveStore.rootFolderId
    }

    DisposableEffect(Unit) {
        onDispose {
            LocalAuthServer.stopLoopbackListener()
            LocalAuthServer.stopPhoneSetupServer()
        }
    }

    fun updateViewMode(next: BrowserViewMode) {
        viewMode = next
        driveStore.browserViewModeName = next.name
    }

    fun updateGridSize(next: GridSize) {
        gridSize = next
        driveStore.browserGridSizeName = next.name
        if (viewMode != BrowserViewMode.GRID) {
            updateViewMode(BrowserViewMode.GRID)
        }
    }

    fun exitSelectionMode() {
        selectionMode = false
        selectedIds = emptySet()
    }

    fun toggleSelected(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    fun loadCurrentFolder() {
        val currentId = folderStack.lastOrNull()?.first ?: rootFolderId
        if (!isConfigured) return
        loadJob?.cancel()
        searchQuery = ""
        exitSelectionMode()
        loadJob = scope.launch {
            isLoading = true
            isLoadingMore = false
            errorMsg = null
            driveItems = emptyList()
            val freshToken = if (driveStore.refreshToken.isNotBlank() && driveStore.oauthClientId.isNotBlank()) {
                GoogleOAuthClient.getValidAccessToken(driveStore).also { accessToken = it }
            } else {
                accessToken
            }
            var result = GoogleDriveClient.listFolder(
                folderId = currentId,
                accessToken = freshToken,
                apiKey = apiKey,
                onProgress = { partial, isDone ->
                    driveItems = partial
                    isLoading = false
                    isLoadingMore = !isDone
                }
            )
            // Retry once with forced OAuth refresh on HTTP 401
            val firstErr = result.exceptionOrNull()?.message.orEmpty()
            if (result.isFailure &&
                driveStore.refreshToken.isNotBlank() &&
                (firstErr.contains("401") || firstErr.contains("expired", true) || firstErr.contains("authError", true))
            ) {
                val refreshed = GoogleOAuthClient.getValidAccessToken(driveStore, forceRefresh = true)
                if (refreshed.isNotBlank()) {
                    accessToken = refreshed
                    result = GoogleDriveClient.listFolder(
                        folderId = currentId,
                        accessToken = refreshed,
                        apiKey = apiKey,
                        onProgress = { partial, isDone ->
                            driveItems = partial
                            isLoading = false
                            isLoadingMore = !isDone
                        }
                    )
                }
            }
            result.onSuccess { list ->
                driveItems = list
            }.onFailure { err ->
                if (err !is CancellationException) {
                    if (driveItems.isEmpty()) {
                        errorMsg = err.message ?: "Failed to load Google Drive folder"
                    } else {
                        Toast.makeText(
                            context,
                            "Loaded ${driveItems.size} items (stopped early: ${err.message})",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
            isLoading = false
            isLoadingMore = false
        }
    }

    fun startFirestickBrowserSignIn() {
        if (driveStore.oauthClientId.isBlank()) {
            Toast.makeText(
                context,
                "First enter your Desktop OAuth Client ID once via Phone Setup or Settings.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val session = runCatching {
            LocalAuthServer.startLoopbackOAuthListener(
                scope = scope,
                clientId = driveStore.oauthClientId,
                onCodeReceived = { sess, code, state ->
                    scope.launch {
                        val res = GoogleOAuthClient.completeSignInWithCode(
                            store = driveStore,
                            session = sess,
                            codeOrUrl = code,
                            validatedStateFromLoopback = state
                        )
                        isSigningInBrowser = false
                        // Bring KMBS Video Player TV back to the foreground after TV browser redirect
                        runCatching {
                            val bringFront = Intent(context, com.omniplay.player.MainActivity::class.java).apply {
                                addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                                )
                            }
                            context.startActivity(bringFront)
                        }
                        res.onSuccess { info ->
                            syncStoreState()
                            folderStack.clear()
                            folderStack.add(rootFolderId to "Drive Root")
                            val who = info.email.ifBlank { info.displayName }.ifBlank { "Google Account" }
                            Toast.makeText(context, "Signed in as $who!", Toast.LENGTH_LONG).show()
                            loadCurrentFolder()
                        }.onFailure { err ->
                            Toast.makeText(context, "Google sign-in failed: ${err.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                onError = { msg ->
                    isSigningInBrowser = false
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            )
        }.getOrNull()
        if (session == null) {
            Toast.makeText(context, "Could not start TV OAuth callback server.", Toast.LENGTH_SHORT).show()
            return
        }
        isSigningInBrowser = true
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(session.authUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            isSigningInBrowser = false
            LocalAuthServer.stopLoopbackListener()
            Toast.makeText(
                context,
                "No browser found on this TV. Install Amazon Silk / TV Bro or configure an HTTPS callback URL in Phone Setup.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    fun startPhoneSetup() {
        val info = LocalAuthServer.startPhoneSetupServer(
            scope = scope,
            driveStore = driveStore,
            serverStore = serverStore,
            callbacks = LocalAuthServer.SetupCallbacks(
                onGoogleConnected = {
                    syncStoreState()
                    phoneSetupInfo = null
                    LocalAuthServer.stopPhoneSetupServer()
                    folderStack.clear()
                    folderStack.add(rootFolderId to "Drive Root")
                    val who = accountEmail.ifBlank { accountName }.ifBlank { "Google Account" }
                    Toast.makeText(context, "Signed in as $who!", Toast.LENGTH_LONG).show()
                    loadCurrentFolder()
                },
                onDriveConfigSaved = {
                    syncStoreState()
                    Toast.makeText(context, "Saved Drive settings from phone!", Toast.LENGTH_SHORT).show()
                },
                onStartTvOAuth = {
                    phoneSetupInfo = null
                    LocalAuthServer.stopPhoneSetupServer()
                    startFirestickBrowserSignIn()
                },
                onCloudServerAdded = { srv ->
                    Toast.makeText(context, "Added '${srv.name}' to Network / Cloud tab!", Toast.LENGTH_LONG).show()
                }
            )
        )
        if (info == null) {
            Toast.makeText(context, "Could not detect Wi-Fi IP address. Connect Firestick/TV to Wi-Fi.", Toast.LENGTH_LONG).show()
        } else {
            phoneSetupInfo = info
        }
    }

    fun launchSelectedQueue(shuffle: Boolean) {
        if (selectedIds.isEmpty() || isGatheringSelection) return
        val chosen = driveItems.filter { it.id in selectedIds }
        val directFiles = chosen.filterNot { it.isFolder }
        val folderIds = chosen.filter { it.isFolder }.map { it.id }

        if (folderIds.isEmpty()) {
            val mediaQueue = directFiles.map { GoogleDriveClient.toMediaItem(it, accessToken, apiKey) }
            exitSelectionMode()
            if (mediaQueue.isNotEmpty()) {
                onPlayQueue(mediaQueue, 0, shuffle)
            }
            return
        }

        scope.launch {
            isGatheringSelection = true
            gatheringStatusText = "Gathering videos from ${folderIds.size} selected folder${if (folderIds.size == 1) "" else "s"}…"
            val freshToken = if (driveStore.refreshToken.isNotBlank() && driveStore.oauthClientId.isNotBlank()) {
                GoogleOAuthClient.getValidAccessToken(driveStore).also { accessToken = it }
            } else accessToken
            val res = GoogleDriveClient.listPlayableRecursive(
                folderIds = folderIds,
                accessToken = freshToken,
                apiKey = apiKey,
                onStatus = { count, folderHint ->
                    gatheringStatusText = "Scanning $folderHint… ($count videos found)"
                }
            )
            isGatheringSelection = false
            gatheringStatusText = ""
            res.onSuccess { nestedFiles ->
                val seen = HashSet<String>()
                val combined = ArrayList<DriveItem>(directFiles.size + nestedFiles.size)
                (directFiles + nestedFiles).forEach { item ->
                    if (seen.add(item.id)) combined.add(item)
                }
                val queue = combined.map { GoogleDriveClient.toMediaItem(it, freshToken, apiKey) }
                exitSelectionMode()
                if (queue.isEmpty()) {
                    Toast.makeText(context, "No playable videos found in selected folders.", Toast.LENGTH_SHORT).show()
                } else {
                    onPlayQueue(queue, 0, shuffle)
                }
            }.onFailure { err ->
                Toast.makeText(context, "Failed scanning selected folders: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(isConfigured, rootFolderId) {
        if (isConfigured) {
            folderStack.clear()
            folderStack.add(rootFolderId to "Drive Root")
            loadCurrentFolder()
        }
    }

    val folderCount = remember(driveItems) { driveItems.count { it.isFolder } }
    val playableCount = remember(driveItems) { driveItems.size - folderCount }

    val playableDriveMedia = remember(driveItems, accessToken, apiKey) {
        driveItems.filterNot { it.isFolder }.map {
            GoogleDriveClient.toMediaItem(it, accessToken, apiKey)
        }
    }
    val playableIndexById = remember(playableDriveMedia) {
        val map = HashMap<String, Int>(playableDriveMedia.size)
        playableDriveMedia.forEachIndexed { i, m -> map[m.id] = i }
        map
    }

    val filteredDriveItems = remember(driveItems, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) driveItems
        else driveItems.filter { it.name.contains(q, ignoreCase = true) }
    }

    val savedMediaItems = remember(savedLinks, accessToken, apiKey) {
        savedLinks.map { link ->
            MediaItem(
                id = "dlink_${link.id}",
                uriString = GoogleDriveClient.buildStreamUrl(link.fileId, accessToken, apiKey),
                title = link.title,
                kind = MediaKind.STREAM,
                extension = FormatUtils.extractExtension(link.title),
                vlcOptions = if (accessToken.isNotBlank()) listOf(":http-header=Authorization: Bearer $accessToken") else emptyList(),
                sourceLabel = "DRIVE"
            )
        }
    }

    val activeColumns = if (viewMode == BrowserViewMode.GRID) {
        GridCells.Adaptive(minSize = gridSize.minCardWidthDp.dp)
    } else {
        GridCells.Fixed(1)
    }

    LazyVerticalGrid(
        columns = activeColumns,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Quick Pick from Google Drive App (Zero Setup)
        item(span = { GridItemSpan(maxLineSpan) }) {
            Surface(
                color = SurfaceDark,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ElectricCyan.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Cloud, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Google Drive Playback", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            if (isSignedInGoogle) {
                                Text(
                                    text = "Signed in as ${accountEmail.ifBlank { accountName }.ifBlank { "Google Account" }} • Auto-Refresh ON",
                                    color = SuccessMint,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else if (isSigningInBrowser) {
                                Text(
                                    text = "Waiting for Google sign-in in TV browser…",
                                    color = ElectricCyan,
                                    fontSize = 11.sp
                                )
                            }
                        }
                        if (isSignedInGoogle) {
                            IconButton(
                                onClick = {
                                    val tok = driveStore.refreshToken.ifBlank { driveStore.accessToken }
                                    driveStore.clearGoogleAccount()
                                    syncStoreState()
                                    driveItems = emptyList()
                                    folderStack.clear()
                                    scope.launch { GoogleOAuthClient.revokeToken(tok) }
                                    Toast.makeText(context, "Signed out of Google Drive.", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.size(32.dp).tvFocusHighlight(RoundedCornerShape(16.dp), ErrorCoral)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = "Sign out", tint = ErrorCoral, modifier = Modifier.size(18.dp))
                            }
                        }
                        IconButton(
                            onClick = { showConfigDialog = true },
                            modifier = Modifier.size(32.dp).tvFocusHighlight(RoundedCornerShape(16.dp))
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Drive settings", tint = ElectricCyan, modifier = Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (isSignedInGoogle) {
                            "Permanent OAuth sign-in active. Browse 3,000+ videos, Shared Drives, thumbnails & multi-folder shuffle."
                        } else {
                            "Sign in with your Gmail using Firestick Browser or Phone Setup (permanent auto-refresh — no API key rate limits!)."
                        },
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (isSigningInBrowser) {
                                    LocalAuthServer.stopLoopbackListener()
                                    isSigningInBrowser = false
                                    Toast.makeText(context, "Google sign-in cancelled.", Toast.LENGTH_SHORT).show()
                                } else {
                                    startFirestickBrowserSignIn()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = when {
                                    isSigningInBrowser -> ErrorCoral
                                    isSignedInGoogle -> SurfaceElevated
                                    else -> SuccessMint
                                },
                                contentColor = when {
                                    isSigningInBrowser -> Color.White
                                    isSignedInGoogle -> TextPrimary
                                    else -> Color(0xFF041A12)
                                }
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).tvFocusHighlight(RoundedCornerShape(10.dp), Color.White),
                            contentPadding = PaddingValues(vertical = 10.dp)
                        ) {
                            Icon(
                                if (isSigningInBrowser) Icons.Rounded.Close else Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    isSigningInBrowser -> "Cancel Sign-In"
                                    isSignedInGoogle -> "Switch Google"
                                    else -> "Sign in with Google"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                maxLines = 1
                            )
                        }
                        Button(
                            onClick = { startPhoneSetup() },
                            colors = ButtonDefaults.buttonColors(containerColor = SurfaceElevated, contentColor = ElectricCyan),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .border(1.dp, ElectricCyan.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .tvFocusHighlight(RoundedCornerShape(10.dp), ElectricCyan),
                            contentPadding = PaddingValues(vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Setup via Phone (Wi-Fi)", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onPickFromDriveApp(false) },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF04131E)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).tvFocusHighlight(RoundedCornerShape(10.dp), Color.White),
                            contentPadding = PaddingValues(vertical = 9.dp)
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pick Videos", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { onPickFromDriveApp(true) },
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent, contentColor = Color(0xFF0F1028)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).tvFocusHighlight(RoundedCornerShape(10.dp), Color.White),
                            contentPadding = PaddingValues(vertical = 9.dp)
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pick & Shuffle", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Saved Drive Links Section
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Saved Drive Links", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                if (savedMediaItems.size > 1) {
                    TextButton(
                        onClick = { onPlayQueue(savedMediaItems, 0, true) },
                        modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp), IndigoAccent)
                    ) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = IndigoAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Shuffle All", color = IndigoAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                TextButton(
                    onClick = { showAddLinkDialog = true },
                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Link", color = ElectricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (savedLinks.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(
                    color = SurfaceDark.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No saved Google Drive links yet. Tap 'Add Link' to paste a shared Drive file or folder link.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        } else {
            items(savedLinks, key = { "link_${it.id}" }, span = { GridItemSpan(maxLineSpan) }) { link ->
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .tvFocusHighlight(RoundedCornerShape(12.dp))
                        .clickable {
                            val idx = savedLinks.indexOfFirst { it.id == link.id }.coerceAtLeast(0)
                            onPlayQueue(savedMediaItems, idx, false)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ElectricCyan.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Link, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(link.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("ID: ${link.fileId.take(18)}…", color = TextSecondary, fontSize = 11.sp)
                        }
                        IconButton(
                            onClick = {
                                driveStore.removeSavedLink(link.id)
                                savedLinks = driveStore.loadSavedLinks()
                            },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(16.dp))
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Drive REST API v3 Folder Browser Header + Controls
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(4.dp))
                HorizontalDivider(color = OutlineSubtle)
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (folderStack.size > 1) {
                        IconButton(
                            onClick = {
                                folderStack.removeAt(folderStack.lastIndex)
                                loadCurrentFolder()
                            },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(20.dp))
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Up", tint = TextPrimary)
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isConfigured) (folderStack.lastOrNull()?.second ?: "Drive Browser") else "Drive Folder Browser (API v3)",
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!isConfigured) {
                            Text("Optional: connect API Key or OAuth token to browse & shuffle folders", color = TextSecondary, fontSize = 11.sp)
                        } else {
                            val countText = when {
                                isLoading -> "Loading folder contents…"
                                isLoadingMore -> "Loaded ${driveItems.size} items ($playableCount videos${if (folderCount > 0) ", $folderCount folders" else ""}) • Loading more…"
                                else -> "${driveItems.size} total • $playableCount video${if (playableCount == 1) "" else "s"}" +
                                    if (folderCount > 0) " • $folderCount folder${if (folderCount == 1) "" else "s"}" else ""
                            }
                            Text(
                                text = countText,
                                color = if (isLoadingMore) IndigoAccent else ElectricCyan,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (isConfigured && playableDriveMedia.isNotEmpty() && !selectionMode) {
                        TextButton(
                            onClick = { onPlayQueue(playableDriveMedia, 0, true) },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(10.dp), IndigoAccent)
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = IndigoAccent, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Shuffle ($playableCount)", color = IndigoAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        TextButton(
                            onClick = { onPlayQueue(playableDriveMedia, 0, false) },
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(10.dp), ElectricCyan)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                            Text("Play", color = ElectricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Toolbar: Select Mode + List/Grid toggle + Grid Size (Small / Med / Large)
                if (isConfigured && driveItems.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        FilterChip(
                            selected = selectionMode,
                            onClick = { if (selectionMode) exitSelectionMode() else selectionMode = true },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (selectionMode) Icons.Rounded.Close else Icons.Rounded.Checklist,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(if (selectionMode) "Done" else "Select", fontSize = 11.sp, fontWeight = FontWeight.SemiBold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricCyan.copy(alpha = 0.22f),
                                selectedLabelColor = ElectricCyan,
                                selectedLeadingIconColor = ElectricCyan
                            ),
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                        )
                        FilterChip(
                            selected = viewMode == BrowserViewMode.LIST,
                            onClick = { updateViewMode(BrowserViewMode.LIST) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ViewList, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("List", fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                                selectedLabelColor = ElectricCyan,
                                selectedLeadingIconColor = ElectricCyan
                            ),
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                        )
                        FilterChip(
                            selected = viewMode == BrowserViewMode.GRID,
                            onClick = { updateViewMode(BrowserViewMode.GRID) },
                            leadingIcon = { Icon(Icons.Rounded.GridView, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Grid", fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                                selectedLabelColor = ElectricCyan,
                                selectedLeadingIconColor = ElectricCyan
                            ),
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                        )
                        if (viewMode == BrowserViewMode.GRID) {
                            GridSize.entries.forEach { sz ->
                                FilterChip(
                                    selected = gridSize == sz,
                                    onClick = { updateGridSize(sz) },
                                    label = { Text(sz.label, fontSize = 11.sp, fontWeight = if (gridSize == sz) FontWeight.Bold else FontWeight.Normal) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = IndigoAccent.copy(alpha = 0.24f),
                                        selectedLabelColor = IndigoAccent
                                    ),
                                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp), IndigoAccent)
                                )
                            }
                        }
                    }
                }

                // Multi-Select Queue Action Bar
                if (selectionMode) {
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, ElectricCyan.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${selectedIds.size} selected",
                                    color = ElectricCyan,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(end = 4.dp, top = 8.dp)
                                )
                                TextButton(
                                    onClick = { selectedIds = filteredDriveItems.map { it.id }.toSet() },
                                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                                ) {
                                    Text("Select All", color = TextPrimary, fontSize = 12.sp)
                                }
                                TextButton(
                                    onClick = { selectedIds = emptySet() },
                                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                                ) {
                                    Text("Clear", color = TextSecondary, fontSize = 12.sp)
                                }
                                Button(
                                    onClick = { launchSelectedQueue(shuffle = false) },
                                    enabled = selectedIds.isNotEmpty() && !isGatheringSelection,
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF04131E)),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp), Color.White)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Play Selected", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                                Button(
                                    onClick = { launchSelectedQueue(shuffle = true) },
                                    enabled = selectedIds.isNotEmpty() && !isGatheringSelection,
                                    colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent, contentColor = Color(0xFF0F1028)),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp), Color.White)
                                ) {
                                    Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Shuffle Selected", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                            if (isGatheringSelection) {
                                Spacer(Modifier.height(6.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(color = ElectricCyan, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(gatheringStatusText, color = TextSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        if (isConfigured && driveItems.size > 20) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search ${driveItems.size} items in this folder…", color = TextSecondary, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = OutlineSubtle,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        if (!isConfigured) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                OutlinedButton(
                    onClick = { showConfigDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().tvFocusHighlight(RoundedCornerShape(10.dp))
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Configure Google Drive API / Token", color = ElectricCyan, fontWeight = FontWeight.SemiBold)
                }
            }
        } else if (isLoading) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ElectricCyan)
                }
            }
        } else if (errorMsg != null) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(errorMsg ?: "", color = ErrorCoral, fontSize = 12.sp)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { loadCurrentFolder() }) { Text("Retry", color = ElectricCyan) }
                            TextButton(onClick = { showConfigDialog = true }) { Text("Edit Settings", color = IndigoAccent) }
                        }
                    }
                }
            }
        } else if (filteredDriveItems.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = if (searchQuery.isNotBlank()) "No files match \"$searchQuery\"." else "No videos or folders found in this Drive folder.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        } else {
            items(filteredDriveItems, key = { it.id }) { item ->
                val isSelected = item.id in selectedIds
                val onCardClick = {
                    if (selectionMode) {
                        toggleSelected(item.id)
                    } else if (item.isFolder) {
                        folderStack.add(item.id to item.name)
                        loadCurrentFolder()
                    } else {
                        val idx = playableIndexById["gdrive_${item.id}"] ?: 0
                        onPlayQueue(playableDriveMedia, idx, false)
                    }
                }
                if (viewMode == BrowserViewMode.GRID) {
                    DriveGridCard(
                        item = item,
                        accessToken = accessToken,
                        gridSize = gridSize,
                        selectionMode = selectionMode,
                        isSelected = isSelected,
                        onClick = onCardClick
                    )
                } else {
                    DriveListCard(
                        item = item,
                        accessToken = accessToken,
                        selectionMode = selectionMode,
                        isSelected = isSelected,
                        onClick = onCardClick
                    )
                }
            }
            if (isLoadingMore) {
                item(key = "drive_loading_more_footer", span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(color = ElectricCyan, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Loading remaining videos… (${driveItems.size} loaded)", color = TextSecondary, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    if (showAddLinkDialog) {
        var titleInput by remember { mutableStateOf("") }
        var urlInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddLinkDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Add Google Drive Link", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Paste a shared Google Drive file URL (for folders, set Root Folder ID in API Settings).", color = TextSecondary, fontSize = 12.sp)
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("Title (optional)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("Google Drive URL or File ID") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val id = GoogleDriveClient.extractDriveId(urlInput)
                        if (id == null) {
                            Toast.makeText(context, "Could not find a Google Drive ID in that link", Toast.LENGTH_SHORT).show()
                        } else if (GoogleDriveClient.isFolderUrl(urlInput)) {
                            driveStore.rootFolderId = id
                            rootFolderId = id
                            folderStack.clear()
                            folderStack.add(id to "Shared Folder")
                            showAddLinkDialog = false
                            if (isConfigured) loadCurrentFolder()
                            else showConfigDialog = true
                        } else {
                            val streamUrl = GoogleDriveClient.buildStreamUrl(id, accessToken, apiKey)
                            val link = DriveSavedLink(
                                id = UUID.randomUUID().toString(),
                                title = titleInput.trim().ifBlank { "Drive Video (${id.take(8)})" },
                                fileId = id,
                                streamUrl = streamUrl
                            )
                            driveStore.addSavedLink(link)
                            savedLinks = driveStore.loadSavedLinks()
                            showAddLinkDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF04131E))
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showAddLinkDialog = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }

    if (showConfigDialog) {
        var clientIdInput by remember { mutableStateOf(oauthClientId) }
        var clientSecretInput by remember { mutableStateOf(driveStore.oauthClientSecret) }
        var tokenInput by remember { mutableStateOf(accessToken) }
        var keyInput by remember { mutableStateOf(apiKey) }
        var folderInput by remember { mutableStateOf(rootFolderId) }
        var showAdvanced by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showConfigDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Google Drive Settings", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text(
                        "One-time setup for permanent Gmail sign-in on Firestick/TV:\n" +
                            "1. In Google Cloud Console → Credentials → Create OAuth client ID → choose \"Desktop app\".\n" +
                            "2. Paste Client ID & Secret below (or tap \"Setup via Phone\" to paste from your phone).\n" +
                            "3. Tap \"Sign in with Google\" — your TV stays signed in permanently with auto-refresh!",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp
                    )
                    OutlinedTextField(
                        value = clientIdInput,
                        onValueChange = { clientIdInput = it },
                        label = { Text("Desktop OAuth Client ID") },
                        placeholder = { Text("xxxx.apps.googleusercontent.com") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = clientSecretInput,
                        onValueChange = { clientSecretInput = it },
                        label = { Text("Desktop OAuth Client Secret") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = folderInput,
                        onValueChange = { folderInput = it },
                        label = { Text("Root Folder ID or URL") },
                        placeholder = { Text("root") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        onClick = { showAdvanced = !showAdvanced },
                        modifier = Modifier.align(Alignment.Start)
                    ) {
                        Text(
                            if (showAdvanced) "Hide Advanced (API Key / Manual Token)" else "Show Advanced (API Key / Manual Token)",
                            color = ElectricCyan,
                            fontSize = 11.sp
                        )
                    }
                    if (showAdvanced) {
                        OutlinedTextField(
                            value = keyInput,
                            onValueChange = { keyInput = it },
                            label = { Text("API Key (public folders only)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = tokenInput,
                            onValueChange = { tokenInput = it },
                            label = { Text("Manual OAuth Token (optional)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsedFolder = GoogleDriveClient.extractDriveId(folderInput) ?: folderInput.trim().ifBlank { "root" }
                        driveStore.oauthClientId = clientIdInput
                        driveStore.oauthClientSecret = clientSecretInput
                        driveStore.accessToken = tokenInput
                        driveStore.apiKey = keyInput
                        driveStore.rootFolderId = parsedFolder
                        syncStoreState()
                        folderStack.clear()
                        folderStack.add(rootFolderId to "Drive Root")
                        showConfigDialog = false
                        if (isConfigured) loadCurrentFolder()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF04131E))
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        showConfigDialog = false
                        startPhoneSetup()
                    }) { Text("Use Phone", color = IndigoAccent) }
                    TextButton(onClick = { showConfigDialog = false }) { Text("Cancel", color = TextSecondary) }
                }
            }
        )
    }

    phoneSetupInfo?.let { info ->
        AlertDialog(
            onDismissRequest = {
                LocalAuthServer.stopPhoneSetupServer()
                phoneSetupInfo = null
            },
            containerColor = SurfaceDark,
            title = { Text("Setup via Phone (Same Wi-Fi)", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Open this address on your phone browser (same Wi-Fi as Firestick/TV):",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.5.dp, ElectricCyan.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = info.url,
                                color = ElectricCyan,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "TV PIN: ${info.pin}",
                                color = SuccessMint,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Text(
                        "On your phone you can:\n" +
                            "• Paste your Desktop OAuth Client ID & Secret once (encrypted on TV only)\n" +
                            "• Tap \"Start Google Sign-In on TV\" — TV browser handles callback cleanly\n" +
                            "• Add WebDAV / SMB / FTP / SFTP cloud drives with username & password",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        lineHeight = 16.sp
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        LocalAuthServer.stopPhoneSetupServer()
                        phoneSetupInfo = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF04131E))
                ) { Text("Close", fontWeight = FontWeight.Bold) }
            }
        )
    }
}

@Composable
private fun DriveListCard(
    item: DriveItem,
    accessToken: String,
    selectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    var thumb by remember(item.id) {
        mutableStateOf(
            item.thumbnailUrl?.let { DriveThumbnailLoader.getCached(item.id, 320) }
        )
    }
    LaunchedEffect(item.id, item.thumbnailUrl) {
        val url = item.thumbnailUrl
        if (!item.isFolder && !url.isNullOrBlank() && thumb == null) {
            thumb = DriveThumbnailLoader.load(item.id, url, accessToken, 320)
        }
    }

    Surface(
        color = if (isSelected) ElectricCyan.copy(alpha = 0.14f) else SurfaceDark,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(1.5.dp, ElectricCyan, RoundedCornerShape(12.dp))
                else Modifier
            )
            .clip(RoundedCornerShape(12.dp))
            .tvFocusHighlight(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectionMode) {
                Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                    contentDescription = null,
                    tint = if (isSelected) ElectricCyan else TextSecondary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            Box(
                modifier = Modifier
                    .width(if (item.isFolder) 42.dp else 80.dp)
                    .height(if (item.isFolder) 42.dp else 46.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (item.isFolder) IndigoAccent.copy(alpha = 0.16f) else SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null && !item.isFolder) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = when {
                            item.isFolder -> Icons.Rounded.Folder
                            item.mimeType.startsWith("audio/") -> Icons.Rounded.MusicNote
                            else -> Icons.Rounded.Movie
                        },
                        contentDescription = null,
                        tint = if (item.isFolder) IndigoAccent else ElectricCyan,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(item.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = if (item.isFolder) "Folder" else FormatUtils.formatSize(item.sizeBytes).ifBlank { FormatUtils.extractExtension(item.name).uppercase() },
                    color = TextSecondary,
                    fontSize = 11.sp
                )
            }
        }
    }
}

@Composable
private fun DriveGridCard(
    item: DriveItem,
    accessToken: String,
    gridSize: GridSize,
    selectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val reqPx = gridSize.thumbRequestPx
    var thumb by remember(item.id, reqPx) {
        mutableStateOf(
            item.thumbnailUrl?.let { DriveThumbnailLoader.getCached(item.id, reqPx) }
        )
    }
    LaunchedEffect(item.id, item.thumbnailUrl, reqPx) {
        val url = item.thumbnailUrl
        if (!item.isFolder && !url.isNullOrBlank() && thumb == null) {
            thumb = DriveThumbnailLoader.load(item.id, url, accessToken, reqPx)
        }
    }

    val shape = RoundedCornerShape(14.dp)
    Surface(
        color = if (isSelected) ElectricCyan.copy(alpha = 0.14f) else SurfaceDark,
        shape = shape,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) Modifier.border(2.dp, ElectricCyan, shape)
                else Modifier
            )
            .clip(shape)
            .tvFocusHighlight(shape)
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(if (item.isFolder) IndigoAccent.copy(alpha = 0.16f) else SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null && !item.isFolder) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = when {
                            item.isFolder -> Icons.Rounded.Folder
                            item.mimeType.startsWith("audio/") -> Icons.Rounded.MusicNote
                            else -> Icons.Rounded.Movie
                        },
                        contentDescription = null,
                        tint = if (item.isFolder) IndigoAccent else ElectricCyan.copy(alpha = 0.85f),
                        modifier = Modifier.size(
                            when (gridSize) {
                                GridSize.SMALL -> 34.dp
                                GridSize.MEDIUM -> 46.dp
                                GridSize.LARGE -> 62.dp
                            }
                        )
                    )
                }
                if (selectionMode) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.Black.copy(alpha = 0.68f))
                            .padding(2.dp)
                    ) {
                        Icon(
                            imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                            contentDescription = null,
                            tint = if (isSelected) ElectricCyan else Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                val badgeText = if (item.isFolder) "FOLDER" else FormatUtils.extractExtension(item.name).uppercase()
                if (badgeText.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badgeText,
                            color = if (item.isFolder) IndigoAccent else ElectricCyan,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                    text = item.name,
                    color = TextPrimary,
                    fontSize = when (gridSize) {
                        GridSize.SMALL -> 11.sp
                        GridSize.MEDIUM -> 12.sp
                        GridSize.LARGE -> 13.sp
                    },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val sizeLabel = if (item.isFolder) "Select or open folder" else FormatUtils.formatSize(item.sizeBytes)
                if (sizeLabel.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(sizeLabel, color = TextSecondary, fontSize = 10.sp, maxLines = 1)
                }
            }
        }
    }
}
