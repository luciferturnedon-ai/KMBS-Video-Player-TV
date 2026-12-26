package com.omniplay.player.model

import android.net.Uri

enum class MediaKind {
    VIDEO,
    AUDIO,
    STREAM
}

enum class SortOption(val label: String) {
    DATE_DESC("Newest"),
    NAME_ASC("Name (A–Z)"),
    DURATION_DESC("Longest"),
    SIZE_DESC("Largest")
}

enum class RepeatMode(val label: String) {
    OFF("Off"),
    ALL("All"),
    ONE("One")
}

data class MediaItem(
    val id: String,
    val uriString: String,
    val title: String,
    val kind: MediaKind,
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val dateModifiedSec: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val mimeType: String? = null,
    val folderName: String? = null,
    val artist: String? = null,
    val extension: String = "",
    val vlcOptions: List<String> = emptyList(),
    val sourceLabel: String? = null
) {
    val uri: Uri get() = Uri.parse(uriString)

    val resolutionLabel: String?
        get() = when {
            height >= 2160 -> "4K"
            height >= 1440 -> "2K"
            height >= 1080 -> "1080p"
            height >= 720 -> "720p"
            height >= 480 -> "480p"
            width > 0 && height > 0 -> "${width}×${height}"
            else -> null
        }

    val formatBadge: String
        get() = extension.uppercase().ifBlank {
            sourceLabel ?: when (kind) {
                MediaKind.STREAM -> "STREAM"
                MediaKind.AUDIO -> "AUDIO"
                MediaKind.VIDEO -> "VIDEO"
            }
        }
}

data class MediaFolder(
    val name: String,
    val items: List<MediaItem>
) {
    val totalSizeBytes: Long get() = items.sumOf { it.sizeBytes }
    val totalDurationMs: Long get() = items.sumOf { it.durationMs }
}

data class CustomPlaylist(
    val id: String,
    val name: String,
    val items: List<MediaItem> = emptyList()
)

data class NetworkServer(
    val id: String,
    val name: String,
    val protocol: String, // "webdavs", "webdav", "smb", "ftp", "sftp", "http", "https", "nfs"
    val host: String,
    val path: String = "",
    val username: String = "",
    val password: String = ""
) {
    val isWebDav: Boolean
        get() = protocol.equals("webdav", ignoreCase = true) || protocol.equals("webdavs", ignoreCase = true)

    fun toUriString(): String {
        val cleanProto = protocol.lowercase().trimEnd(':', '/')
        val cleanHost = host.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("webdavs://")
            .removePrefix("webdav://")
            .trim('/')
        val cleanPath = path.trim().trimStart('/')
        val userPrefix = if (
            username.isNotBlank() &&
            (cleanProto == "ftp" || cleanProto == "sftp")
        ) {
            val encUser = android.net.Uri.encode(username)
            val encPass = if (password.isNotBlank()) ":${android.net.Uri.encode(password)}" else ""
            "$encUser$encPass@"
        } else ""
        return if (cleanPath.isEmpty()) {
            "$cleanProto://$userPrefix$cleanHost/"
        } else {
            "$cleanProto://$userPrefix$cleanHost/$cleanPath"
        }
    }

    fun toVlcOptions(): List<String> {
        val opts = mutableListOf<String>()
        val proto = protocol.lowercase()
        when {
            username.isNotBlank() && proto == "smb" -> {
                opts.add(":smb-user=$username")
                if (password.isNotBlank()) opts.add(":smb-pwd=$password")
            }
            (username.isNotBlank() || password.isNotBlank()) &&
                (proto == "http" || proto == "https" || proto == "webdav" || proto == "webdavs") -> {
                com.omniplay.player.data.WebDavClient.buildBasicAuthHeader(username, password)?.let { auth ->
                    opts.add(":http-header=Authorization: $auth")
                }
            }
        }
        return opts
    }
}

data class DriveItem(
    val id: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long = 0L,
    val isFolder: Boolean = mimeType == "application/vnd.google-apps.folder",
    val thumbnailUrl: String? = null
)

enum class BrowserViewMode {
    LIST,
    GRID
}

enum class GridSize(val label: String, val minCardWidthDp: Int, val thumbRequestPx: Int) {
    SMALL("Small", 148, 320),
    MEDIUM("Med", 220, 480),
    LARGE("Large", 320, 640)
}

data class DriveSavedLink(
    val id: String,
    val title: String,
    val fileId: String,
    val streamUrl: String
)

data class EqualizerState(
    val enabled: Boolean = false,
    val presetIndex: Int = -1,
    val preAmp: Float = 0f,
    val bands: List<Float> = List(10) { 0f },
    val volumeBoostPercent: Int = 100
)

