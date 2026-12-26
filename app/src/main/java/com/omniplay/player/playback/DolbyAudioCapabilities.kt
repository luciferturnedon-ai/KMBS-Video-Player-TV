package com.omniplay.player.playback

import android.content.Context
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.MediaCodecList
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioCapabilitiesReceiver
import com.omniplay.player.model.DolbyFormat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Genuine audio & Dolby endpoint capability detector for Android TV and Amazon Fire TV (incl. Fire OS 8).
 *
 * Uses documented Android & Amazon APIs only — never copies proprietary libraries and never relies
 * exclusively on MediaCodec decoder checks:
 * 1. Media3 [AudioCapabilitiesReceiver] (`ACTION_HDMI_AUDIO_PLUG` / `EXTRA_ENCODINGS` / routing changes)
 * 2. [AudioManager.getDevices] (`AudioDeviceInfo.getEncodings()` & channel counts)
 * 3. Amazon Fire TV global settings (`audio_platform_capabilities`, `external_surround_sound_enabled`)
 * 4. [MediaCodecList] decoder presence (kept distinct from HDMI passthrough capability)
 */
@OptIn(UnstableApi::class)
object DolbyAudioCapabilities {

    private const val TAG = "KMBS-Dolby"
    private const val SETTING_AUDIO_PLATFORM_CAPS = "audio_platform_capabilities"
    private const val SETTING_EXTERNAL_SURROUND = "external_surround_sound_enabled"

