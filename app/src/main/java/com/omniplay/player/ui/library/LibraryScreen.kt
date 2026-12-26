package com.omniplay.player.ui.library

import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omniplay.player.data.GoogleDriveStore
import com.omniplay.player.data.MediaScanner
import com.omniplay.player.data.NetworkServerStore
import com.omniplay.player.model.BrowserViewMode
import com.omniplay.player.model.CustomPlaylist
import com.omniplay.player.model.GridSize
import com.omniplay.player.model.HistoryEntry
import com.omniplay.player.model.MediaFolder
import com.omniplay.player.model.MediaItem
import com.omniplay.player.model.MediaKind
import com.omniplay.player.model.SortOption
import com.omniplay.player.playback.PlayerEngine
import com.omniplay.player.ui.theme.ElectricCyan
import com.omniplay.player.ui.theme.IndigoAccent
import com.omniplay.player.ui.theme.Obsidian
import com.omniplay.player.ui.theme.OutlineSubtle
import com.omniplay.player.ui.theme.SurfaceDark
import com.omniplay.player.ui.theme.SurfaceElevated
import com.omniplay.player.ui.theme.TextPrimary
import com.omniplay.player.ui.theme.TextSecondary
import com.omniplay.player.ui.theme.tvFocusHighlight
import com.omniplay.player.util.FormatUtils

private enum class MainTab(val label: String) {
    LIBRARY("Library"),
    PLAYLISTS("Playlists"),
    DRIVE("Drive"),
    NETWORK("Network")
}

private enum class LibraryFilter(val label: String) {
    VIDEOS("Videos"),
    FOLDERS("Folders"),
    AUDIO("Audio")
}

