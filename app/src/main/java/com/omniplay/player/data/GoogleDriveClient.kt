package com.omniplay.player.data

import com.omniplay.player.model.DriveItem
import com.omniplay.player.model.MediaItem
import com.omniplay.player.model.MediaKind
import com.omniplay.player.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object GoogleDriveClient {

    private const val PAGE_SIZE = 1000
    private const val MAX_PAGES = 500 // Safety cap: up to 500,000 items per folder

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
        if (trimmed.matches(Regex("[a-zA-Z0-9_-]{18,}"))) {
            return trimmed
        }
        return null
    }

    fun isFolderUrl(input: String): Boolean {
        return input.contains("/folders/", ignoreCase = true)
    }

    fun buildPublicDownloadUrl(fileId: String): String =
        "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=t"

    fun parseDriveError(body: String, httpCode: Int): Pair<String?, String> {
        return runCatching {
            val errObj = JSONObject(body).optJSONObject("error")
            val message = errObj?.optString("message", "")?.takeIf { it.isNotBlank() }
            val reason = errObj?.optJSONArray("errors")
                ?.optJSONObject(0)
                ?.optString("reason", "")
                ?.takeIf { it.isNotBlank() }
            val friendly = when (reason) {
                "downloadQuotaExceeded" -> "Google Drive daily download quota exceeded for this file"
                "userRateLimitExceeded", "rateLimitExceeded" -> "Google Drive rate limit reached (wait 1–2 min or sign in with Google)"
                "cannotDownloadFile" -> "Owner disabled downloads for this Google Drive file"
                "insufficientFilePermissions", "forbidden" -> "No permission to access this file (check sharing or sign in with Google)"
                "authError", "invalidCredentials" -> "Google sign-in token expired"
                "dailyLimitExceeded" -> "Google Cloud API project daily limit reached"
                "accessNotConfigured" -> "Google Drive API is not enabled in your Cloud project"
                else -> message ?: "HTTP $httpCode from Google Drive"
            }
            reason to friendly
        }.getOrElse {
            null to "HTTP $httpCode from Google Drive"
        }
    }

    fun buildStreamUrl(fileId: String, accessToken: String = "", apiKey: String = ""): String {
        return when {
            accessToken.isNotBlank() ->
                "https://www.googleapis.com/drive/v3/files/$fileId?alt=media&supportsAllDrives=true&acknowledgeAbuse=true"
            apiKey.isNotBlank() ->
                "https://www.googleapis.com/drive/v3/files/$fileId?alt=media&supportsAllDrives=true&acknowledgeAbuse=true&key=${URLEncoder.encode(apiKey, "UTF-8")}"
            else ->
                buildPublicDownloadUrl(fileId)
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

    /**
     * Loads EVERY video, audio, and subfolder in a Google Drive / Shared Drive folder by paginating
     * through all `nextPageToken` pages (1,000 items per request — handles 3,000+ / 50,000+ files cleanly).
     *
     * Calls [onProgress] on Dispatchers.Main after each page arrives so the first 1,000 items appear immediately
     * while the remaining pages stream in without blocking the TV UI.
     */
    suspend fun listFolder(
        folderId: String,
        accessToken: String,
        apiKey: String,
        onProgress: (partialItems: List<DriveItem>, isComplete: Boolean) -> Unit = { _, _ -> }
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
                "name contains '.mkv' or name contains '.mp4' or name contains '.avi' or " +
                "name contains '.flv' or name contains '.ts' or name contains '.m2ts' or " +
                "name contains '.wmv' or name contains '.mov' or name contains '.webm' or " +
                "name contains '.vob' or name contains '.rmvb' or name contains '.divx' or " +
                "name contains '.m4v' or name contains '.flac'" +
                ")"
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val fields = URLEncoder.encode("nextPageToken,files(id,name,mimeType,size,thumbnailLink)", "UTF-8")
            val keyParam = if (accessToken.isBlank() && apiKey.isNotBlank()) {
                "&key=${URLEncoder.encode(apiKey, "UTF-8")}"
            } else ""

            val allItems = ArrayList<DriveItem>(PAGE_SIZE)
            val seenIds = HashSet<String>(PAGE_SIZE)
            var pageToken: String? = null
            var pageCount = 0

            do {
                currentCoroutineContext().ensureActive()
                val tokenParam = if (!pageToken.isNullOrBlank()) {
                    "&pageToken=${URLEncoder.encode(pageToken, "UTF-8")}"
                } else ""
                val urlStr = "https://www.googleapis.com/drive/v3/files" +
                    "?q=$encodedQuery" +
                    "&fields=$fields" +
                    "&pageSize=$PAGE_SIZE" +
                    "&orderBy=folder,name" +
                    "&supportsAllDrives=true" +
                    "&includeItemsFromAllDrives=true" +
                    "$tokenParam$keyParam"

                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 15_000
                    readTimeout = 25_000
                    if (accessToken.isNotBlank()) {
                        setRequestProperty("Authorization", "Bearer $accessToken")
                    }
                }

                val code: Int
                val body: String
                try {
                    code = conn.responseCode
                    val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    body = stream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() } } ?: ""
                } finally {
                    conn.disconnect()
                }

                if (code !in 200..299) {
                    val (reason, friendly) = parseDriveError(body, code)
                    throw RuntimeException(if (reason != null) "$friendly [$reason]" else friendly)
                }

                val json = JSONObject(body)
                val files = json.optJSONArray("files")
                if (files != null) {
                    for (i in 0 until files.length()) {
                        val o = files.getJSONObject(i)
                        val id = o.getString("id")
                        if (seenIds.add(id)) {
                            allItems.add(
                                DriveItem(
                                    id = id,
                                    name = o.optString("name", "Untitled"),
                                    mimeType = o.optString("mimeType", "application/octet-stream"),
                                    sizeBytes = o.optString("size", "0").toLongOrNull() ?: 0L,
                                    thumbnailUrl = o.optString("thumbnailLink", "").takeIf { it.isNotBlank() }
                                )
                            )
                        }
                    }
                }

                pageToken = json.optString("nextPageToken", "").takeIf { it.isNotBlank() }
                pageCount++
                val isDone = pageToken == null || pageCount >= MAX_PAGES
                val snapshot = allItems.toList()
                withContext(Dispatchers.Main) {
                    onProgress(snapshot, isDone)
                }
            } while (pageToken != null && pageCount < MAX_PAGES)

            allItems.toList()
        }
    }

    /**
     * Recursively collects every playable video/audio file inside all selected folders
     * (including nested subfolders) with full pagination and cycle protection.
     */
    suspend fun listPlayableRecursive(
        folderIds: List<String>,
        accessToken: String,
        apiKey: String,
        onStatus: (collectedCount: Int, folderNameHint: String) -> Unit = { _, _ -> }
    ): Result<List<DriveItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val pending = ArrayDeque<Pair<String, String>>()
            folderIds.forEach { id -> pending.addLast(id to "Folder") }
            val visitedFolders = HashSet<String>()
            val collected = ArrayList<DriveItem>()
            val seenFiles = HashSet<String>()

            while (pending.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val (folderId, label) = pending.removeFirst()
                if (!visitedFolders.add(folderId)) continue

                val children = listFolder(folderId, accessToken, apiKey).getOrThrow()
                for (item in children) {
                    if (item.isFolder) {
                        if (item.id !in visitedFolders) {
                            pending.addLast(item.id to item.name)
                        }
                    } else if (seenFiles.add(item.id)) {
                        collected.add(item)
                    }
                }
                withContext(Dispatchers.Main) {
                    onStatus(collected.size, label)
                }
            }
            collected.toList()
        }
    }
}
