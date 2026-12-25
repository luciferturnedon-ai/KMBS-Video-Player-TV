package com.omniplay.player.data

import android.net.Uri
import android.util.Base64
import com.omniplay.player.model.NetworkServer
import com.omniplay.player.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder

/**
 * Pure-Android WebDAV directory browser (PROPFIND Depth: 1) supporting real username/email + password
 * login for cloud drives like Nextcloud, OwnCloud, Koofr, pCloud WebDAV, InfiniCLOUD, Synology & QNAP.
 *
 * Streams video directly via ExoPlayer (`EXO 4K`) with `Authorization: Basic` header.
 */
object WebDavClient {

    private const val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8" ?>
<d:propfind xmlns:d="DAV:">
  <d:prop>
    <d:resourcetype/>
    <d:displayname/>
    <d:getcontentlength/>
    <d:getcontenttype/>
  </d:prop>
</d:propfind>"""

    fun buildBasicAuthHeader(username: String, password: String): String? {
        if (username.isBlank() && password.isBlank()) return null
        val raw = "$username:$password".toByteArray(Charsets.UTF_8)
        return "Basic ${Base64.encodeToString(raw, Base64.NO_WRAP)}"
    }

    fun toHttpUrl(server: NetworkServer): String {
        val base = server.toUriString()
        return when {
            base.startsWith("webdavs://", ignoreCase = true) -> "https://" + base.substring(10)
            base.startsWith("webdav://", ignoreCase = true) -> "http://" + base.substring(9)
            else -> base
        }
    }

    suspend fun listDirectory(
        urlString: String,
        username: String,
        password: String
    ): Result<List<RemoteEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val normalizedUrl = if (urlString.endsWith("/")) urlString else "$urlString/"
            val authHeader = buildBasicAuthHeader(username, password)
            val vlcOpts = buildList {
                if (authHeader != null) add(":http-header=Authorization: $authHeader")
            }

            val conn = (URL(normalizedUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "PROPFIND"
                doOutput = true
                connectTimeout = 12_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("Depth", "1")
                setRequestProperty("Content-Type", "application/xml; charset=utf-8")
                if (authHeader != null) setRequestProperty("Authorization", authHeader)
            }
            try {
                val bytes = PROPFIND_BODY.toByteArray(Charsets.UTF_8)
                conn.outputStream.use { it.write(bytes) }
                val code = conn.responseCode
                if (code == 401) {
                    throw RuntimeException("HTTP 401: Wrong username or password for this WebDAV cloud drive.")
                }
                if (code !in 200..299 && code != 207) {
                    throw RuntimeException("WebDAV error HTTP $code (check server URL and WebDAV path).")
                }
                val entries = conn.inputStream.use { parsePropfind(it, normalizedUrl, vlcOpts) }
                entries.sortedWith(
                    compareByDescending<RemoteEntry> { it.isDirectory }.thenBy { it.title.lowercase() }
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun parsePropfind(
        stream: InputStream,
        requestUrl: String,
        vlcOpts: List<String>
    ): List<RemoteEntry> {
        val baseUri = Uri.parse(requestUrl)
        val baseOrigin = "${baseUri.scheme}://${baseUri.authority}"
        val normalizedRequestPath = (baseUri.path ?: "/").trimEnd('/').ifEmpty { "/" }

        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        val parser = factory.newPullParser()
        parser.setInput(stream, "UTF-8")

        val results = mutableListOf<RemoteEntry>()
        var inResponse = false
        var currentTag = ""
        var href = ""
        var displayName = ""
        var isCollection = false
        var contentType = ""

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    val name = parser.name.lowercase()
                    currentTag = name
                    when (name) {
                        "response" -> {
                            inResponse = true
                            href = ""
                            displayName = ""
                            isCollection = false
                            contentType = ""
                        }
                        "collection" -> if (inResponse) isCollection = true
                    }
                }
                XmlPullParser.TEXT -> if (inResponse) {
                    val text = parser.text?.trim().orEmpty()
                    if (text.isNotEmpty()) {
                        when (currentTag) {
                            "href" -> href += text
                            "displayname" -> displayName += text
                            "getcontenttype" -> contentType += text
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    val name = parser.name.lowercase()
                    if (name == currentTag) currentTag = ""
                    if (name == "response" && inResponse) {
                        inResponse = false
                        val fullUrl = when {
                            href.startsWith("http://", true) || href.startsWith("https://", true) -> href
                            href.startsWith("/") -> "$baseOrigin$href"
                            href.isNotBlank() -> "$requestUrl$href"
                            else -> ""
                        }
                        if (fullUrl.isNotBlank()) {
                            val itemPath = (Uri.parse(fullUrl).path ?: "/").trimEnd('/').ifEmpty { "/" }
                            // Skip the requested parent directory itself
                            val isSelf = itemPath.equals(normalizedRequestPath, ignoreCase = true) ||
                                runCatching {
                                    URLDecoder.decode(itemPath, "UTF-8")
                                        .equals(URLDecoder.decode(normalizedRequestPath, "UTF-8"), ignoreCase = true)
                                }.getOrDefault(false)
                            if (!isSelf) {
                                val fallbackName = runCatching {
                                    URLDecoder.decode(itemPath.substringAfterLast('/'), "UTF-8")
                                }.getOrDefault(itemPath.substringAfterLast('/'))
                                val label = displayName.ifBlank { fallbackName }.ifBlank { fullUrl }
                                val ext = FormatUtils.extractExtension(label)
                                val isPlayable = isCollection ||
                                    contentType.startsWith("video/", true) ||
                                    contentType.startsWith("audio/", true) ||
                                    FormatUtils.isLikelyAudioExtension(ext) ||
                                    ext.lowercase() in VIDEO_EXTENSIONS
                                if (isPlayable) {
                                    results.add(
                                        RemoteEntry(
                                            title = label,
                                            uriString = fullUrl,
                                            isDirectory = isCollection,
                                            vlcOptions = vlcOpts
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        return results
    }

    private val VIDEO_EXTENSIONS = setOf(
        "mkv", "mp4", "m4v", "mov", "avi", "flv", "ts", "m2ts", "mts",
        "wmv", "webm", "vob", "rmvb", "divx", "3gp", "ogv", "mpg", "mpeg", "m3u8"
    )
}
