package com.omniplay.player.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Size
import com.omniplay.player.model.MediaItem
import com.omniplay.player.model.MediaKind
import com.omniplay.player.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream

object MediaScanner {

    suspend fun scanVideos(context: Context): List<MediaItem> = withContext(Dispatchers.IO) {
        val result = mutableListOf<MediaItem>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.DURATION)
            add(MediaStore.Video.Media.SIZE)
            add(MediaStore.Video.Media.DATE_MODIFIED)
            add(MediaStore.Video.Media.WIDTH)
            add(MediaStore.Video.Media.HEIGHT)
            add(MediaStore.Video.Media.MIME_TYPE)
            add(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
        }.toTypedArray()

        try {
            context.contentResolver.query(
                collection,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                val widthCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val heightCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val bucketCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val displayName = cursor.getString(nameCol) ?: "Video $id"
                    val uri = ContentUris.withAppendedId(collection, id)
                    val folder = if (bucketCol >= 0) cursor.getString(bucketCol) else null
                    val ext = FormatUtils.extractExtension(displayName)
                    result.add(
                        MediaItem(
                            id = "video_$id",
                            uriString = uri.toString(),
                            title = displayName,
                            kind = MediaKind.VIDEO,
                            durationMs = cursor.getLong(durCol).coerceAtLeast(0L),
                            sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L),
                            dateModifiedSec = cursor.getLong(dateCol),
                            width = cursor.getInt(widthCol).coerceAtLeast(0),
                            height = cursor.getInt(heightCol).coerceAtLeast(0),
                            mimeType = cursor.getString(mimeCol),
                            folderName = folder,
                            extension = ext
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            // Permission not granted yet
        } catch (_: Exception) {
            // Gracefully return whatever was collected
        }
        result
    }

    suspend fun scanAudio(context: Context): List<MediaItem> = withContext(Dispatchers.IO) {
        val result = mutableListOf<MediaItem>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED,
            MediaStore.Audio.Media.MIME_TYPE
        )

        try {
            context.contentResolver.query(
                collection,
                projection,
                null,
                null,
                "${MediaStore.Audio.Media.DATE_MODIFIED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val displayName = cursor.getString(nameCol) ?: cursor.getString(titleCol) ?: "Audio $id"
                    val artist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    val uri = ContentUris.withAppendedId(collection, id)
                    val ext = FormatUtils.extractExtension(displayName)
                    result.add(
                        MediaItem(
                            id = "audio_$id",
                            uriString = uri.toString(),
                            title = displayName,
                            kind = MediaKind.AUDIO,
                            durationMs = cursor.getLong(durCol).coerceAtLeast(0L),
                            sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L),
                            dateModifiedSec = cursor.getLong(dateCol),
                            mimeType = cursor.getString(mimeCol),
                            artist = artist,
                            extension = ext
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            // Permission not granted yet
        } catch (_: Exception) {
            // Gracefully return whatever was collected
        }
        result
    }

    suspend fun loadVideoThumbnail(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(uri, Size(320, 180), null)
            } else {
                val id = ContentUris.parseId(uri)
                @Suppress("DEPRECATION")
                MediaStore.Video.Thumbnails.getThumbnail(
                    context.contentResolver,
                    id,
                    MediaStore.Video.Thumbnails.MINI_KIND,
                    null
                )
            }
        } catch (_: Exception) {
            null
        }
    }

    fun resolveDisplayName(context: Context, uri: Uri): String {
        if (uri.scheme == "content") {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val name = cursor.getString(idx)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
            } catch (_: Exception) {
                // fallback below
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null }
            ?: uri.toString().substringAfterLast('/').substringBefore('?').ifBlank { "Media" }
    }

    fun isGoogleDriveUri(uri: Uri): Boolean {
        val host = uri.authority ?: uri.host ?: ""
        return host.contains("com.google.android.apps.docs", ignoreCase = true) ||
            host.contains("drive.google.com", ignoreCase = true) ||
            host.contains("drive.usercontent.google.com", ignoreCase = true)
    }

