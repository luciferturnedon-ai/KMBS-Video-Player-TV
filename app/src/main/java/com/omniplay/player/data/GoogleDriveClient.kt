package com.omniplay.player.data

import com.omniplay.player.model.DriveItem
import com.omniplay.player.model.MediaItem
import com.omniplay.player.model.MediaKind
import com.omniplay.player.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object GoogleDriveClient {

    /**
     * Extracts a Google Drive file or folder ID from common share URLs or raw IDs.
     */
    fun extractDriveId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        val patterns = listOf(
            Regex("/file/d/([a-zA-Z0-9_-]{10,})"),
            Regex("/folders/([a-zA-Z0-9_-]{10,})"),
            Regex("[?&]id=([a-zA-Z0-9_-]{10,})"),
            Regex("/d/([a-zA-Z0-9_-]{10,})")
        )
        for (p in patterns) {
            val match = p.find(trimmed)
            if (match != null) return match.groupValues[1]
        }
        // Raw Drive ID
        if (trimmed.matches(Regex("[a-zA-Z0-9_-]{18,}"))) {
            return trimmed
        }
        return null
    }

    fun isFolderUrl(input: String): Boolean {
        return input.contains("/folders/", ignoreCase = true)
    }

    fun buildStreamUrl(fileId: String, accessToken: String = "", apiKey: String = ""): String {
        return when {
            accessToken.isNotBlank() ->
                "https://www.googleapis.com/drive/v3/files/$fileId?alt=media&supportsAllDrives=true"
            apiKey.isNotBlank() ->
                "https://www.googleapis.com/drive/v3/files/$fileId?alt=media&supportsAllDrives=true&key=${URLEncoder.encode(apiKey, "UTF-8")}"
            else ->
                "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"
        }
    }

    fun toMediaItem(
        driveItem: DriveItem,
        accessToken: String = "",
        apiKey: String = ""
    ): MediaItem {
        val ext = FormatUtils.extractExtension(driveItem.name)
        val kind = if (driveItem.mimeType.startsWith("audio/") || FormatUtils.isLikelyAudioExtension(ext)) {
            MediaKind.AUDIO
        } else {
            MediaKind.STREAM
        }
        val opts = buildList {
            if (accessToken.isNotBlank()) {
                add(":http-header=Authorization: Bearer $accessToken")
            }
        }
        return MediaItem(
            id = "gdrive_${driveItem.id}",
            uriString = buildStreamUrl(driveItem.id, accessToken, apiKey),
            title = driveItem.name,
            kind = kind,
            sizeBytes = driveItem.sizeBytes,
            mimeType = driveItem.mimeType,
            extension = ext,
            vlcOptions = opts,
            sourceLabel = "DRIVE"
        )
    }

    suspend fun listFolder(
        folderId: String,
        accessToken: String,
        apiKey: String
    ): Result<List<DriveItem>> = withContext(Dispatchers.IO) {
        if (accessToken.isBlank() && apiKey.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Enter a Google Drive Access Token or API Key to browse folders.")
            )
        }
        runCatching {
            val query = "'$folderId' in parents and trashed = false and (" +
                "mimeType = 'application/vnd.google-apps.folder' or " +
                "mimeType contains 'video/' or " +
                "mimeType contains 'audio/' or " +
                "name contains '.mkv' or name contains '.avi' or name contains '.flv' or name contains '.ts' or name contains '.wmv' or name contains '.mov' or name contains '.flac'" +
                ")"
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val fields = URLEncoder.encode("files(id,name,mimeType,size)", "UTF-8")
            val keyParam = if (accessToken.isBlank() && apiKey.isNotBlank()) {
                "&key=${URLEncoder.encode(apiKey, "UTF-8")}"
            } else ""
            val urlStr = "https://www.googleapis.com/drive/v3/files?q=$encodedQuery&fields=$fields&pageSize=200&orderBy=folder,name&supportsAllDrives=true&includeItemsFromAllDrives=true$keyParam"

            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 20_000
                if (accessToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $accessToken")
                }
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() } } ?: ""
            conn.disconnect()

            if (code !in 200..299) {
                val msg = runCatching {
                    JSONObject(body).optJSONObject("error")?.optString("message")
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: "HTTP $code from Google Drive API"
                throw RuntimeException(msg)
            }

            val files = JSONObject(body).optJSONArray("files") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until files.length()) {
                    val o = files.getJSONObject(i)
                    add(
                        DriveItem(
                            id = o.getString("id"),
                            name = o.optString("name", "Untitled"),
                            mimeType = o.optString("mimeType", "application/octet-stream"),
                            sizeBytes = o.optString("size", "0").toLongOrNull() ?: 0L
                        )
                    )
                }
            }
        }
    }
}
