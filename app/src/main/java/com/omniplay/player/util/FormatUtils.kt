package com.omniplay.player.util

import java.util.Locale

object FormatUtils {
    fun formatDuration(ms: Long): String {
        if (ms <= 0L) return "00:00"
        val totalSeconds = ms / 1000L
        val seconds = totalSeconds % 60L
        val minutes = (totalSeconds / 60L) % 60L
        val hours = totalSeconds / 3600L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return ""
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var index = 0
        while (value >= 1024.0 && index < units.lastIndex) {
            value /= 1024.0
            index++
        }
        return if (index == 0) {
            String.format(Locale.US, "%d B", bytes)
        } else {
            String.format(Locale.US, "%.1f %s", value, units[index])
        }
    }

    fun extractExtension(nameOrPath: String?): String {
        if (nameOrPath.isNullOrBlank()) return ""
        val clean = nameOrPath.substringBefore('?').substringBefore('#')
        val dot = clean.lastIndexOf('.')
        if (dot == -1 || dot == clean.lastIndex) return ""
        val ext = clean.substring(dot + 1)
        return if (ext.length in 1..6 && ext.all { it.isLetterOrDigit() }) {
            ext.uppercase(Locale.US)
        } else {
            ""
        }
    }

    fun isLikelyAudioExtension(ext: String): Boolean {
        return ext.lowercase(Locale.US) in setOf(
            "mp3", "flac", "wav", "aac", "ac3", "eac3", "dts", "opus", "ogg",
            "oga", "m4a", "m4b", "wma", "ape", "mka", "alac", "amr", "aiff", "mid", "midi"
        )
    }

    fun isNetworkScheme(uriString: String): Boolean {
        val scheme = uriString.substringBefore("://", "").lowercase(Locale.US)
        return scheme in setOf("http", "https", "rtsp", "rtmp", "rtmps", "mms", "udp", "rtp", "smb", "ftp", "sftp")
    }
}