    /**
     * Zero-IPC placeholder item created instantaneously on the UI thread when picking multiple files
     * (especially from Google Drive) so playback starts right away without ANR freezes.
     */
    fun buildQuickPlaceholderItem(uri: Uri, index: Int): MediaItem {
        val uriStr = uri.toString()
        val isDrive = isGoogleDriveUri(uri)
        val isStream = FormatUtils.isNetworkScheme(uriStr)
        val fallbackName = uri.lastPathSegment
            ?.substringAfterLast('/')
            ?.substringBefore('?')
            ?.takeIf { it.isNotBlank() && !it.all { c -> c.isDigit() } && it.length < 120 }
            ?: if (isDrive) "Drive Video ${index + 1}" else "Media ${index + 1}"
        val ext = FormatUtils.extractExtension(fallbackName)
        return MediaItem(
            id = "uri_${uriStr.hashCode()}_$index",
            uriString = uriStr,
            title = fallbackName,
            kind = if (isStream) MediaKind.STREAM else if (FormatUtils.isLikelyAudioExtension(ext)) MediaKind.AUDIO else MediaKind.VIDEO,
            extension = ext,
            sourceLabel = if (isDrive) "DRIVE" else null
        )
    }

    /**
     * Resolves display names & MIME types for many URIs in parallel on Dispatchers.IO with per-URI timeouts,
     * so slow Google Drive DocumentsProvider queries never block the UI thread or stall the whole queue.
     */
    suspend fun resolveMediaItemsAsync(
        context: Context,
        uris: List<Uri>
    ): List<MediaItem> = coroutineScope {
        val semaphore = Semaphore(permits = 4)
        uris.mapIndexed { idx, uri ->
            async(Dispatchers.IO) {
                semaphore.acquire()
                try {
                    withTimeoutOrNull(3500L) {
                        runCatching {
                            context.contentResolver.takePersistableUriPermission(
                                uri,
                                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        }
                        buildMediaItemFromUri(context, uri)
                    } ?: buildQuickPlaceholderItem(uri, idx)
                } finally {
                    semaphore.release()
                }
            }
        }.map { it.await() }
    }

    fun buildMediaItemFromUri(context: Context, uri: Uri, mimeTypeHint: String? = null): MediaItem {
        val uriStr = uri.toString()
        val isStream = FormatUtils.isNetworkScheme(uriStr)
        val isDrive = isGoogleDriveUri(uri)
        val name = if (isStream) {
            uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { uri.host ?: uriStr } ?: uriStr
        } else {
            resolveDisplayName(context, uri)
        }
        val ext = FormatUtils.extractExtension(name).ifBlank { FormatUtils.extractExtension(uriStr) }
        val mime = mimeTypeHint ?: runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val kind = when {
            isStream -> MediaKind.STREAM
            mime?.startsWith("audio/") == true || FormatUtils.isLikelyAudioExtension(ext) -> MediaKind.AUDIO
            else -> MediaKind.VIDEO
        }
        return MediaItem(
            id = "uri_${uriStr.hashCode()}",
            uriString = uriStr,
            title = name,
            kind = kind,
            mimeType = mime,
            extension = ext,
            sourceLabel = if (isDrive) "DRIVE" else null
        )
    }

    /**
     * Copies a content:// subtitle URI to cacheDir so libVLC can load any external subtitle format
     * (.srt, .ass, .ssa, .vtt, .sub, .smi, etc.) without content-URI limitations.
     */
    suspend fun copySubtitleToCache(context: Context, uri: Uri): File? = withContext(Dispatchers.IO) {
        try {
            val name = resolveDisplayName(context, uri)
            val ext = FormatUtils.extractExtension(name).lowercase().ifBlank { "srt" }
            val subDir = File(context.cacheDir, "subtitles").apply { mkdirs() }
            val dest = File(subDir, "external_${System.currentTimeMillis()}.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext null
            dest
        } catch (_: Exception) {
            null
        }
    }
}