    data class Snapshot(
        val isFireTv: Boolean = false,
        val activeEndpointLabel: String = "Unknown",
        val isHdmiConnected: Boolean = false,
        val isArcOrEarc: Boolean = false,
        val isBluetoothActive: Boolean = false,
        val isStereoOnly: Boolean = true,
        val maxChannelCount: Int = 2,
        val passthroughFormats: Set<DolbyFormat> = emptySet(),
        val decoderFormats: Set<DolbyFormat> = emptySet(),
        val rawEncodings: List<Int> = emptyList(),
        val fireTvAtmosEnabled: Boolean? = null,
        val externalSurroundEnabled: Boolean? = null,
        val media3Caps: AudioCapabilities = AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES
    ) {
        val supportsAnyDolbyPassthrough: Boolean get() = passthroughFormats.isNotEmpty()
        val supportsAtmosPassthrough: Boolean
            get() = DolbyFormat.EAC3_JOC in passthroughFormats ||
                (DolbyFormat.TRUEHD in passthroughFormats && isArcOrEarc) ||
                fireTvAtmosEnabled == true

        fun supportsPassthroughFor(mimeType: String?, channelCount: Int = 0, sampleRateHz: Int = 0, codecs: String? = null): Boolean {
            if (mimeType.isNullOrBlank()) return false
            val dolby = matchDolbyFormat(mimeType, codecs) ?: return false
            if (dolby in passthroughFormats) return true
            if (dolby == DolbyFormat.EAC3_JOC && fireTvAtmosEnabled == true && DolbyFormat.EAC3 in passthroughFormats) {
                return true
            }
            val fmt = Format.Builder()
                .setSampleMimeType(mimeType)
                .setCodecs(codecs)
                .apply {
                    if (channelCount > 0) setChannelCount(channelCount)
                    if (sampleRateHz > 0) setSampleRate(sampleRateHz)
                }
                .build()
            return runCatching { media3Caps.isPassthroughPlaybackSupported(fmt, movieAudioAttributes) }.getOrDefault(false)
        }

        fun supportsDecodeFor(mimeType: String?, codecs: String? = null): Boolean {
            if (mimeType.isNullOrBlank()) return true
            val dolby = matchDolbyFormat(mimeType, codecs)
            if (dolby != null) return dolby in decoderFormats
            // Standard non-Dolby codecs (AAC, Opus, Vorbis, FLAC, MP3, PCM) are handled by Android platform
            return true
        }

        fun endpointSummary(): String = buildString {
            append(activeEndpointLabel)
            if (passthroughFormats.isNotEmpty()) {
                append(" • Passthrough: ")
                append(passthroughFormats.joinToString(", ") { it.shortBadge })
            } else {
                append(" • PCM only")
            }
            append(" • Max ${maxChannelCount}ch")
        }

        fun passthroughUnavailableReason(mimeType: String?, codecs: String? = null): String {
            val dolby = matchDolbyFormat(mimeType, codecs)
            return when {
                isBluetoothActive -> "Bluetooth audio outputs stereo PCM (Dolby passthrough disabled)."
                !isHdmiConnected && !isArcOrEarc -> "No Dolby-capable HDMI audio endpoint detected (playing via PCM)."
                dolby == DolbyFormat.TRUEHD && DolbyFormat.TRUEHD !in passthroughFormats ->
                    "Connected HDMI endpoint does not advertise Dolby TrueHD passthrough."
                dolby == DolbyFormat.EAC3_JOC && !supportsAtmosPassthrough ->
                    "Connected device/AVR does not advertise Dolby Atmos (E-AC-3 JOC) output."
                dolby == DolbyFormat.AC4 && DolbyFormat.AC4 !in passthroughFormats ->
                    "Device/endpoint does not advertise Dolby AC-4 support."
                passthroughFormats.isEmpty() ->
                    "Connected output ($activeEndpointLabel) supports PCM only — check TV/Fire TV Display & Sounds → Audio."
                else -> "Passthrough unavailable for ${dolby?.label ?: mimeType ?: "this format"} on $activeEndpointLabel."
            }
        }

        fun diagnosticLines(): List<String> = buildList {
            add("Output Endpoint: $activeEndpointLabel")
            add("HDMI: ${if (isHdmiConnected) "Connected" else "No"}${if (isArcOrEarc) " (ARC/eARC)" else ""} • Bluetooth: ${if (isBluetoothActive) "Active" else "No"}")
            add("Max Channels: ${maxChannelCount}ch${if (isStereoOnly) " (Stereo fallback)" else ""}")
            add("Passthrough Caps: ${if (passthroughFormats.isEmpty()) "None (PCM only)" else passthroughFormats.joinToString(", ") { it.shortBadge }}")
            add("Platform Decoders: ${if (decoderFormats.isEmpty()) "None advertised" else decoderFormats.joinToString(", ") { it.shortBadge }}")
            if (isFireTv) {
                add("Fire TV Atmos Flag: ${when (fireTvAtmosEnabled) { true -> "Enabled"; false -> "Disabled"; null -> "Not reported" }}")
                add("Fire TV External Surround: ${when (externalSurroundEnabled) { true -> "Enabled"; false -> "Disabled"; null -> "Not reported" }}")
            }
            if (rawEncodings.isNotEmpty()) {
                add("Reported Encodings: ${rawEncodings.distinct().sorted().joinToString(", ") { encodingToShortName(it) }}")
            }
        }
    }

    val movieAudioAttributes: Media3AudioAttributes = Media3AudioAttributes.Builder()
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .setUsage(C.USAGE_MEDIA)
        .build()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _snapshot = MutableStateFlow(Snapshot())
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var receiver: AudioCapabilitiesReceiver? = null
    @Volatile
    private var deviceCallback: AudioDeviceCallback? = null
    @Volatile
    private var settingsObserver: ContentObserver? = null
    @Volatile
    private var onChangedCallback: ((Snapshot) -> Unit)? = null
    @Volatile
    private var cachedDecoders: Set<DolbyFormat>? = null

    fun isAmazonFireTv(): Boolean {
        val m = Build.MANUFACTURER.orEmpty()
        val model = Build.MODEL.orEmpty()
        return m.equals("Amazon", ignoreCase = true) ||
            model.startsWith("AFT", ignoreCase = true) ||
            model.contains("Fire TV", ignoreCase = true)
    }

