package com.omniplay.player.ui.library

import android.content.Context
import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.omniplay.player.data.NetworkBrowser
import com.omniplay.player.data.NetworkServerStore
import com.omniplay.player.data.RemoteEntry
import com.omniplay.player.data.WebDavClient
import com.omniplay.player.model.BrowserViewMode
import com.omniplay.player.model.GridSize
import com.omniplay.player.model.MediaItem
import com.omniplay.player.model.NetworkServer
import com.omniplay.player.playback.PlayerEngine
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
import kotlinx.coroutines.launch
import org.videolan.libvlc.MediaDiscoverer
import org.videolan.libvlc.interfaces.IMedia
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NetworkTab(
    serverStore: NetworkServerStore,
    onPlayQueue: (List<MediaItem>, Int, Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playbackState by PlayerEngine.state.collectAsState()

    var servers by remember { mutableStateOf(serverStore.loadServers()) }
    var showAddServerDialog by remember { mutableStateOf(false) }

    val discoveredLan = remember { mutableStateListOf<RemoteEntry>() }
    var browsingStack by remember { mutableStateOf<List<RemoteEntry>>(emptyList()) }
    var activeWebDavServer by remember { mutableStateOf<NetworkServer?>(null) }
    var browsedEntries by remember { mutableStateOf<List<RemoteEntry>>(emptyList()) }
    var isBrowsing by remember { mutableStateOf(false) }
    var browseError by remember { mutableStateOf<String?>(null) }

    // Live DLNA/UPnP/mDNS/SMB LAN discovery + Chromecast discovery via libVLC (off main thread)
    DisposableEffect(Unit) {
        val discoverers = mutableListOf<MediaDiscoverer>()
        val job = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val libVlc = PlayerEngine.ensureInitialized(context)
            PlayerEngine.startCastDiscovery(context)
            val descs = runCatching { MediaDiscoverer.list(libVlc, MediaDiscoverer.Description.Category.Lan) }.getOrNull()
            if (descs != null) {
                for (desc in descs) {
                    val md = MediaDiscoverer(libVlc, desc.name)
                    runCatching {
                        val ml = md.mediaList
                        ml?.setEventListener({
                            val found = mutableListOf<RemoteEntry>()
                            for (i in 0 until ml.count) {
                                val m = ml.getMediaAt(i) ?: continue
                                val uriStr = m.uri?.toString()
                                val title = m.getMeta(IMedia.Meta.Title)?.takeIf { it.isNotBlank() } ?: desc.longName
                                m.release()
                                if (!uriStr.isNullOrBlank()) {
                                    found.add(RemoteEntry(title = title, uriString = uriStr, isDirectory = true))
                                }
                            }
                            if (found.isNotEmpty()) {
                                discoveredLan.clear()
                                discoveredLan.addAll(found.distinctBy { it.uriString })
                            }
                        }, android.os.Handler(android.os.Looper.getMainLooper()))
                        md.start()
                        synchronized(discoverers) { discoverers.add(md) }
                    }
                }
            }
        }

        onDispose {
            job.cancel()
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val toStop = synchronized(discoverers) { discoverers.toList().also { discoverers.clear() } }
                toStop.forEach { d ->
                    runCatching { d.stop() }
                    runCatching { d.release() }
                }
            }
            PlayerEngine.stopCastDiscovery()
        }
    }

    fun openRemoteDir(
        entry: RemoteEntry,
        pushStack: Boolean = true,
        webDavServer: NetworkServer? = activeWebDavServer
    ) {
        scope.launch {
            isBrowsing = true
            browseError = null
            activeWebDavServer = webDavServer
            if (pushStack) browsingStack = browsingStack + entry
            if (webDavServer != null) {
                WebDavClient.listDirectory(entry.uriString, webDavServer.username, webDavServer.password)
                    .onSuccess { list -> browsedEntries = list }
                    .onFailure { err ->
                        browsedEntries = emptyList()
                        browseError = err.message ?: "Could not open WebDAV cloud folder"
                    }
            } else {
                val libVlc = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    PlayerEngine.ensureInitialized(context)
                }
                NetworkBrowser.listDirectory(libVlc, entry.uriString, entry.vlcOptions)
                    .onSuccess { list -> browsedEntries = list }
                    .onFailure { err ->
                        browsedEntries = emptyList()
                        browseError = err.message ?: "Could not open remote directory"
                    }
            }
            isBrowsing = false
        }
    }

    val playableRemote = remember(browsedEntries) {
        browsedEntries.filterNot { it.isDirectory }.map { it.toMediaItem("NET") }
    }
    val layoutPrefs = remember(context) { context.getSharedPreferences("omniplay_gdrive", Context.MODE_PRIVATE) }
    var viewMode by remember {
        mutableStateOf(
            runCatching { BrowserViewMode.valueOf(layoutPrefs.getString("browser_view_mode", "LIST") ?: "LIST") }
                .getOrDefault(BrowserViewMode.LIST)
        )
    }
    var gridSize by remember {
        mutableStateOf(
            runCatching { GridSize.valueOf(layoutPrefs.getString("browser_grid_size", "MEDIUM") ?: "MEDIUM") }
                .getOrDefault(GridSize.MEDIUM)
        )
    }
    fun updateViewMode(next: BrowserViewMode) {
        viewMode = next
        layoutPrefs.edit().putString("browser_view_mode", next.name).apply()
    }
    fun updateGridSize(next: GridSize) {
        gridSize = next
        layoutPrefs.edit().putString("browser_grid_size", next.name).apply()
        if (viewMode != BrowserViewMode.GRID) updateViewMode(BrowserViewMode.GRID)
    }

    if (browsingStack.isNotEmpty()) {
        val current = browsingStack.last()
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SurfaceDark)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        val popped = browsingStack.dropLast(1)
                        browsingStack = popped
                        if (popped.isNotEmpty()) openRemoteDir(popped.last(), pushStack = false)
                        else activeWebDavServer = null
                    },
                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(20.dp))
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(current.title, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${browsedEntries.size} items • ${current.uriString}", color = ElectricCyan, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (playableRemote.isNotEmpty()) {
                    IconButton(
                        onClick = { onPlayQueue(playableRemote, 0, true) },
                        modifier = Modifier.tvFocusHighlight(RoundedCornerShape(20.dp), IndigoAccent)
                    ) {
                        Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", tint = IndigoAccent)
                    }
                    IconButton(
                        onClick = { onPlayQueue(playableRemote, 0, false) },
                        modifier = Modifier.tvFocusHighlight(RoundedCornerShape(20.dp))
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play all", tint = ElectricCyan)
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                FilterChip(
                    selected = viewMode == BrowserViewMode.LIST,
                    onClick = { updateViewMode(BrowserViewMode.LIST) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ViewList, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("List", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricCyan.copy(alpha = 0.2f), selectedLabelColor = ElectricCyan, selectedLeadingIconColor = ElectricCyan),
                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                )
                FilterChip(
                    selected = viewMode == BrowserViewMode.GRID,
                    onClick = { updateViewMode(BrowserViewMode.GRID) },
                    leadingIcon = { Icon(Icons.Rounded.GridView, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = { Text("Grid", fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ElectricCyan.copy(alpha = 0.2f), selectedLabelColor = ElectricCyan, selectedLeadingIconColor = ElectricCyan),
                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                )
                if (viewMode == BrowserViewMode.GRID) {
                    GridSize.entries.forEach { sz ->
                        FilterChip(
                            selected = gridSize == sz,
                            onClick = { updateGridSize(sz) },
                            label = { Text(sz.label, fontSize = 11.sp, fontWeight = if (gridSize == sz) FontWeight.Bold else FontWeight.Normal) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = IndigoAccent.copy(alpha = 0.24f), selectedLabelColor = IndigoAccent),
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp), IndigoAccent)
                        )
                    }
                }
            }
            if (isBrowsing) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = ElectricCyan)
                }
            } else if (browseError != null) {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(browseError ?: "", color = ErrorCoral, fontSize = 13.sp)
                }
            } else if (browsedEntries.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text("No files or folders found at this location.", color = TextSecondary, fontSize = 13.sp)
                }
            } else {
                val cols = if (viewMode == BrowserViewMode.GRID) GridCells.Adaptive(minSize = gridSize.minCardWidthDp.dp) else GridCells.Fixed(1)
                LazyVerticalGrid(
                    columns = cols,
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    gridItems(browsedEntries, key = { it.uriString }) { entry ->
                        val onEntryClick = {
                            if (entry.isDirectory) openRemoteDir(entry)
                            else {
                                val idx = playableRemote.indexOfFirst { it.uriString == entry.uriString }.coerceAtLeast(0)
                                onPlayQueue(playableRemote, idx, false)
                            }
                        }
                        if (viewMode == BrowserViewMode.GRID) {
                            val shape = RoundedCornerShape(14.dp)
                            Surface(
                                color = SurfaceDark,
                                shape = shape,
                                modifier = Modifier.fillMaxWidth().tvFocusHighlight(shape).clip(shape).clickable(onClick = onEntryClick)
                            ) {
                                Column {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(16f / 9f)
                                            .background(if (entry.isDirectory) IndigoAccent.copy(alpha = 0.14f) else SurfaceElevated),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Movie,
                                            contentDescription = null,
                                            tint = if (entry.isDirectory) IndigoAccent else ElectricCyan,
                                            modifier = Modifier.size(when (gridSize) { GridSize.SMALL -> 32.dp; GridSize.MEDIUM -> 46.dp; GridSize.LARGE -> 60.dp })
                                        )
                                    }
                                    Text(
                                        text = entry.title,
                                        color = TextPrimary,
                                        fontSize = when (gridSize) { GridSize.SMALL -> 11.sp; GridSize.MEDIUM -> 12.sp; GridSize.LARGE -> 13.sp },
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        } else {
                            Surface(
                                color = SurfaceDark,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().tvFocusHighlight(RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).clickable(onClick = onEntryClick)
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Movie,
                                        contentDescription = null,
                                        tint = if (entry.isDirectory) IndigoAccent else ElectricCyan,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(entry.title, color = TextPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    } else {
        LazyColumn(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // Cast / Chromecast Card
            item {
                Surface(
                    color = SurfaceDark,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, IndigoAccent.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Cast, contentDescription = null, tint = IndigoAccent, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Cast to TV / Chromecast", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                runCatching { context.startActivity(Intent(Settings.ACTION_CAST_SETTINGS)) }
                            }) {
                                Text("System Cast", color = ElectricCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        if (playbackState.castDevices.isEmpty()) {
                            Text(
                                "Scanning Wi-Fi for Chromecast / renderer devices… You can also tap 'System Cast' for Miracast / Smart TV screen mirroring.",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        } else {
                            playbackState.castDevices.forEach { device ->
                                val active = playbackState.activeCastName == device
                                Surface(
                                    color = if (active) SuccessMint.copy(alpha = 0.16f) else SurfaceElevated,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp)
                                        .clickable { PlayerEngine.connectCastDevice(if (active) null else device) }
                                ) {
                                    Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.Cast, contentDescription = null, tint = if (active) SuccessMint else TextPrimary, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Text(device, color = TextPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f))
                                        Text(if (active) "Connected" else "Connect", color = if (active) SuccessMint else ElectricCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Saved SMB / FTP / SFTP / HTTP / NFS Servers
            item {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Saved Network Shares", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = { showAddServerDialog = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Server", color = ElectricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (servers.isEmpty()) {
                item {
                    Surface(color = SurfaceDark.copy(alpha = 0.7f), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(
                            "Add SMB (Windows/NAS share), FTP, SFTP, NFS, or HTTP directory servers to browse and stream your videos over Wi-Fi.",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            } else {
                items(servers, key = { it.id }) { server ->
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                openRemoteDir(
                                    entry = RemoteEntry(
                                        title = server.name,
                                        uriString = if (server.isWebDav) WebDavClient.toHttpUrl(server) else server.toUriString(),
                                        isDirectory = true,
                                        vlcOptions = server.toVlcOptions()
                                    ),
                                    pushStack = true,
                                    webDavServer = if (server.isWebDav) server else null
                                )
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
                                Icon(Icons.Rounded.Dns, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(server.name, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(server.toUriString(), color = TextSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = {
                                serverStore.removeServer(server.id)
                                servers = serverStore.loadServers()
                            }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            // Discovered LAN / DLNA / UPnP Devices
            item {
                Spacer(Modifier.height(4.dp))
                HorizontalDivider(color = OutlineSubtle)
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Discovered DLNA / UPnP / LAN", color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = { PlayerEngine.startCastDiscovery(context) }, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Rescan", tint = ElectricCyan, modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (discoveredLan.isEmpty()) {
                item {
                    Text(
                        "No DLNA/UPnP servers discovered yet on this Wi-Fi network. Make sure your phone and media server share the same network.",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
            } else {
                items(discoveredLan, key = { it.uriString }) { entry ->
                    Surface(
                        color = SurfaceDark,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { openRemoteDir(entry) }
                    ) {
                        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Dns, contentDescription = null, tint = IndigoAccent, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text(entry.uriString, color = TextSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddServerDialog) {
        val protocols = listOf("webdavs", "webdav", "smb", "ftp", "sftp", "http", "https", "nfs")
        var name by remember { mutableStateOf("") }
        var protocol by remember { mutableStateOf("webdavs") }
        var host by remember { mutableStateOf("") }
        var path by remember { mutableStateOf("") }
        var username by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAddServerDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Add Cloud Drive / Network Share", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Connect Nextcloud, OwnCloud, Koofr, pCloud, InfiniCLOUD, Synology (WebDAVS), SMB, FTP, or SFTP using your real username/email and password.",
                        color = TextSecondary,
                        fontSize = 11.sp
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(protocols) { p ->
                            FilterChip(
                                selected = protocol == p,
                                onClick = { protocol = p },
                                label = { Text(p.uppercase(), fontSize = 11.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                                    selectedLabelColor = ElectricCyan
                                )
                            )
                        }
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name") }, singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text(if (protocol.startsWith("webdav")) "Cloud Host (e.g. webdav.pcloud.com)" else "Host / IP (e.g. 192.168.1.10)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(value = path, onValueChange = { path = it }, label = { Text("Folder / WebDAV Path (optional)") }, singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username / Email") }, singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password / App Password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ElectricCyan, unfocusedBorderColor = OutlineSubtle, focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary), modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (host.isNotBlank()) {
                            serverStore.addServer(
                                NetworkServer(
                                    id = UUID.randomUUID().toString(),
                                    name = name.trim().ifBlank { host.trim() },
                                    protocol = protocol,
                                    host = host.trim(),
                                    path = path.trim(),
                                    username = username.trim(),
                                    password = password
                                )
                            )
                            servers = serverStore.loadServers()
                            showAddServerDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF04131E))
                ) { Text("Save", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showAddServerDialog = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }
}