data class HistoryEntry(
    val uriString: String,
    val title: String,
    val kind: MediaKind,
    val positionMs: Long,
    val durationMs: Long,
    val lastPlayedMs: Long,
    val extension: String = ""
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

data class TrackInfo(
    val id: Int,
    val name: String,
    val isSelected: Boolean,
    val mimeType: String? = null,
    val language: String? = null,
    val channelCount: Int = 0,
    val sampleRateHz: Int = 0,
    val bitrate: Int = 0,
    val isAtmosCandidate: Boolean = false,
    val isCompatible: Boolean = true,
    val compatibilityNote: String? = null,
    val qualityScore: Int = 0
)

enum class AudioOutputMode(val label: String, val summary: String) {
    AUTO("Auto", "Highest-quality compatible output (passthrough when supported, else PCM)"),
    PASSTHROUGH("Passthrough", "Send supported Dolby bitstreams over HDMI to AVR/soundbar"),
    PCM("PCM", "Decode to compatible PCM for TV speakers & Bluetooth")
}

enum class DolbyFormat(val label: String, val shortBadge: String, val mimeType: String) {
    AC3("Dolby Digital", "DD", "audio/ac3"),
    EAC3("Dolby Digital Plus", "DD+", "audio/eac3"),
    EAC3_JOC("Dolby Digital Plus (Atmos)", "DD+ Atmos", "audio/eac3-joc"),
    AC4("Dolby AC-4", "AC-4", "audio/ac4"),
    TRUEHD("Dolby TrueHD", "TrueHD", "audio/true-hd")
}

data class AudioSettingsState(
    val outputMode: AudioOutputMode = AudioOutputMode.AUTO,
    val autoTrackSelection: Boolean = true,
    val compatibilityMode: Boolean = false,
    val preferredLanguage: String = ""
)

data class AudioOutputInfo(
    val codecLabel: String = "—",
    val mimeType: String? = null,
    val language: String? = null,
    val channelCount: Int = 0,
    val sampleRateHz: Int = 0,
    val bitrate: Int = 0,
    val outputMode: AudioOutputMode = AudioOutputMode.AUTO,
    val effectiveOutputLabel: String = "Pending",
    val audioTrackEncoding: Int = 0,
    val audioTrackEncodingLabel: String = "—",
    val isPassthroughActive: Boolean = false,
    val isDolbyDigitalVerified: Boolean = false,
    val isDolbyDigitalPlusVerified: Boolean = false,
    val isDolbyTrueHdVerified: Boolean = false,
    val isDolbyAc4Verified: Boolean = false,
    val isDolbyAtmosVerified: Boolean = false,
    val isStreamAtmosCandidate: Boolean = false,
    val endpointSummary: String = "Detecting…",
    val fallbackReason: String? = null
) {
    val channelLabel: String
        get() = when (channelCount) {
            1 -> "Mono (1.0)"
            2 -> "Stereo (2.0)"
            3 -> "2.1"
            6 -> "5.1"
            7 -> "6.1"
            8 -> "7.1"
            in 4..5 -> "${channelCount}.0"
            else -> if (channelCount > 0) "${channelCount}ch" else "—"
        }

    /** Short HUD pill label shown ONLY when genuinely verified by stream + AudioTrack. */
    val verifiedBadge: String?
        get() = when {
            isDolbyAtmosVerified && isDolbyTrueHdVerified -> "TrueHD Atmos"
            isDolbyAtmosVerified && isDolbyAc4Verified -> "AC-4 Atmos"
            isDolbyAtmosVerified -> "DD+ Atmos"
            isDolbyTrueHdVerified -> "TrueHD"
            isDolbyAc4Verified -> "AC-4"
            isDolbyDigitalPlusVerified -> "DD+"
            isDolbyDigitalVerified -> "DD"
            else -> null
        }
}

enum class DecoderMode(val label: String) {
    EXO("EXO 4K"),      // Native Android TV Media3 ExoPlayer zero-copy SurfaceView (best 4K & 1080p)
    HW_PLUS("VLC HW+"), // LibVLC MediaCodec zero-copy direct rendering
    HW("VLC HW"),       // LibVLC MediaCodec compatibility mode (non-DR)
    HW_JNI("VLC JNI"),  // LibVLC MediaCodec JNI fallback for older TV SoCs
    SW("VLC SW")        // LibVLC multi-threaded FFmpeg software decoding
}

enum class AspectMode(val label: String) {
    FIT("Fit"),
    FILL("Crop"),
    STRETCH("Stretch"),
    ORIGINAL("100%"),
    RATIO_16_9("16:9"),
    RATIO_16_10("16:10"),
    RATIO_4_3("4:3"),
    RATIO_2_1("2:1"),
    RATIO_21_9("21:9"),
    RATIO_239_1("2.39:1"),
    RATIO_5_4("5:4"),
    CUSTOM("Custom")
}