    fun matchDolbyFormat(mimeType: String?, codecs: String? = null): DolbyFormat? {
        val m = mimeType?.lowercase().orEmpty()
        val c = codecs?.lowercase().orEmpty()
        return when {
            m == MimeTypes.AUDIO_E_AC3_JOC || m == "audio/eac3-joc" || c.contains("ec+3") || c.contains("joc") -> DolbyFormat.EAC3_JOC
            m == MimeTypes.AUDIO_E_AC3 || m == "audio/eac3" || c.startsWith("ec-3") || c == "eac3" -> DolbyFormat.EAC3
            m == MimeTypes.AUDIO_AC3 || m == "audio/ac3" || c.startsWith("ac-3") || c == "ac3" -> DolbyFormat.AC3
            m == MimeTypes.AUDIO_AC4 || m == "audio/ac4" || c.startsWith("ac-4") -> DolbyFormat.AC4
            m == MimeTypes.AUDIO_TRUEHD || m == "audio/true-hd" || c.contains("mlpa") || c.contains("truehd") -> DolbyFormat.TRUEHD
            else -> null
        }
    }

    fun isAtmosStream(mimeType: String?, codecs: String? = null, label: String? = null): Boolean {
        val m = mimeType?.lowercase().orEmpty()
        val c = codecs?.lowercase().orEmpty()
        val l = label?.lowercase().orEmpty()
        return m == MimeTypes.AUDIO_E_AC3_JOC ||
            m == "audio/eac3-joc" ||
            c.contains("ec+3") ||
            c.contains("joc") ||
            (m == MimeTypes.AUDIO_TRUEHD && l.contains("atmos")) ||
            (m == MimeTypes.AUDIO_AC4 && l.contains("atmos"))
    }

    fun encodingToShortName(encoding: Int): String = when (encoding) {
        AudioFormat.ENCODING_PCM_16BIT -> "PCM-16"
        AudioFormat.ENCODING_PCM_8BIT -> "PCM-8"
        AudioFormat.ENCODING_PCM_FLOAT -> "PCM-Float"
        AudioFormat.ENCODING_AC3 -> "AC-3"
        AudioFormat.ENCODING_E_AC3 -> "E-AC-3"
        AudioFormat.ENCODING_E_AC3_JOC -> "E-AC-3 JOC"
        AudioFormat.ENCODING_AC4 -> "AC-4"
        AudioFormat.ENCODING_DOLBY_TRUEHD -> "TrueHD"
        AudioFormat.ENCODING_DOLBY_MAT -> "Dolby MAT"
        AudioFormat.ENCODING_DTS -> "DTS"
        AudioFormat.ENCODING_DTS_HD -> "DTS-HD"
        AudioFormat.ENCODING_IEC61937 -> "IEC61937"
        else -> "ENC($encoding)"
    }

    fun encodingToLabel(encoding: Int): String = when (encoding) {
        AudioFormat.ENCODING_PCM_16BIT -> "16-bit PCM"
        AudioFormat.ENCODING_PCM_8BIT -> "8-bit PCM"
        AudioFormat.ENCODING_PCM_FLOAT -> "32-bit Float PCM"
        AudioFormat.ENCODING_AC3 -> "Dolby Digital Bitstream (AC-3)"
        AudioFormat.ENCODING_E_AC3 -> "Dolby Digital Plus Bitstream (E-AC-3)"
        AudioFormat.ENCODING_E_AC3_JOC -> "Dolby Digital Plus w/ Atmos (E-AC-3 JOC)"
        AudioFormat.ENCODING_AC4 -> "Dolby AC-4 Bitstream"
        AudioFormat.ENCODING_DOLBY_TRUEHD -> "Dolby TrueHD Bitstream"
        AudioFormat.ENCODING_DOLBY_MAT -> "Dolby MAT (TrueHD/Atmos PCM)"
        AudioFormat.ENCODING_DTS -> "DTS Bitstream"
        AudioFormat.ENCODING_DTS_HD -> "DTS-HD Bitstream"
        AudioFormat.ENCODING_IEC61937 -> "IEC 61937 Encapsulated Bitstream"
        0 -> "—"
        else -> "Encoding #$encoding"
    }

