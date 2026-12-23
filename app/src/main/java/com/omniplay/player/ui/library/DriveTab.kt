package com.omniplay.player.ui.library

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omniplay.player.ui.theme.tvFocusHighlight
import com.omniplay.player.data.GoogleDriveClient
import com.omniplay.player.data.GoogleDriveStore
import com.omniplay.player.model.DriveItem
import com.omniplay.player.model.DriveSavedLink
import com.omniplay.player.model.MediaItem
import com.omniplay.player.model.MediaKind
import com.omniplay.player.ui.theme.ElectricCyan
import com.omniplay.player.ui.theme.ErrorCoral
import com.omniplay.player.ui.theme.IndigoAccent
import com.omniplay.player.ui.theme.OutlineSubtle
import com.omniplay.player.ui.theme.SurfaceDark
import com.omniplay.player.ui.theme.SurfaceElevated
import com.omniplay.player.ui.theme.TextPrimary
import com.omniplay.player.ui.theme.TextSecondary
import com.omniplay.player.util.FormatUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun DriveTab(
    driveStore: GoogleDriveStore,
    onPickFromDriveApp: (shuffle: Boolean) -> Unit,
    onPlayQueue: (List<MediaItem>, Int, Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var accessToken by remember { mutableStateOf(driveStore.accessToken) }
    var apiKey by remember { mutableStateOf(driveStore.apiKey) }
    var rootFolderId by remember { mutableStateOf(driveStore.rootFolderId) }
    var savedLinks by remember { mutableStateOf(driveStore.loadSavedLinks()) }

    val folderStack = remember { mutableStateListOf<Pair<String, String>>() }
    var driveItems by remember { mutableStateOf<List<DriveItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    var showConfigDialog by remember { mutableStateOf(false) }
    var showAddLinkDialog by remember { mutableStateOf(false) }

    val isConfigured = accessToken.isNotBlank() || apiKey.isNotBlank()

    fun loadCurrentFolder() {
        val currentId = folderStack.lastOrNull()?.first ?: rootFolderId
        if (!isConfigured) return
        loadJob?.cancel()
        searchQuery = ""
        loadJob = scope.launch {
            isLoading = true
            isLoadingMore = false
            errorMsg = null
            driveItems = emptyList()
            val result = GoogleDriveClient.listFolder(
                folderId = currentId,
                accessToken = accessToken,
                apiKey = apiKey,
                onProgress = { partial, isDone ->
                    driveItems = partial
                    isLoading = false
                    isLoadingMore = !isDone
                }
            )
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

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Quick Pick from Google Drive App (Zero Setup)
        item {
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
                        Text("Google Drive Playback", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        IconButton(onClick = { showConfigDialog = true }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Drive API settings", tint = ElectricCyan, modifier = Modifier.size(20.dp))
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Pick multiple videos directly from the Google Drive app (works with private files & zero setup), paste Drive links, or connect Drive API v3 for full folder browsing.",
                        color = TextSecondary,
                        fontSize = 12.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onPickFromDriveApp(false) },
                            colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF04131E)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pick Videos", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { onPickFromDriveApp(true) },
                            colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent, contentColor = Color(0xFF0F1028)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(vertical = 10.dp)
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pick & Shuffle", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Saved Drive Links Section
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Saved Drive Links", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                if (savedMediaItems.size > 1) {
                    TextButton(onClick = { onPlayQueue(savedMediaItems, 0, true) }) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = IndigoAccent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Shuffle All", color = IndigoAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                TextButton(onClick = { showAddLinkDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Link", color = ElectricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        if (savedLinks.isEmpty()) {
            item {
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
            items(savedLinks, key = { it.id }) { link ->
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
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
                        IconButton(onClick = {
                            driveStore.removeSavedLink(link.id)
                            savedLinks = driveStore.loadSavedLinks()
                        }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }

        // Drive REST API v3 Folder Browser
        item {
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
                            isLoadingMore -> "Loaded ${driveItems.size} items (${playableCount} videos${if (folderCount > 0) ", $folderCount folders" else ""}) • Loading more…"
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
                if (isConfigured && playableDriveMedia.isNotEmpty()) {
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
        }

        if (isConfigured && driveItems.size > 20) {
            item {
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
            item {
                OutlinedButton(
                    onClick = { showConfigDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Configure Google Drive API / Token", color = ElectricCyan, fontWeight = FontWeight.SemiBold)
                }
            }
        } else if (isLoading) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ElectricCyan)
                }
            }
        } else if (errorMsg != null) {
            item {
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
            item {
                Text(
                    text = if (searchQuery.isNotBlank()) "No files match \"$searchQuery\"." else "No videos or folders found in this Drive folder.",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        } else {
            items(filteredDriveItems, key = { it.id }) { item ->
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .tvFocusHighlight(RoundedCornerShape(12.dp))
                        .clickable {
                            if (item.isFolder) {
                                folderStack.add(item.id to item.name)
                                loadCurrentFolder()
                            } else {
                                val idx = playableIndexById["gdrive_${item.id}"] ?: 0
                                onPlayQueue(playableDriveMedia, idx, false)
                            }
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (item.isFolder) IndigoAccent.copy(alpha = 0.16f) else ElectricCyan.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when {
                                    item.isFolder -> Icons.Rounded.Folder
                                    item.mimeType.startsWith("audio/") -> Icons.Rounded.MusicNote
                                    else -> Icons.Rounded.Movie
                                },
                                contentDescription = null,
                                tint = if (item.isFolder) IndigoAccent else ElectricCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                text = if (item.isFolder) "Folder" else FormatUtils.formatSize(item.sizeBytes).ifBlank { FormatUtils.extractExtension(item.name) },
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
            if (isLoadingMore) {
                item(key = "drive_loading_more_footer") {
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
        var tokenInput by remember { mutableStateOf(accessToken) }
        var keyInput by remember { mutableStateOf(apiKey) }
        var folderInput by remember { mutableStateOf(rootFolderId) }
        AlertDialog(
            onDismissRequest = { showConfigDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Google Drive API Settings", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Use an OAuth Access Token for private files/folders, or a Google Drive API Key for public folders. Stored locally on your device only.",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("OAuth Access Token (private)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = { keyInput = it },
                        label = { Text("API Key (public folders)") },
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
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsedFolder = GoogleDriveClient.extractDriveId(folderInput) ?: folderInput.trim().ifBlank { "root" }
                        driveStore.accessToken = tokenInput
                        driveStore.apiKey = keyInput
                        driveStore.rootFolderId = parsedFolder
                        accessToken = driveStore.accessToken
                        apiKey = driveStore.apiKey
                        rootFolderId = driveStore.rootFolderId
                        folderStack.clear()
                        folderStack.add(rootFolderId to "Drive Root")
                        showConfigDialog = false
                        loadCurrentFolder()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF04131E))
                ) { Text("Connect", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showConfigDialog = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }
}