private val thumbnailCache = object : LruCache<String, Bitmap>(48) {}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    videos: List<MediaItem>,
    audioFiles: List<MediaItem>,
    history: List<HistoryEntry>,
    playlists: List<CustomPlaylist>,
    driveStore: GoogleDriveStore,
    serverStore: NetworkServerStore,
    hasMediaPermission: Boolean,
    isLoading: Boolean,
    onRequestPermission: () -> Unit,
    onRefresh: () -> Unit,
    onOpenFilePicker: (shuffle: Boolean) -> Unit,
    onPickFromDriveApp: (shuffle: Boolean) -> Unit,
    onOpenStreamUrl: (String) -> Unit,
    onPlayQueue: (List<MediaItem>, Int, Boolean) -> Unit,
    onPlayHistory: (HistoryEntry) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onAddToPlaylist: (String, MediaItem) -> Unit,
    onRemoveFromPlaylist: (String, String) -> Unit,
    onResumeCurrentPlayer: () -> Unit
) {
    val context = LocalContext.current
    val playbackState by PlayerEngine.state.collectAsState()

    var mainTab by remember { mutableStateOf(MainTab.LIBRARY) }
    var libFilter by remember { mutableStateOf(LibraryFilter.VIDEOS) }
    var openFolderName by remember { mutableStateOf<String?>(null) }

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
    var selectionMode by remember { mutableStateOf(false) }
    var selectedVideoIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var selectedFolderNames by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun updateViewMode(next: BrowserViewMode) {
        viewMode = next
        driveStore.browserViewModeName = next.name
    }

    fun updateGridSize(next: GridSize) {
        gridSize = next
        driveStore.browserGridSizeName = next.name
        if (viewMode != BrowserViewMode.GRID) updateViewMode(BrowserViewMode.GRID)
    }

    fun clearSelection() {
        selectionMode = false
        selectedVideoIds = emptySet()
        selectedFolderNames = emptySet()
    }

    var searchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sortOption by remember { mutableStateOf(SortOption.DATE_DESC) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showStreamDialog by remember { mutableStateOf(false) }
    var playlistTargetItem by remember { mutableStateOf<MediaItem?>(null) }

    val progressMap = remember(history) {
        history.associate { it.uriString to it.progressFraction }
    }

    val filteredVideos = remember(videos, searchQuery, sortOption) {
        videos
            .filter {
                searchQuery.isBlank() ||
                    it.title.contains(searchQuery, ignoreCase = true) ||
                    (it.folderName?.contains(searchQuery, ignoreCase = true) == true)
            }
            .let { list ->
                when (sortOption) {
                    SortOption.DATE_DESC -> list.sortedByDescending { it.dateModifiedSec }
                    SortOption.NAME_ASC -> list.sortedBy { it.title.lowercase() }
                    SortOption.DURATION_DESC -> list.sortedByDescending { it.durationMs }
                    SortOption.SIZE_DESC -> list.sortedByDescending { it.sizeBytes }
                }
            }
    }

    val folders = remember(filteredVideos) {
        filteredVideos
            .groupBy { it.folderName?.takeIf { f -> f.isNotBlank() } ?: "Device Storage" }
            .map { (name, items) -> MediaFolder(name, items) }
            .sortedByDescending { it.items.size }
    }

    val filteredAudio = remember(audioFiles, searchQuery, sortOption) {
        audioFiles
            .filter {
                searchQuery.isBlank() ||
                    it.title.contains(searchQuery, ignoreCase = true) ||
                    (it.artist?.contains(searchQuery, ignoreCase = true) == true)
            }
            .let { list ->
                when (sortOption) {
                    SortOption.DATE_DESC -> list.sortedByDescending { it.dateModifiedSec }
                    SortOption.NAME_ASC -> list.sortedBy { it.title.lowercase() }
                    SortOption.DURATION_DESC -> list.sortedByDescending { it.durationMs }
                    SortOption.SIZE_DESC -> list.sortedByDescending { it.sizeBytes }
                }
            }
    }

    Scaffold(
        containerColor = Obsidian,
        topBar = {
            if (searchActive) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = SurfaceDark),
                    title = {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search videos, audio, folders…", color = TextSecondary, fontSize = 14.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                cursorColor = ElectricCyan
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            searchActive = false
                            searchQuery = ""
                        }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close search", tint = TextPrimary)
                        }
                    }
                )
            } else {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Obsidian),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Brush.linearGradient(listOf(ElectricCyan, IndigoAccent))),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color(0xFF04131E), modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text("KMBS Video Player TV", color = TextPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                Text("v2.5.1 TV • EXO 4K + Audio Passthrough + VLC", color = ElectricCyan.copy(alpha = 0.85f), fontSize = 10.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    },
                    actions = {
                        if (mainTab == MainTab.LIBRARY) {
                            IconButton(onClick = { searchActive = true }) {
                                Icon(Icons.Rounded.Search, contentDescription = "Search", tint = TextPrimary)
                            }
                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort", tint = TextPrimary)
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                    containerColor = SurfaceElevated
                                ) {
                                    SortOption.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = option.label,
                                                    color = if (sortOption == option) ElectricCyan else TextPrimary,
                                                    fontWeight = if (sortOption == option) FontWeight.Bold else FontWeight.Normal
                                                )
                                            },
                                            onClick = {
                                                sortOption = option
                                                showSortMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = TextPrimary)
                        }
                    }
                )
            }
        },
        bottomBar = {
            Column {
                // Mini Now Playing bar when background playback is active
                val nowItem = playbackState.currentItem
                if (nowItem != null) {
                    Surface(
                        color = SurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onResumeCurrentPlayer)
                    ) {
                        Column {
                            MiniProgressBar(durationMs = playbackState.durationMs)
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(ElectricCyan.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (nowItem.kind == MediaKind.AUDIO) Icons.Rounded.MusicNote else Icons.Rounded.Movie,
                                        contentDescription = null,
                                        tint = ElectricCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(nowItem.title, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        buildString {
                                            append(if (playbackState.isPlaying) "Playing" else "Paused")
                                            if (playbackState.activeCastName != null) append(" • Casting")
                                            if (playbackState.shuffleEnabled) append(" • Shuffle")
                                        },
                                        color = ElectricCyan,
                                        fontSize = 10.sp
                                    )
                                }
                                IconButton(onClick = { PlayerEngine.togglePlayPause() }, modifier = Modifier.size(36.dp)) {
                                    Icon(
                                        imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = "Play/Pause",
                                        tint = TextPrimary
                                    )
                                }
                                if (playbackState.queue.size > 1) {
                                    IconButton(onClick = { PlayerEngine.playNext(context) }, modifier = Modifier.size(36.dp)) {
                                        Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = TextPrimary)
                                    }
                                }
                            }
                        }
                    }
                }

                NavigationBar(containerColor = SurfaceDark, tonalElevation = 0.dp) {
                    NavigationBarItem(
                        selected = mainTab == MainTab.LIBRARY,
                        onClick = { mainTab = MainTab.LIBRARY },
                        icon = { Icon(Icons.Rounded.VideoLibrary, contentDescription = null) },
                        label = { Text("Library", fontSize = 11.sp) },
                        colors = navColors()
                    )
                    NavigationBarItem(
                        selected = mainTab == MainTab.PLAYLISTS,
                        onClick = { mainTab = MainTab.PLAYLISTS },
                        icon = { Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, contentDescription = null) },
                        label = { Text("Playlists", fontSize = 11.sp) },
                        colors = navColors()
                    )
                    NavigationBarItem(
                        selected = mainTab == MainTab.DRIVE,
                        onClick = { mainTab = MainTab.DRIVE },
                        icon = { Icon(Icons.Rounded.Cloud, contentDescription = null) },
                        label = { Text("Drive", fontSize = 11.sp) },
                        colors = navColors()
                    )
                    NavigationBarItem(
                        selected = mainTab == MainTab.NETWORK,
                        onClick = { mainTab = MainTab.NETWORK },
                        icon = { Icon(Icons.Rounded.Wifi, contentDescription = null) },
                        label = { Text("Network", fontSize = 11.sp) },
                        colors = navColors()
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (mainTab) {
                MainTab.LIBRARY -> {
                    // Quick actions: Open Any File + Stream URL
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        QuickActionCard(
                            icon = Icons.Rounded.FolderOpen,
                            title = "Open Any File",
                            subtitle = "Multi-select supported",
                            accent = ElectricCyan,
                            onClick = { onOpenFilePicker(false) },
                            modifier = Modifier.weight(1f)
                        )
                        QuickActionCard(
                            icon = Icons.Rounded.Link,
                            title = "Stream URL",
                            subtitle = "HTTP, HLS, RTSP, Drive",
                            accent = IndigoAccent,
                            onClick = { showStreamDialog = true },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Filter chips: Videos / Folders / Audio + Shuffle button
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LibraryFilter.entries.forEach { filter ->
                            val count = when (filter) {
                                LibraryFilter.VIDEOS -> videos.size
                                LibraryFilter.FOLDERS -> folders.size
                                LibraryFilter.AUDIO -> audioFiles.size
                            }
                            FilterChip(
                                selected = libFilter == filter,
                                onClick = {
                                    libFilter = filter
                                    openFolderName = null
                                },
                                label = { Text("${filter.label} ($count)", fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                                    selectedLabelColor = ElectricCyan,
                                    containerColor = SurfaceDark,
                                    labelColor = TextSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = libFilter == filter,
                                    borderColor = OutlineSubtle,
                                    selectedBorderColor = ElectricCyan.copy(alpha = 0.45f)
                                )
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        val activeShuffleList = when (libFilter) {
                            LibraryFilter.AUDIO -> filteredAudio
                            LibraryFilter.FOLDERS -> openFolderName?.let { fname ->
                                folders.firstOrNull { it.name == fname }?.items
                            } ?: filteredVideos
                            LibraryFilter.VIDEOS -> filteredVideos
                        }
                        if (activeShuffleList.isNotEmpty() && !selectionMode) {
                            Surface(
                                color = IndigoAccent.copy(alpha = 0.18f),
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(34.dp)
                                    .tvFocusHighlight(CircleShape, IndigoAccent)
                                    .clip(CircleShape)
                                    .clickable { onPlayQueue(activeShuffleList, 0, true) }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle all", tint = IndigoAccent, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }

                    // Sync persisted layout prefs whenever returning to Library from Drive tab
                    LaunchedEffect(mainTab) {
                        viewMode = runCatching { BrowserViewMode.valueOf(driveStore.browserViewModeName) }
                            .getOrDefault(BrowserViewMode.LIST)
                        gridSize = runCatching { GridSize.valueOf(driveStore.browserGridSizeName) }
                            .getOrDefault(GridSize.MEDIUM)
                    }

                    // Shared Select + Resizable List/Grid Toolbar across Videos, Folders & Opened Folders
                    if (libFilter != LibraryFilter.AUDIO) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                        ) {
                            FilterChip(
                                selected = selectionMode,
                                onClick = { if (selectionMode) clearSelection() else selectionMode = true },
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

                        if (selectionMode) {
                            val selectedFolderMode = libFilter == LibraryFilter.FOLDERS && openFolderName == null
                            val selectedCount = if (selectedFolderMode) selectedFolderNames.size else selectedVideoIds.size
                            val currentVideosScope = if (libFilter == LibraryFilter.FOLDERS) {
                                openFolderName?.let { fn -> folders.firstOrNull { it.name == fn }?.items }.orEmpty()
                            } else filteredVideos

                            Surface(
                                color = SurfaceElevated,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .border(1.dp, ElectricCyan.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "$selectedCount selected",
                                        color = ElectricCyan,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(top = 8.dp, end = 4.dp)
                                    )
                                    TextButton(
                                        onClick = {
                                            if (selectedFolderMode) {
                                                selectedFolderNames = folders.map { it.name }.toSet()
                                            } else {
                                                selectedVideoIds = currentVideosScope.map { it.id }.toSet()
                                            }
                                        },
                                        modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                                    ) { Text("Select All", color = TextPrimary, fontSize = 12.sp) }
                                    TextButton(
                                        onClick = {
                                            selectedVideoIds = emptySet()
                                            selectedFolderNames = emptySet()
                                        },
                                        modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                                    ) { Text("Clear", color = TextSecondary, fontSize = 12.sp) }
                                    Button(
                                        onClick = {
                                            val queue = if (selectedFolderMode) {
                                                folders.filter { it.name in selectedFolderNames }.flatMap { it.items }
                                            } else {
                                                currentVideosScope.filter { it.id in selectedVideoIds }
                                            }
                                            clearSelection()
                                            if (queue.isNotEmpty()) onPlayQueue(queue, 0, false)
                                        },
                                        enabled = selectedCount > 0,
                                        colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF04131E)),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp), Color.White)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Play", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                    Button(
                                        onClick = {
                                            val queue = if (selectedFolderMode) {
                                                folders.filter { it.name in selectedFolderNames }.flatMap { it.items }
                                            } else {
                                                currentVideosScope.filter { it.id in selectedVideoIds }
                                            }
                                            clearSelection()
                                            if (queue.isNotEmpty()) onPlayQueue(queue, 0, true)
                                        },
                                        enabled = selectedCount > 0,
                                        colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent, contentColor = Color(0xFF0F1028)),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp), Color.White)
                                    ) {
                                        Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Shuffle", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    if (!hasMediaPermission) {
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                                .border(1.dp, ElectricCyan.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Allow Media Access", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text("Automatically scan videos, folders & audio on your phone.", color = TextSecondary, fontSize = 12.sp)
                                }
                                Spacer(Modifier.width(12.dp))
                                Button(
                                    onClick = onRequestPermission,
                                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF04131E)),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text("Allow", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }
                        }
                    }

                    if (isLoading) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = ElectricCyan)
                        }
                    } else {
                        val activeGridCols = if (viewMode == BrowserViewMode.GRID) {
                            GridCells.Adaptive(minSize = gridSize.minCardWidthDp.dp)
                        } else {
                            GridCells.Fixed(1)
                        }

                        when (libFilter) {
                            LibraryFilter.VIDEOS -> {
                                val continueItems = history.filter { it.kind != MediaKind.AUDIO && it.progressFraction in 0.02f..0.95f }.take(8)
                                if (filteredVideos.isEmpty() && continueItems.isEmpty()) {
                                    EmptyStateView(
                                        icon = Icons.Rounded.Movie,
                                        title = if (searchQuery.isBlank()) "No videos indexed yet" else "No matching videos",
                                        message = "Tap 'Open Any File' to play MKV, AVI, MP4, MOV, FLV, WMV, TS, WebM, VOB, or RMVB files directly, or grant media access."
                                    )
                                } else {
                                    LazyVerticalGrid(
                                        columns = activeGridCols,
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        if (continueItems.isNotEmpty() && searchQuery.isBlank()) {
                                            item(span = { GridItemSpan(maxLineSpan) }) {
                                                Column {
                                                    Text("Continue Watching", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
                                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                                                        items(continueItems, key = { it.uriString }) { entry ->
                                                            ContinueCard(entry = entry, onClick = { onPlayHistory(entry) })
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        item(span = { GridItemSpan(maxLineSpan) }) {
                                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                Text("All Videos (${filteredVideos.size})", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                                                if (filteredVideos.size > 1 && !selectionMode) {
                                                    TextButton(
                                                        onClick = { onPlayQueue(filteredVideos, 0, true) },
                                                        modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp), IndigoAccent)
                                                    ) {
                                                        Icon(Icons.Rounded.Shuffle, contentDescription = null, tint = IndigoAccent, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Shuffle All", color = IndigoAccent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                                    }
                                                }
                                            }
                                        }
                                        gridItemsIndexed(filteredVideos, key = { _, it -> it.id }) { idx, item ->
                                            val isSelected = item.id in selectedVideoIds
                                            val onCardClick = {
                                                if (selectionMode) {
                                                    selectedVideoIds = if (isSelected) selectedVideoIds - item.id else selectedVideoIds + item.id
                                                } else {
                                                    onPlayQueue(filteredVideos, idx, false)
                                                }
                                            }
                                            if (viewMode == BrowserViewMode.GRID) {
                                                VideoGridCard(
                                                    item = item,
                                                    progress = progressMap[item.uriString] ?: 0f,
                                                    gridSize = gridSize,
                                                    selectionMode = selectionMode,
                                                    isSelected = isSelected,
                                                    onClick = onCardClick
                                                )
                                            } else {
                                                VideoListCard(
                                                    item = item,
                                                    progress = progressMap[item.uriString] ?: 0f,
                                                    selectionMode = selectionMode,
                                                    isSelected = isSelected,
                                                    onClick = onCardClick,
                                                    onAddToPlaylist = { playlistTargetItem = item }
                                                )
                                            }
                                        }
                                        item(span = { GridItemSpan(maxLineSpan) }) { SupportedFormatsFooter() }
                                    }
                                }
                            }

                            LibraryFilter.FOLDERS -> {
                                val openedFolder = openFolderName?.let { name -> folders.firstOrNull { it.name == name } }
                                if (openedFolder != null) {
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .background(SurfaceDark)
                                                .padding(horizontal = 8.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            IconButton(
                                                onClick = { openFolderName = null; clearSelection() },
                                                modifier = Modifier.tvFocusHighlight(CircleShape)
                                            ) {
                                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(openedFolder.name, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text("${openedFolder.items.size} videos • ${FormatUtils.formatSize(openedFolder.totalSizeBytes)}", color = ElectricCyan, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                            }
                                            IconButton(
                                                onClick = { onPlayQueue(openedFolder.items, 0, true) },
                                                modifier = Modifier.tvFocusHighlight(CircleShape, IndigoAccent)
                                            ) {
                                                Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle folder", tint = IndigoAccent)
                                            }
                                            IconButton(
                                                onClick = { onPlayQueue(openedFolder.items, 0, false) },
                                                modifier = Modifier.tvFocusHighlight(CircleShape)
                                            ) {
                                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Play folder", tint = ElectricCyan)
                                            }
                                        }
                                        LazyVerticalGrid(
                                            columns = activeGridCols,
                                            contentPadding = PaddingValues(16.dp),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            gridItemsIndexed(openedFolder.items, key = { _, it -> it.id }) { idx, item ->
                                                val isSelected = item.id in selectedVideoIds
                                                val onCardClick = {
                                                    if (selectionMode) {
                                                        selectedVideoIds = if (isSelected) selectedVideoIds - item.id else selectedVideoIds + item.id
                                                    } else {
                                                        onPlayQueue(openedFolder.items, idx, false)
                                                    }
                                                }
                                                if (viewMode == BrowserViewMode.GRID) {
                                                    VideoGridCard(
                                                        item = item,
                                                        progress = progressMap[item.uriString] ?: 0f,
                                                        gridSize = gridSize,
                                                        selectionMode = selectionMode,
                                                        isSelected = isSelected,
                                                        onClick = onCardClick
                                                    )
                                                } else {
                                                    VideoListCard(
                                                        item = item,
                                                        progress = progressMap[item.uriString] ?: 0f,
                                                        selectionMode = selectionMode,
                                                        isSelected = isSelected,
                                                        onClick = onCardClick,
                                                        onAddToPlaylist = { playlistTargetItem = item }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else if (folders.isEmpty()) {
                                    EmptyStateView(
                                        icon = Icons.Rounded.Folder,
                                        title = "No folders found",
                                        message = "Grant media access to browse your videos neatly grouped by folder."
                                    )
                                } else {
                                    LazyVerticalGrid(
                                        columns = activeGridCols,
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        gridItems(folders, key = { it.name }) { folder ->
                                            val isSelected = folder.name in selectedFolderNames
                                            val onCardClick = {
                                                if (selectionMode) {
                                                    selectedFolderNames = if (isSelected) selectedFolderNames - folder.name else selectedFolderNames + folder.name
                                                } else {
                                                    clearSelection()
                                                    openFolderName = folder.name
                                                }
                                            }
                                            if (viewMode == BrowserViewMode.GRID) {
                                                FolderGridCard(
                                                    folder = folder,
                                                    gridSize = gridSize,
                                                    selectionMode = selectionMode,
                                                    isSelected = isSelected,
                                                    onClick = onCardClick
                                                )
                                            } else {
                                                Surface(
                                                    color = if (isSelected) ElectricCyan.copy(alpha = 0.14f) else SurfaceDark,
                                                    shape = RoundedCornerShape(14.dp),
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .then(if (isSelected) Modifier.border(1.5.dp, ElectricCyan, RoundedCornerShape(14.dp)) else Modifier)
                                                        .tvFocusHighlight(RoundedCornerShape(14.dp))
                                                        .clip(RoundedCornerShape(14.dp))
                                                        .clickable(onClick = onCardClick)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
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
                                                                .size(46.dp)
                                                                .clip(RoundedCornerShape(12.dp))
                                                                .background(ElectricCyan.copy(alpha = 0.14f)),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Icon(Icons.Rounded.Folder, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(26.dp))
                                                        }
                                                        Spacer(Modifier.width(12.dp))
                                                        Column(modifier = Modifier.weight(1f)) {
                                                            Text(folder.name, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                            val meta = buildList {
                                                                add("${folder.items.size} video${if (folder.items.size == 1) "" else "s"}")
                                                                if (folder.totalDurationMs > 0L) add(FormatUtils.formatDuration(folder.totalDurationMs))
                                                                FormatUtils.formatSize(folder.totalSizeBytes).takeIf { it.isNotBlank() }?.let { add(it) }
                                                            }.joinToString(" • ")
                                                            Text(meta, color = TextSecondary, fontSize = 11.sp)
                                                        }
                                                        if (!selectionMode) {
                                                            IconButton(
                                                                onClick = { onPlayQueue(folder.items, 0, true) },
                                                                modifier = Modifier.tvFocusHighlight(CircleShape, IndigoAccent)
                                                            ) {
                                                                Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle folder", tint = IndigoAccent, modifier = Modifier.size(20.dp))
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            LibraryFilter.AUDIO -> {
                                if (filteredAudio.isEmpty()) {
                                    EmptyStateView(
                                        icon = Icons.Rounded.MusicNote,
                                        title = if (searchQuery.isBlank()) "No audio files indexed yet" else "No matching audio",
                                        message = "Tap 'Open Any File' to play MP3, FLAC, AC3, DTS, Opus, OGG, WAV, AAC, M4A, WMA, or APE files."
                                    )
                                } else {
                                    LazyColumn(
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        itemsIndexed(filteredAudio, key = { _, it -> it.id }) { idx, item ->
                                            AudioListCard(
                                                item = item,
                                                onClick = { onPlayQueue(filteredAudio, idx, false) },
                                                onAddToPlaylist = { playlistTargetItem = item }
                                            )
                                        }
                                        item { SupportedFormatsFooter() }
                                    }
                                }
                            }
                        }
                    }
                }

                MainTab.PLAYLISTS -> PlaylistsTab(
                    playlists = playlists,
                    history = history,
                    onCreatePlaylist = onCreatePlaylist,
                    onDeletePlaylist = onDeletePlaylist,
                    onRemoveFromPlaylist = onRemoveFromPlaylist,
                    onPlayQueue = onPlayQueue,
                    onPlayHistory = onPlayHistory,
                    onRemoveHistory = onRemoveHistory,
                    onClearHistory = onClearHistory
                )

                MainTab.DRIVE -> DriveTab(
                    driveStore = driveStore,
                    onPickFromDriveApp = onPickFromDriveApp,
                    onPlayQueue = onPlayQueue
                )

                MainTab.NETWORK -> NetworkTab(
                    serverStore = serverStore,
                    onPlayQueue = onPlayQueue
                )
            }
        }
    }

    // Stream URL dialog
    if (showStreamDialog) {
        var urlText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showStreamDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Open Network Stream", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("HTTP, HTTPS, HLS (.m3u8), DASH (.mpd), RTSP, RTMP, SMB, or Google Drive share URL.", color = TextSecondary, fontSize = 12.sp)
                    OutlinedTextField(
                        value = urlText,
                        onValueChange = { urlText = it },
                        placeholder = { Text("https://example.com/video.m3u8", color = TextSecondary) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ElectricCyan,
                            unfocusedBorderColor = OutlineSubtle,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            cursorColor = ElectricCyan
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = urlText.trim()
                        if (trimmed.isNotEmpty()) {
                            showStreamDialog = false
                            onOpenStreamUrl(trimmed)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF04131E))
                ) { Text("Play", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showStreamDialog = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }

    // Add to Playlist bottom sheet
    val itemForPlaylist = playlistTargetItem
    if (itemForPlaylist != null) {
        ModalBottomSheet(
            onDismissRequest = { playlistTargetItem = null },
            containerColor = SurfaceDark
        ) {
            Text(
                text = "Add to Playlist",
                color = TextPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
            )
            Text(
                text = itemForPlaylist.title,
                color = TextSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )
            HorizontalDivider(color = OutlineSubtle, modifier = Modifier.padding(top = 6.dp))
            if (playlists.isEmpty()) {
                Text(
                    text = "No playlists yet. Create one in the Playlists tab first!",
                    color = TextSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(20.dp)
                )
            } else {
                LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                    items(playlists, key = { it.id }) { pl ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onAddToPlaylist(pl.id, itemForPlaylist)
                                    Toast.makeText(context, "Added to ${pl.name}", Toast.LENGTH_SHORT).show()
                                    playlistTargetItem = null
                                }
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = null, tint = ElectricCyan)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pl.name, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                Text("${pl.items.size} items", color = TextSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun navColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = ElectricCyan,
    selectedTextColor = ElectricCyan,
    indicatorColor = ElectricCyan.copy(alpha = 0.14f),
    unselectedIconColor = TextSecondary,
    unselectedTextColor = TextSecondary
)

@Composable
private fun QuickActionCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .tvFocusHighlight(RoundedCornerShape(14.dp), accent)
            .border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(subtitle, color = TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun VideoListCard(
    item: MediaItem,
    progress: Float,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    val context = LocalContext.current
    var thumb by remember(item.uriString) { mutableStateOf(thumbnailCache.get(item.uriString)) }

    LaunchedEffect(item.uriString) {
        if (thumb == null) {
            val loaded = MediaScanner.loadVideoThumbnail(context, Uri.parse(item.uriString))
            if (loaded != null) {
                thumbnailCache.put(item.uriString, loaded)
                thumb = loaded
            }
        }
    }

    Surface(
        color = if (isSelected) ElectricCyan.copy(alpha = 0.14f) else SurfaceDark,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isSelected) Modifier.border(1.5.dp, ElectricCyan, RoundedCornerShape(14.dp)) else Modifier)
            .tvFocusHighlight(RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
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
                    .width(108.dp)
                    .height(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Rounded.Movie, contentDescription = null, tint = TextSecondary.copy(alpha = 0.6f), modifier = Modifier.size(26.dp))
                }
                if (item.durationMs > 0L) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(FormatUtils.formatDuration(item.durationMs), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (progress > 0.02f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = ElectricCyan,
                        trackColor = Color.Black.copy(alpha = 0.45f),
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp)
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(item.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(5.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    FormatPill(text = item.formatBadge, color = ElectricCyan)
                    item.resolutionLabel?.let { FormatPill(text = it, color = IndigoAccent) }
                    val size = FormatUtils.formatSize(item.sizeBytes)
                    if (size.isNotBlank()) Text(size, color = TextSecondary, fontSize = 10.sp)
                }
                if (!item.folderName.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(item.folderName, color = TextSecondary.copy(alpha = 0.8f), fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!selectionMode) {
                IconButton(onClick = onAddToPlaylist, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = "Add to playlist", tint = TextSecondary, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun VideoGridCard(
    item: MediaItem,
    progress: Float,
    gridSize: GridSize,
    selectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var thumb by remember(item.uriString) { mutableStateOf(thumbnailCache.get(item.uriString)) }

    LaunchedEffect(item.uriString) {
        if (thumb == null) {
            val loaded = MediaScanner.loadVideoThumbnail(context, Uri.parse(item.uriString))
            if (loaded != null) {
                thumbnailCache.put(item.uriString, loaded)
                thumb = loaded
            }
        }
    }

    val shape = RoundedCornerShape(14.dp)
    Surface(
        color = if (isSelected) ElectricCyan.copy(alpha = 0.14f) else SurfaceDark,
        shape = shape,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isSelected) Modifier.border(2.dp, ElectricCyan, shape) else Modifier)
            .tvFocusHighlight(shape)
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(SurfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb!!.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = ElectricCyan.copy(alpha = 0.7f),
                        modifier = Modifier.size(
                            when (gridSize) {
                                GridSize.SMALL -> 32.dp
                                GridSize.MEDIUM -> 44.dp
                                GridSize.LARGE -> 58.dp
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
                if (item.durationMs > 0L) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color.Black.copy(alpha = 0.78f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(FormatUtils.formatDuration(item.durationMs), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (progress > 0.02f) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = ElectricCyan,
                        trackColor = Color.Black.copy(alpha = 0.45f),
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp)
                    )
                }
            }
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                    text = item.title,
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
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                    FormatPill(text = item.formatBadge, color = ElectricCyan)
                    item.resolutionLabel?.let { FormatPill(text = it, color = IndigoAccent) }
                }
            }
        }
    }
}

@Composable
private fun FolderGridCard(
    folder: MediaFolder,
    gridSize: GridSize,
    selectionMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Surface(
        color = if (isSelected) ElectricCyan.copy(alpha = 0.14f) else SurfaceDark,
        shape = shape,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (isSelected) Modifier.border(2.dp, ElectricCyan, shape) else Modifier)
            .tvFocusHighlight(shape)
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .background(ElectricCyan.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(
                        when (gridSize) {
                            GridSize.SMALL -> 38.dp
                            GridSize.MEDIUM -> 52.dp
                            GridSize.LARGE -> 68.dp
                        }
                    )
                )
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
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text("${folder.items.size} videos", color = ElectricCyan, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                Text(
                    text = folder.name,
                    color = TextPrimary,
                    fontSize = when (gridSize) {
                        GridSize.SMALL -> 11.sp
                        GridSize.MEDIUM -> 12.sp
                        GridSize.LARGE -> 13.sp
                    },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sizeLabel = FormatUtils.formatSize(folder.totalSizeBytes)
                if (sizeLabel.isNotBlank()) {
                    Text(sizeLabel, color = TextSecondary, fontSize = 10.sp)
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(entry: HistoryEntry, onClick: () -> Unit) {
    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .width(172.dp)
            .tvFocusHighlight(RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(26.dp).clip(CircleShape).background(ElectricCyan.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(8.dp))
                FormatPill(text = entry.extension.ifBlank { entry.kind.name }, color = ElectricCyan)
            }
            Spacer(Modifier.height(8.dp))
            Text(entry.title, color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text("${FormatUtils.formatDuration(entry.positionMs)} / ${FormatUtils.formatDuration(entry.durationMs)}", color = TextSecondary, fontSize = 10.sp)
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(
                progress = { entry.progressFraction },
                color = ElectricCyan,
                trackColor = SurfaceElevated,
                modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
            )
        }
    }
}

@Composable
private fun AudioListCard(
    item: MediaItem,
    onClick: () -> Unit,
    onAddToPlaylist: () -> Unit
) {
    Surface(
        color = SurfaceDark,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusHighlight(RoundedCornerShape(12.dp))
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(listOf(IndigoAccent.copy(alpha = 0.28f), ElectricCyan.copy(alpha = 0.18f)))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(item.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    FormatPill(text = item.formatBadge, color = IndigoAccent)
                    val meta = buildList {
                        item.artist?.let { add(it) }
                        if (item.durationMs > 0L) add(FormatUtils.formatDuration(item.durationMs))
                        FormatUtils.formatSize(item.sizeBytes).takeIf { it.isNotBlank() }?.let { add(it) }
                    }.joinToString(" • ")
                    Text(meta, color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            IconButton(onClick = onAddToPlaylist, modifier = Modifier.size(34.dp)) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = "Add to playlist", tint = TextSecondary, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun MiniProgressBar(durationMs: Long) {
    val posMs by PlayerEngine.positionMs.collectAsState()
    LinearProgressIndicator(
        progress = {
            if (durationMs > 0L) {
                (posMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
            } else 0f
        },
        color = ElectricCyan,
        trackColor = OutlineSubtle,
        modifier = Modifier.fillMaxWidth().height(2.dp)
    )
}

@Composable
private fun FormatPill(text: String, color: Color) {
    Surface(color = color.copy(alpha = 0.14f), shape = RoundedCornerShape(5.dp)) {
        Text(
            text = text,
            color = color,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun SupportedFormatsFooter() {
    Surface(
        color = SurfaceDark.copy(alpha = 0.65f),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text("Dual Engine: Media3 ExoPlayer 4K + LibVLC Fallback", color = ElectricCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("Video: MKV, MP4, AVI, MOV, WMV, FLV, WebM, TS, M2TS, VOB, RMVB, DivX, 3GP, OGV, HEVC/H.265, H.264, AV1, VP9", color = TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(2.dp))
            Text("Audio: MP3, FLAC, AAC, AC3, E-AC3, DTS, TrueHD, Opus, OGG, WAV, M4A, WMA, APE  •  Subs: SRT, ASS, SSA, VTT, SUB", color = TextSecondary, fontSize = 11.sp)
        }
    }
}

@Composable
private fun EmptyStateView(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    message: String
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.size(72.dp).clip(CircleShape).background(SurfaceDark), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(message, color = TextSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}