    /** True for ANY compressed bitstream (Dolby, DTS, IEC61937) where software EQ/boost must be bypassed. */
    fun isCompressedPassthroughEncoding(encoding: Int): Boolean =
        encoding == AudioFormat.ENCODING_AC3 ||
            encoding == AudioFormat.ENCODING_E_AC3 ||
            encoding == AudioFormat.ENCODING_E_AC3_JOC ||
            encoding == AudioFormat.ENCODING_AC4 ||
            encoding == AudioFormat.ENCODING_DOLBY_TRUEHD ||
            encoding == AudioFormat.ENCODING_DOLBY_MAT ||
            encoding == AudioFormat.ENCODING_DTS ||
            encoding == AudioFormat.ENCODING_DTS_HD ||
            encoding == AudioFormat.ENCODING_IEC61937

    /** True only when the AudioTrack encoding is genuinely Dolby (IEC61937 requires a matching Dolby stream MIME). */
    fun isDolbyPassthroughEncoding(encoding: Int, streamMimeType: String? = null, streamCodecs: String? = null): Boolean =
        when (encoding) {
            AudioFormat.ENCODING_AC3,
            AudioFormat.ENCODING_E_AC3,
            AudioFormat.ENCODING_E_AC3_JOC,
            AudioFormat.ENCODING_AC4,
            AudioFormat.ENCODING_DOLBY_TRUEHD,
            AudioFormat.ENCODING_DOLBY_MAT -> true
            AudioFormat.ENCODING_IEC61937 -> matchDolbyFormat(streamMimeType, streamCodecs) != null
            else -> false
        }

