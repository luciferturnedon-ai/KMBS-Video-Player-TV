package com.omniplay.player.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lightweight, TV-safe LRU bitmap cache for Google Drive video thumbnails.
 * Upgrades Drive's default `=s220` thumbnail size so Large grid cards look crisp on 1080p/4K TVs.
 */
object DriveThumbnailLoader {
    private const val MAX_CACHE_BYTES = 24 * 1024 * 1024 // 24 MB cap for Android TV RAM safety
    private val fetchSemaphore = Semaphore(2)

    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    @Volatile
    private var rateLimitCooldownUntilMs: Long = 0L

    fun pauseAfterQuotaError(cooldownMs: Long = 60_000L) {
        rateLimitCooldownUntilMs = System.currentTimeMillis() + cooldownMs
    }

    fun upgradeThumbnailUrl(rawUrl: String, targetSizePx: Int): String {
        val size = targetSizePx.coerceIn(220, 720)
        return rawUrl.replace(Regex("=s\\d+$"), "=s$size")
            .replace(Regex("=w\\d+-h\\d+"), "=s$size")
    }

    fun getCached(fileId: String, targetSizePx: Int): Bitmap? {
        return cache.get("${fileId}_$targetSizePx")
    }

    suspend fun load(
        fileId: String,
        rawUrl: String,
        accessToken: String,
        targetSizePx: Int
    ): Bitmap? {
        val key = "${fileId}_$targetSizePx"
        cache.get(key)?.let { return it }
        if (System.currentTimeMillis() < rateLimitCooldownUntilMs) return null

        val upgradedUrl = upgradeThumbnailUrl(rawUrl, targetSizePx)
        return withContext(Dispatchers.IO) {
            fetchSemaphore.withPermit {
                cache.get(key)?.let { return@withPermit it }
                if (System.currentTimeMillis() < rateLimitCooldownUntilMs) return@withPermit null
                runCatching {
                    val conn = (URL(upgradedUrl).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 8_000
                        readTimeout = 12_000
                        instanceFollowRedirects = true
                        if (accessToken.isNotBlank()) {
                            setRequestProperty("Authorization", "Bearer $accessToken")
                        }
                    }
                    try {
                        val code = conn.responseCode
                        when {
                            code in 200..299 -> conn.inputStream.use { stream ->
                                val bmp = BitmapFactory.decodeStream(stream)
                                if (bmp != null) cache.put(key, bmp)
                                bmp
                            }
                            code == 403 || code == 429 -> {
                                pauseAfterQuotaError(60_000L)
                                null
                            }
                            else -> null
                        }
                    } finally {
                        conn.disconnect()
                    }
                }.getOrNull()
            }
        }
    }
}
