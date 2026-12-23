package com.omniplay.player.data

import android.net.Uri
import com.omniplay.player.model.MediaItem
import com.omniplay.player.model.MediaKind
import com.omniplay.player.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.interfaces.IMedia

data class RemoteEntry(
    val title: String,
    val uriString: String,
    val isDirectory: Boolean,
    val vlcOptions: List<String> = emptyList()
) {
    fun toMediaItem(sourceLabel: String = "NET"): MediaItem {
        val ext = FormatUtils.extractExtension(title).ifBlank { FormatUtils.extractExtension(uriString) }
        val kind = if (FormatUtils.isLikelyAudioExtension(ext)) MediaKind.AUDIO else MediaKind.STREAM
        return MediaItem(
            id = "net_${uriString.hashCode()}",
            uriString = uriString,
            title = title,
            kind = kind,
            extension = ext,
            vlcOptions = vlcOptions,
            sourceLabel = sourceLabel
        )
    }
}

object NetworkBrowser {

    /**
     * Parses a remote directory (SMB, FTP, SFTP, UPnP/DLNA, HTTP dir) via libVLC.
     */
    suspend fun listDirectory(
        libVlc: LibVLC,
        uriString: String,
        vlcOptions: List<String> = emptyList()
    ): Result<List<RemoteEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val media = Media(libVlc, Uri.parse(uriString))
            vlcOptions.forEach { media.addOption(it) }
            media.addOption(":directory-sort=alpha")
            media.parse(IMedia.Parse.ParseNetwork or IMedia.Parse.FetchNetwork)

            val entries = mutableListOf<RemoteEntry>()
            val subItems = media.subItems()
            if (subItems != null) {
                for (i in 0 until subItems.count) {
                    val child = subItems.getMediaAt(i) ?: continue
                    val childUri = child.uri?.toString() ?: continue
                    val title = child.getMeta(IMedia.Meta.Title)
                        ?.takeIf { it.isNotBlank() }
                        ?: Uri.parse(childUri).lastPathSegment?.substringAfterLast('/')
                        ?: childUri
                    val isDir = child.type == IMedia.Type.Directory
                    entries.add(
                        RemoteEntry(
                            title = title,
                            uriString = childUri,
                            isDirectory = isDir,
                            vlcOptions = vlcOptions
                        )
                    )
                    child.release()
                }
                subItems.release()
            }
            media.release()
            entries.sortedWith(compareByDescending<RemoteEntry> { it.isDirectory }.thenBy { it.title.lowercase() })
        }
    }
}