    @Synchronized
    fun startMonitoring(context: Context, onChanged: ((Snapshot) -> Unit)? = null) {
        val ctx = context.applicationContext
        appContext = ctx
        onChangedCallback = onChanged

        if (receiver == null) {
            val rec = AudioCapabilitiesReceiver(
                ctx,
                AudioCapabilitiesReceiver.Listener { caps ->
                    val updated = buildSnapshot(ctx, caps)
                    publishIfChanged(updated)
                },
                movieAudioAttributes,
                null
            )
            receiver = rec
            val initialCaps = runCatching { rec.register() }
                .getOrDefault(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
            publishIfChanged(buildSnapshot(ctx, initialCaps), forceLog = true)
        }

        if (deviceCallback == null) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val cb = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    refresh(ctx)
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    refresh(ctx)
                }
            }
            deviceCallback = cb
            runCatching { am?.registerAudioDeviceCallback(cb, mainHandler) }
        }

        if (settingsObserver == null) {
            val observer = object : ContentObserver(mainHandler) {
                override fun onChange(selfChange: Boolean) {
                    refresh(ctx)
                }
            }
            settingsObserver = observer
            runCatching {
                val cr = ctx.contentResolver
                Settings.Global.getUriFor(SETTING_AUDIO_PLATFORM_CAPS)?.let {
                    cr.registerContentObserver(it, false, observer)
                }
                Settings.Global.getUriFor(SETTING_EXTERNAL_SURROUND)?.let {
                    cr.registerContentObserver(it, false, observer)
                }
            }
        }
    }

    @Synchronized
    fun stopMonitoring() {
        runCatching { receiver?.unregister() }
        receiver = null
        val ctx = appContext
        deviceCallback?.let { cb ->
            runCatching {
                val am = ctx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                am?.unregisterAudioDeviceCallback(cb)
            }
        }
        deviceCallback = null
        settingsObserver?.let { obs ->
            runCatching { ctx?.contentResolver?.unregisterContentObserver(obs) }
        }
        settingsObserver = null
        onChangedCallback = null
    }

    fun refresh(context: Context? = appContext): Snapshot {
        val ctx = context?.applicationContext ?: return _snapshot.value
        val caps = runCatching {
            AudioCapabilities.getCapabilities(ctx, movieAudioAttributes, null)
        }.getOrDefault(AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
        val snap = buildSnapshot(ctx, caps)
        publishIfChanged(snap)
        return snap
    }

    private fun publishIfChanged(next: Snapshot, forceLog: Boolean = false) {
        val prev = _snapshot.value
        _snapshot.value = next
        val changed = prev.passthroughFormats != next.passthroughFormats ||
            prev.isHdmiConnected != next.isHdmiConnected ||
            prev.isBluetoothActive != next.isBluetoothActive ||
            prev.maxChannelCount != next.maxChannelCount ||
            prev.fireTvAtmosEnabled != next.fireTvAtmosEnabled ||
            prev.externalSurroundEnabled != next.externalSurroundEnabled
        if (changed || forceLog) {
            Log.i(
                TAG,
                "Audio caps updated: endpoint='${next.activeEndpointLabel}' " +
                    "hdmi=${next.isHdmiConnected} arc=${next.isArcOrEarc} bt=${next.isBluetoothActive} " +
                    "maxCh=${next.maxChannelCount} passthrough=${next.passthroughFormats.map { it.shortBadge }} " +
                    "decoders=${next.decoderFormats.map { it.shortBadge }} " +
                    "fireTvAtmos=${next.fireTvAtmosEnabled} extSurround=${next.externalSurroundEnabled}"
            )
            if (changed && !forceLog) {
                onChangedCallback?.invoke(next)
            }
        }
    }

    private fun buildSnapshot(ctx: Context, caps: AudioCapabilities): Snapshot {
        val fireTv = isAmazonFireTv()
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val outputs = runCatching { am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()

        var isHdmi = false
        var isArc = false
        var isBt = false
        val discoveredEncodings = linkedSetOf<Int>()
        var deviceMaxChannels = 2
        val activeLabels = mutableListOf<String>()

        for (dev in outputs) {
            val type = dev.type
            when (type) {
                AudioDeviceInfo.TYPE_HDMI -> {
                    isHdmi = true
                    activeLabels.add(dev.productName?.toString()?.takeIf { it.isNotBlank() } ?: "HDMI Audio")
                }
                AudioDeviceInfo.TYPE_HDMI_ARC -> {
                    isHdmi = true
                    isArc = true
                    activeLabels.add("HDMI ARC")
                }
                AudioDeviceInfo.TYPE_HDMI_EARC -> {
                    isHdmi = true
                    isArc = true
                    activeLabels.add("HDMI eARC")
                }
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> {
                    isBt = true
                    activeLabels.add(dev.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth Audio")
                }
                AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_AUX_LINE -> {
                    activeLabels.add("Optical / S/PDIF")
                }
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> {
                    activeLabels.add("USB Audio")
                }
            }
            if (type == AudioDeviceInfo.TYPE_HDMI ||
                type == AudioDeviceInfo.TYPE_HDMI_ARC ||
                type == AudioDeviceInfo.TYPE_HDMI_EARC ||
                type == AudioDeviceInfo.TYPE_LINE_DIGITAL
            ) {
                runCatching {
                    dev.encodings.forEach { discoveredEncodings.add(it) }
                    dev.channelCounts.maxOrNull()?.let { if (it > deviceMaxChannels) deviceMaxChannels = it }
                }
            }
        }

        // Amazon Fire TV documented global settings (Fire OS 6/7/8)
        val fireTvAtmos = readFireTvAtmosEnabled(ctx)
        val extSurround = readExternalSurroundEnabled(ctx)

        val passthrough = linkedSetOf<DolbyFormat>()
        fun checkAndAdd(encoding: Int, format: DolbyFormat) {
            if (caps.supportsEncoding(encoding) || encoding in discoveredEncodings) {
                passthrough.add(format)
                discoveredEncodings.add(encoding)
            }
        }
        // Bluetooth headphones cannot carry Dolby bitstream passthrough
        if (!isBt) {
            checkAndAdd(AudioFormat.ENCODING_AC3, DolbyFormat.AC3)
            checkAndAdd(AudioFormat.ENCODING_E_AC3, DolbyFormat.EAC3)
            checkAndAdd(AudioFormat.ENCODING_E_AC3_JOC, DolbyFormat.EAC3_JOC)
            checkAndAdd(AudioFormat.ENCODING_AC4, DolbyFormat.AC4)
            checkAndAdd(AudioFormat.ENCODING_DOLBY_TRUEHD, DolbyFormat.TRUEHD)
            if (fireTvAtmos == true && DolbyFormat.EAC3 in passthrough) {
                passthrough.add(DolbyFormat.EAC3_JOC)
            }
            if (extSurround == true && DolbyFormat.AC3 !in passthrough) {
                passthrough.add(DolbyFormat.AC3)
            }
        }

        val maxCh = maxOf(caps.maxChannelCount, deviceMaxChannels).coerceAtLeast(2)
        val endpointLabel = when {
            isArc && outputs.any { it.type == AudioDeviceInfo.TYPE_HDMI_EARC } -> "HDMI eARC"
            isArc -> "HDMI ARC"
            isHdmi -> activeLabels.firstOrNull { !it.contains("Bluetooth", true) } ?: "HDMI Output"
            isBt -> activeLabels.firstOrNull { it.contains("Bluetooth", true) } ?: "Bluetooth"
            activeLabels.isNotEmpty() -> activeLabels.first()
            else -> "Built-in TV Speakers"
        }

        val decoders = cachedDecoders ?: detectPlatformDolbyDecoders().also { cachedDecoders = it }
        val stereoOnly = maxCh <= 2 && passthrough.isEmpty()

        return Snapshot(
            isFireTv = fireTv,
            activeEndpointLabel = endpointLabel,
            isHdmiConnected = isHdmi,
            isArcOrEarc = isArc,
            isBluetoothActive = isBt,
            isStereoOnly = stereoOnly,
            maxChannelCount = maxCh,
            passthroughFormats = passthrough,
            decoderFormats = decoders,
            rawEncodings = discoveredEncodings.toList(),
            fireTvAtmosEnabled = fireTvAtmos,
            externalSurroundEnabled = extSurround,
            media3Caps = caps
        )
    }

    private fun detectPlatformDolbyDecoders(): Set<DolbyFormat> {
        val found = linkedSetOf<DolbyFormat>()
        runCatching {
            val list = MediaCodecList(MediaCodecList.ALL_CODECS)
            for (info in list.codecInfos) {
                if (info.isEncoder) continue
                for (type in info.supportedTypes) {
                    val mime = type.lowercase()
                    when (mime) {
                        MimeTypes.AUDIO_AC3, "audio/ac3" -> found.add(DolbyFormat.AC3)
                        MimeTypes.AUDIO_E_AC3, "audio/eac3" -> found.add(DolbyFormat.EAC3)
                        MimeTypes.AUDIO_E_AC3_JOC, "audio/eac3-joc" -> found.add(DolbyFormat.EAC3_JOC)
                        MimeTypes.AUDIO_AC4, "audio/ac4" -> found.add(DolbyFormat.AC4)
                        MimeTypes.AUDIO_TRUEHD, "audio/true-hd" -> found.add(DolbyFormat.TRUEHD)
                    }
                }
            }
        }
        return found
    }

    private fun readFireTvAtmosEnabled(ctx: Context): Boolean? = runCatching {
        val raw = Settings.Global.getString(ctx.contentResolver, SETTING_AUDIO_PLATFORM_CAPS)
            ?.takeIf { it.isNotBlank() } ?: return@runCatching null
        val json = JSONObject(raw)
        val caps = json.optJSONObject("audiocaps") ?: return@runCatching null
        val atmos = caps.optJSONObject("atmos") ?: return@runCatching null
        if (atmos.has("enabled")) atmos.optBoolean("enabled") else null
    }.getOrNull()

    private fun readExternalSurroundEnabled(ctx: Context): Boolean? = runCatching {
        val v = Settings.Global.getInt(ctx.contentResolver, SETTING_EXTERNAL_SURROUND, -1)
        when (v) {
            1 -> true
            0 -> false
            else -> null
        }
    }.getOrNull()
}
