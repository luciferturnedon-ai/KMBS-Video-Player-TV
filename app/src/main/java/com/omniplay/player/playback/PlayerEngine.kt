package com.omniplay.player.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.AssetFileDescriptor
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.audiofx.Equalizer as AndroidEqualizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes as Media3AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as Media3Item
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import android.media.AudioFormat
import android.util.Log
import androidx.media3.common.Format
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.io.IOException
import com.omniplay.player.data.AudioSettingsStore
import com.omniplay.player.data.DriveThumbnailLoader
import com.omniplay.player.data.EqualizerStore
import com.omniplay.player.data.GoogleDriveClient
import com.omniplay.player.data.GoogleDriveStore
import com.omniplay.player.data.GoogleOAuthClient
import com.omniplay.player.data.PlaybackHistoryStore
import com.omniplay.player.model.AspectMode
import com.omniplay.player.model.AudioOutputInfo
import com.omniplay.player.model.AudioOutputMode
import com.omniplay.player.model.AudioSettingsState
import com.omniplay.player.model.DecoderMode
import com.omniplay.player.model.DolbyFormat
import com.omniplay.player.model.EqualizerState
import com.omniplay.player.model.MediaItem
import com.omniplay.player.model.MediaKind
import com.omniplay.player.model.RepeatMode
import com.omniplay.player.model.TrackInfo
import com.omniplay.player.util.FormatUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.RendererDiscoverer
import org.videolan.libvlc.RendererItem
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.ArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

data class PlaybackUiState(
    val currentItem: MediaItem? = null,
    val queue: List<MediaItem> = emptyList(),
    val currentIndex: Int = -1,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val bufferingPercent: Int = 0,
    val statusNotice: String? = null,
    val errorMessage: String? = null,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val decoderMode: DecoderMode = DecoderMode.EXO,
    val aspectMode: AspectMode = AspectMode.FIT,
    val customAspectWidth: Float = 16f,
    val customAspectHeight: Float = 9f,
    val customScalePercent: Float = 100f,
    val cropWidthPercent: Float = 100f,
    val cropHeightPercent: Float = 100f,
    val audioDelayMs: Long = 0L,
    val audioOnlyMode: Boolean = false,
    val backgroundPlayEnabled: Boolean = true,
    val videoCodecBadge: String? = null,
    val audioTracks: List<TrackInfo> = emptyList(),
    val subtitleTracks: List<TrackInfo> = emptyList(),
    val mediaInfoLines: List<String> = emptyList(),
    val equalizer: EqualizerState = EqualizerState(),
    val audioSettings: AudioSettingsState = AudioSettingsState(),
    val audioOutputInfo: AudioOutputInfo = AudioOutputInfo(),
    val loopAMs: Long? = null,
    val loopBMs: Long? = null,
    val sleepRemainingSec: Long? = null,
    val sleepEndOfTrack: Boolean = false,
    val castDevices: List<String> = emptyList(),
    val activeCastName: String? = null
) {
    val usesExoPlayer: Boolean get() = decoderMode == DecoderMode.EXO
}

@OptIn(UnstableApi::class)
object PlayerEngine {
    private const val AUDIO_LOG_TAG = "KMBS-Dolby"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initLock = Any()

    // Dedicated executors keep native LibVLC work, hung-stream teardowns, Cast discovery, and disk IO off the UI thread.
    private val vlcExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "KMBS-TV-VLC").apply { priority = Thread.NORM_PRIORITY + 1 }
    }
    private val teardownPool = Executors.newCachedThreadPool { r ->
        Thread(r, "KMBS-TV-Teardown").apply { isDaemon = true }
    }
    private val castExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "KMBS-TV-Cast").apply { isDaemon = true }
    }
    private val ioExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "KMBS-TV-IO").apply { isDaemon = true }
    }

    private val loadGeneration = AtomicLong(0L)
    private val lastTrackRefreshMs = AtomicLong(0L)
    private val hasAudioFocus = AtomicBoolean(false)

    // Tracks decoder modes already tried for the current media item so auto-fallback never loops infinitely.
    private val triedFallbackModes = mutableSetOf<DecoderMode>()
    private var lastFallbackItemId: String? = null

    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var historyStore: PlaybackHistoryStore? = null
    @Volatile
    private var eqStore: EqualizerStore? = null
    @Volatile
    private var audioSettingsStore: AudioSettingsStore? = null

    // ===== Primary Engine: AndroidX Media3 ExoPlayer (Zero-copy SurfaceView 4K HDR / 1080p) =====
    private var exoPlayer: ExoPlayer? = null
    private var exoTrackSelector: DefaultTrackSelector? = null
    private var attachedExoView: PlayerView? = null
    private var exoLoudnessEnhancer: LoudnessEnhancer? = null
    private var exoEqualizer: AndroidEqualizer? = null
    private var exoExternalSubs = mutableListOf<Media3Item.SubtitleConfiguration>()
    private var exoHasRenderedFirstFrame = false
    private var exoHasVideoTrack = false
    private var exoFirstFrameWatchdog: Runnable? = null
    private var exoRetryCount = 0
    private var exoRetriedFromZero = false
    private var exoRetriedAuthRefresh = false
    private var exoRetriedPublicDriveFallback = false
    private var exoRetriedAudioPcmFallback = false
    @Volatile
    private var forceTempPcmFallback = false
    @Volatile
    private var manualAudioTrackOverrideItemId: String? = null
    @Volatile
    private var lastExoAudioFormat: Format? = null
    @Volatile
    private var lastExoAudioTrackConfig: AudioSink.AudioTrackConfig? = null
    @Volatile
    private var dolbyFallbackReason: String? = null
    @Volatile
    private var exoSinkUsesPcmOnly = false
    private var exoRetryRunnable: Runnable? = null
    private val sharedOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectionPool(ConnectionPool(4, 2, TimeUnit.MINUTES))
            .build()
    }
    @Volatile
    private var exoAudioDelayUs: Long = 0L
    @Volatile
    private var lastVideoWidth: Int = 1920
    @Volatile
    private var lastVideoHeight: Int = 1080
    @Volatile
    private var lastVideoPixelRatio: Float = 1f

    // ===== Fallback Engine: LibVLC 3.7.0 (lazy-loaded only when needed!) =====
    @Volatile
    private var _libVlc: LibVLC? = null
    @Volatile
    private var _mediaPlayer: MediaPlayer? = null
    private var currentPfd: ParcelFileDescriptor? = null
    private var currentAfd: AssetFileDescriptor? = null
    private var currentMedia: Media? = null
    @Volatile
    private var attachedVlcLayout: VLCVideoLayout? = null
    @Volatile
    private var cachedPresets: List<String> = emptyList()
    @Volatile
    private var cachedFrequencies: List<Float> = emptyList()

    private var originalQueue: List<MediaItem> = emptyList()
    @Volatile
    private var pendingResumeMs: Long = 0L
    @Volatile
    private var hasAppliedInitialResume: Boolean = false

    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var noisyReceiverRegistered = false

    private val rendererDiscoverers = mutableListOf<RendererDiscoverer>()
    private val rendererItems = mutableMapOf<String, RendererItem>()

    private var sleepDeadlineMs: Long? = null
    private val sleepTicker = object : Runnable {
        override fun run() {
            val deadline = sleepDeadlineMs ?: return
            val remainingSec = ((deadline - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
            if (remainingSec <= 0L) {
                sleepDeadlineMs = null
                _state.update { it.copy(sleepRemainingSec = null) }
                pause()
            } else {
                _state.update { it.copy(sleepRemainingSec = remainingSec) }
                mainHandler.postDelayed(this, 1000L)
            }
        }
    }

    // Periodic progress poll for ExoPlayer — updates ONLY decoupled positionMs flow (zero full-screen Compose recomposition!)
    private val exoProgressPoller = object : Runnable {
        override fun run() {
            val exo = exoPlayer ?: return
            if (exo.playbackState == Player.STATE_READY || exo.playbackState == Player.STATE_BUFFERING) {
                val pos = exo.currentPosition.coerceAtLeast(0L)
                _positionMs.value = pos
                val dur = exo.duration
                if (dur > 0L && dur != C.TIME_UNSET && dur != _state.value.durationMs) {
                    _state.update { it.copy(durationMs = dur) }
                }
                if (exo.playbackState == Player.STATE_BUFFERING) {
                    val pct = exo.bufferedPercentage.coerceIn(0, 100)
                    if (pct != _state.value.bufferingPercent) {
                        _state.update { it.copy(bufferingPercent = pct) }
                    }
                }
                val a = _state.value.loopAMs
                val b = _state.value.loopBMs
                if (a != null && b != null && pos >= b) {
                    exo.seekTo(a)
                }
            }
            if (exo.playWhenReady && exo.playbackState != Player.STATE_ENDED && exo.playbackState != Player.STATE_IDLE) {
                mainHandler.postDelayed(this, 500L)
            }
        }
    }

    private var openWatchdogRunnable: Runnable? = null

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    // Decoupled high-frequency position flow so seeking/playing NEVER recomposes the whole TV PlayerScreen!
    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val focusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                hasAudioFocus.set(false)
                pause()
            }
            AudioManager.AUDIOFOCUS_GAIN -> hasAudioFocus.set(true)
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                pause()
            }
        }
    }

    private val vlcOnlySchemes = setOf("smb", "ftp", "sftp", "nfs", "mms", "udp", "rtmp")
    private val vlcOnlyExtensions = setOf("rmvb", "rm", "divx", "xvid", "wmv", "asf", "flv", "f4v", "vob", "ogv", "ape", "wma", "mka")

    private fun shouldPreferVlc(item: MediaItem): Boolean {
        val scheme = runCatching { Uri.parse(item.uriString).scheme?.lowercase() }.getOrNull() ?: ""
        if (scheme in vlcOnlySchemes) return true
        val ext = item.extension.lowercase().ifBlank { FormatUtils.extractExtension(item.title) }
        return ext in vlcOnlyExtensions
    }

    fun initAsync(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (audioManager == null) {
            audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        }
        // Only load lightweight preferences on startup — do NOT eagerly boot native libvlc.so on TV launch!
        ioExecutor.execute {
            if (historyStore == null) historyStore = PlaybackHistoryStore(ctx)
            if (eqStore == null) {
                val store = EqualizerStore(ctx)
                eqStore = store
                val savedEq = store.load()
                _state.update { it.copy(equalizer = savedEq) }
            }
            if (audioSettingsStore == null) {
                val aStore = AudioSettingsStore(ctx)
                audioSettingsStore = aStore
                val savedAudio = aStore.load()
                _state.update { it.copy(audioSettings = savedAudio) }
            }
            DolbyAudioCapabilities.startMonitoring(ctx) { caps ->
                Log.i(AUDIO_LOG_TAG, "Endpoint changed — refreshing ExoPlayer audio state: ${caps.endpointSummary()}")
                _state.update { s ->
                    s.copy(audioOutputInfo = s.audioOutputInfo.copy(endpointSummary = caps.endpointSummary()))
                }
                mainHandler.post {
                    if (exoPlayer != null && _state.value.usesExoPlayer) {
                        val cur = _state.value.currentItem
                        if (cur != null && shouldUsePcmSink(caps, _state.value.audioSettings) != exoSinkUsesPcmOnly) {
                            rebuildExoForAudioChange(ctx, "Audio output changed (${caps.activeEndpointLabel})")
                        } else {
                            exoPlayer?.let { refreshExoTracks(it) }
                        }
                    }
                }
            }
            val initialCaps = DolbyAudioCapabilities.snapshot.value
            _state.update { s ->
                s.copy(audioOutputInfo = s.audioOutputInfo.copy(endpointSummary = initialCaps.endpointSummary()))
            }
        }
    }

    fun ensureInitialized(context: Context): LibVLC {
        val ctx = context.applicationContext
        appContext = ctx
        if (audioManager == null) {
            audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        }
        if (historyStore == null) historyStore = PlaybackHistoryStore(ctx)
        if (eqStore == null) {
            val store = EqualizerStore(ctx)
            eqStore = store
            _state.update { it.copy(equalizer = store.load()) }
        }
        return ensureVlcInitializedInternal(ctx)
    }

    private fun createConfiguredVlcPlayer(libVlc: LibVLC): MediaPlayer {
        val mp = MediaPlayer(libVlc)
        mp.setEventListener { event -> handleVlcEvent(event) }
        applyVlcEqualizerInternal(mp, _state.value.equalizer)
        return mp
    }

    private fun ensureVlcInitializedInternal(ctx: Context): LibVLC {
        _libVlc?.let { existing ->
            if (_mediaPlayer != null) return existing
        }
        synchronized(initLock) {
            if (_libVlc == null) {
                // Lean TV LibVLC options — no forced --drop-late-frames / --skip-frames / --audio-time-stretch overhead
                val options = arrayListOf(
                    "--avcodec-threads=0",
                    "--network-caching=3000",
                    "--file-caching=1500",
                    "--live-caching=2500",
                    "--http-reconnect",
                    "--ipv4-timeout=5000",
                    "--http-user-agent=KMBSVideoPlayerTV/2.0"
                )
                _libVlc = LibVLC(ctx, options)
            }
            if (_mediaPlayer == null) {
                _mediaPlayer = createConfiguredVlcPlayer(_libVlc!!)
                if (cachedPresets.isEmpty()) {
                    val pCount = runCatching { MediaPlayer.Equalizer.getPresetCount() }.getOrDefault(0)
                    cachedPresets = (0 until pCount).map { i ->
                        runCatching { MediaPlayer.Equalizer.getPresetName(i) }.getOrDefault("Preset $i")
                    }
                    val bCount = runCatching { MediaPlayer.Equalizer.getBandCount() }.getOrDefault(10)
                    cachedFrequencies = (0 until bCount).map { i ->
                        runCatching { MediaPlayer.Equalizer.getBandFrequency(i) }.getOrDefault(0f)
                    }
                }
            }
            return _libVlc!!
        }
    }

    private fun shouldUsePcmSink(
        caps: DolbyAudioCapabilities.Snapshot,
        settings: AudioSettingsState
    ): Boolean {
        if (forceTempPcmFallback) return true
        if (settings.compatibilityMode) return true
        if (settings.outputMode == AudioOutputMode.PCM) return true
        if (caps.isBluetoothActive) return true
        return false
    }

    private fun rebuildExoForAudioChange(ctx: Context, notice: String?) {
        val curItem = _state.value.currentItem
        val resumeMs = _positionMs.value.takeIf { it > 1_000L }
        val wasPlaying = _state.value.isPlaying
        Log.i(AUDIO_LOG_TAG, "Rebuilding ExoPlayer AudioSink: notice=$notice pcmOnly=${shouldUsePcmSink(DolbyAudioCapabilities.snapshot.value, _state.value.audioSettings)}")
        releaseExoAudioFx()
        attachedExoView?.player = null
        runCatching { exoPlayer?.release() }
        exoPlayer = null
        exoTrackSelector = null
        lastExoAudioTrackConfig = null
        if (curItem != null && _state.value.usesExoPlayer) {
            loadAndPlay(
                context = ctx,
                item = curItem,
                resetLoop = false,
                resumeOverrideMs = resumeMs,
                resetFallbackHistory = false,
                statusNotice = notice,
                forcedMode = DecoderMode.EXO
            )
            if (!wasPlaying) {
                mainHandler.postDelayed({ exoPlayer?.playWhenReady = false }, 250L)
            }
        }
    }

    private fun ensureExoPlayerOnMain(ctx: Context): ExoPlayer {
        exoPlayer?.let { return it }

        if (audioSettingsStore == null) {
            val aStore = AudioSettingsStore(ctx)
            audioSettingsStore = aStore
            _state.update { it.copy(audioSettings = aStore.load()) }
        }
        val caps = DolbyAudioCapabilities.refresh(ctx)
        val audioSettings = _state.value.audioSettings
        val usePcmOnly = shouldUsePcmSink(caps, audioSettings)
        exoSinkUsesPcmOnly = usePcmOnly

        val trackSelector = DefaultTrackSelector(ctx)
        exoTrackSelector = trackSelector

        val renderersFactory = object : DefaultRenderersFactory(ctx) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                val builder = if (usePcmOnly) {
                    // Explicit PCM compatibility mode: omit Context so Media3's internal HDMI receiver
                    // cannot re-enable compressed passthrough over TV speakers, Bluetooth, or fallback.
                    @Suppress("DEPRECATION")
                    DefaultAudioSink.Builder()
                        .setAudioCapabilities(AudioCapabilities(intArrayOf(AudioFormat.ENCODING_PCM_16BIT), 2))
                } else {
                    // Auto/Passthrough: pass Context so Media3 tracks real HDMI/ARC/eARC capabilities natively
                    DefaultAudioSink.Builder(context)
                }
                Log.i(
                    AUDIO_LOG_TAG,
                    "Building DefaultAudioSink mode=${audioSettings.outputMode} compat=${audioSettings.compatibilityMode} " +
                        "tempPcm=$forceTempPcmFallback usePcmOnly=$usePcmOnly endpoint='${caps.activeEndpointLabel}'"
                )
                return builder
                    .setEnableFloatOutput(enableFloatOutput && !usePcmOnly)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
            }

            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>
            ) {
                val offsetAudioRenderer = object : MediaCodecAudioRenderer(
                    context,
                    codecAdapterFactory,
                    mediaCodecSelector,
                    enableDecoderFallback,
                    eventHandler,
                    eventListener,
                    audioSink
                ) {
                    override fun getPositionUs(): Long {
                        // Negative exoAudioDelayUs hastens audio (audio plays earlier than video);
                        // positive exoAudioDelayUs delays audio (audio plays later than video).
                        return (super.getPositionUs() + exoAudioDelayUs).coerceAtLeast(0L)
                    }
                }
                out.add(offsetAudioRenderer)
            }
        }
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 12_000,
                /* maxBufferMs = */ 35_000,
                /* bufferForPlaybackMs = */ 1_500,
                /* bufferForPlaybackAfterRebufferMs = */ 3_000
            )
            .setTargetBufferBytes(28 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(8_000, false)
            .build()

        val exo = ExoPlayer.Builder(ctx, renderersFactory)
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                DolbyAudioCapabilities.movieAudioAttributes,
                /* handleAudioFocus = */ false
            )
            .setHandleAudioBecomingNoisy(false)
            .setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT)
            .build()

        exo.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                if (!_state.value.usesExoPlayer) return
                lastExoAudioFormat = format
                Log.i(
                    AUDIO_LOG_TAG,
                    "Audio input format: mime=${format.sampleMimeType} codecs=${format.codecs} " +
                        "ch=${format.channelCount} rate=${format.sampleRate} lang=${format.language} bitrate=${format.bitrate}"
                )
                refreshExoTracks(exo)
            }

            override fun onAudioTrackInitialized(
                eventTime: AnalyticsListener.EventTime,
                audioTrackConfig: AudioSink.AudioTrackConfig
            ) {
                if (!_state.value.usesExoPlayer) return
                lastExoAudioTrackConfig = audioTrackConfig
                val isCompressed = DolbyAudioCapabilities.isCompressedPassthroughEncoding(audioTrackConfig.encoding)
                val isDolbyPt = DolbyAudioCapabilities.isDolbyPassthroughEncoding(
                    audioTrackConfig.encoding,
                    lastExoAudioFormat?.sampleMimeType,
                    lastExoAudioFormat?.codecs
                )
                Log.i(
                    AUDIO_LOG_TAG,
                    "AudioTrack initialized: enc=${DolbyAudioCapabilities.encodingToShortName(audioTrackConfig.encoding)} " +
                        "(${audioTrackConfig.encoding}) rate=${audioTrackConfig.sampleRate} chCfg=${audioTrackConfig.channelConfig} " +
                        "compressed=$isCompressed dolbyPassthrough=$isDolbyPt offload=${audioTrackConfig.offload}"
                )
                if (isCompressed) {
                    // Never attach software DSP/EQ/boost over any compressed bitstream
                    releaseExoAudioFx()
                } else {
                    applyExoAudioFx(exo.audioSessionId, _state.value.equalizer)
                }
                refreshExoTracks(exo)
            }

            override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) {
                Log.w(AUDIO_LOG_TAG, "AudioSink error: ${audioSinkError.message}", audioSinkError)
                if (!_state.value.usesExoPlayer) return
                if (!exoSinkUsesPcmOnly && !exoRetriedAudioPcmFallback) {
                    exoRetriedAudioPcmFallback = true
                    forceTempPcmFallback = true
                    dolbyFallbackReason = "Passthrough failed (${audioSinkError.javaClass.simpleName}) — switched to PCM fallback"
                    mainHandler.post {
                        rebuildExoForAudioChange(ctx, "Audio passthrough unavailable — switched to PCM compatibility")
                    }
                }
            }

            override fun onAudioCodecError(eventTime: AnalyticsListener.EventTime, audioCodecError: Exception) {
                Log.w(AUDIO_LOG_TAG, "AudioCodec error: ${audioCodecError.message}", audioCodecError)
                if (!_state.value.usesExoPlayer) return
                if (!exoRetriedAudioPcmFallback) {
                    exoRetriedAudioPcmFallback = true
                    dolbyFallbackReason = "Audio decoder error (${audioCodecError.javaClass.simpleName}) — trying compatible track"
                    mainHandler.post {
                        trySelectCompatibleFallbackAudioTrack(exo)
                    }
                }
            }
        })

        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (!_state.value.usesExoPlayer) return
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        val pct = exo.bufferedPercentage.coerceIn(0, 100)
                        if (pct > 0) cancelOpenWatchdog()
                        _state.update { it.copy(isBuffering = true, bufferingPercent = pct, errorMessage = null) }
                        scheduleExoProgressPolling()
                    }
                    Player.STATE_READY -> {
                        cancelOpenWatchdog()
                        val dur = exo.duration.takeIf { it > 0L && it != C.TIME_UNSET } ?: _state.value.durationMs
                        _state.update {
                            it.copy(
                                isBuffering = false,
                                bufferingPercent = 100,
                                isPlaying = exo.playWhenReady,
                                statusNotice = null,
                                errorMessage = null,
                                durationMs = dur
                            )
                        }
                        if (!hasAppliedInitialResume && pendingResumeMs > 2_000L && dur > 0L && pendingResumeMs < dur - 5_000L) {
                            hasAppliedInitialResume = true
                            exo.seekTo(pendingResumeMs)
                            _positionMs.value = pendingResumeMs
                        }
                        applyExoAudioFx(exo.audioSessionId, _state.value.equalizer)
                        attachedExoView?.let { v -> applyExoAspectInternal(v, _state.value) }
                        scheduleExoProgressPolling()
                        if (exoHasVideoTrack && !exoHasRenderedFirstFrame && !_state.value.audioOnlyMode) {
                            startExoFirstFrameWatchdog(loadGeneration.get())
                        }
                    }
                    Player.STATE_ENDED -> {
                        cancelOpenWatchdog()
                        cancelExoFirstFrameWatchdog()
                        stopExoProgressPolling()
                        val dur = _state.value.durationMs
                        _state.update { it.copy(isPlaying = false, isBuffering = false) }
                        if (dur > 0L) saveCurrentProgressAsync(dur)
                        val s = _state.value
                        if (s.queue.size > 1 || s.repeatMode != RepeatMode.OFF || s.sleepEndOfTrack) {
                            playNext(appContext, fromEndOfTrack = true)
                        }
                    }
                    Player.STATE_IDLE -> {
                        cancelExoFirstFrameWatchdog()
                        stopExoProgressPolling()
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!_state.value.usesExoPlayer) return
                _state.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) {
                    scheduleExoProgressPolling()
                }
            }

            override fun onRenderedFirstFrame() {
                if (!_state.value.usesExoPlayer) return
                exoHasRenderedFirstFrame = true
                cancelExoFirstFrameWatchdog()
                cancelOpenWatchdog()
                attachedExoView?.let { v -> applyExoAspectInternal(v, _state.value) }
                _state.update { it.copy(isBuffering = false, statusNotice = null) }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (!_state.value.usesExoPlayer) return
                if (videoSize.width > 0 && videoSize.height > 0) {
                    exoHasVideoTrack = true
                    lastVideoWidth = videoSize.width
                    lastVideoHeight = videoSize.height
                    lastVideoPixelRatio = if (videoSize.pixelWidthHeightRatio > 0f) videoSize.pixelWidthHeightRatio else 1f
                    attachedExoView?.let { v ->
                        mainHandler.post { applyExoAspectInternal(v, _state.value) }
                    }
                    val resLabel = "${videoSize.width}×${videoSize.height}"
                    val curBadge = _state.value.videoCodecBadge
                    if (curBadge == null || !curBadge.contains(resLabel)) {
                        refreshExoTracks(exo)
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (!_state.value.usesExoPlayer) return
                val videoGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
                exoHasVideoTrack = videoGroups.isNotEmpty()
                refreshExoTracks(exo, tracks)

                // Crucial TV guard: if a video track exists in the container (e.g. 4K 10-bit profile)
                // but ALL video tracks are unsupported / exceed TV decoder caps, don't leave a blank screen!
                if (videoGroups.isNotEmpty() && !_state.value.audioOnlyMode) {
                    val hasAnySupportedVideo = videoGroups.any { group ->
                        (0 until group.length).any { idx ->
                            group.getTrackSupport(idx) == C.FORMAT_HANDLED ||
                                group.getTrackSupport(idx) == C.FORMAT_EXCEEDS_CAPABILITIES
                        }
                    }
                    val allStrictlyUnsupported = videoGroups.all { group ->
                        (0 until group.length).all { idx ->
                            group.getTrackSupport(idx) == C.FORMAT_UNSUPPORTED_TYPE ||
                                group.getTrackSupport(idx) == C.FORMAT_UNSUPPORTED_SUBTYPE
                        }
                    }
                    if (!hasAnySupportedVideo || allStrictlyUnsupported) {
                        cancelExoFirstFrameWatchdog()
                        cancelOpenWatchdog()
                        _state.update {
                            it.copy(
                                statusNotice = "Video codec may be unsupported by EXO 4K — switch decoder manually if needed."
                            )
                        }
                    }
                }
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (!_state.value.usesExoPlayer) return
                applyExoAudioFx(audioSessionId, _state.value.equalizer)
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!_state.value.usesExoPlayer) return
                cancelOpenWatchdog()
                cancelExoFirstFrameWatchdog()
                stopExoProgressPolling()

                val curItem = _state.value.currentItem
                val cause = error.cause
                val httpEx = cause as? HttpDataSource.InvalidResponseCodeException
                val httpCode = httpEx?.responseCode
                val driveReason = if (httpEx != null) extractDriveErrorReason(httpEx) else null
                val causeDetail = describeExoError(error)
                val gen = loadGeneration.get()

                // Auto-recover fatal passthrough / AudioTrack errors to PCM compatibility on the SAME EXO 4K engine
                val isFatalAudioSinkError = error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED
                if (isFatalAudioSinkError && !exoSinkUsesPcmOnly && !exoRetriedAudioPcmFallback && curItem != null) {
                    val ctx = appContext
                    if (ctx != null) {
                        exoRetriedAudioPcmFallback = true
                        forceTempPcmFallback = true
                        dolbyFallbackReason = "Audio passthrough failed (${error.errorCodeName}) — switched to PCM fallback"
                        Log.w(AUDIO_LOG_TAG, "Fatal audio sink error ${error.errorCodeName}: triggering PCM fallback")
                        mainHandler.post {
                            if (loadGeneration.get() == gen && _state.value.usesExoPlayer) {
                                rebuildExoForAudioChange(ctx, "Audio passthrough unavailable — switched to PCM compatibility")
                            }
                        }
                        return
                    }
                }

                if (httpCode == 403 || httpCode == 429) {
                    DriveThumbnailLoader.pauseAfterQuotaError(60_000L)
                }

                // Auto-recover HTTP 416 (Range Not Satisfiable when resuming) once from 0 on the SAME EXO 4K engine
                if (httpCode == 416 && curItem != null && !exoRetriedFromZero) {
                    exoRetriedFromZero = true
                    pendingResumeMs = 0L
                    _state.update { it.copy(isBuffering = true, statusNotice = "Refreshing Google Drive stream from start…", errorMessage = null) }
                    mainHandler.post {
                        if (loadGeneration.get() == gen) playWithExoOnMain(appContext ?: return@post, curItem, gen, forceFromStart = true)
                    }
                    return
                }

                // Auto-refresh expired Google OAuth token once on HTTP 401 (SAME EXO 4K engine!)
                if (httpCode == 401 && curItem != null && curItem.id.startsWith("gdrive_") && !exoRetriedAuthRefresh) {
                    val ctx = appContext
                    if (ctx != null && GoogleDriveStore(ctx).refreshToken.isNotBlank()) {
                        exoRetriedAuthRefresh = true
                        _state.update { it.copy(isBuffering = true, statusNotice = "Refreshing Google sign-in token…", errorMessage = null) }
                        ioExecutor.execute {
                            val fresh = GoogleOAuthClient.getValidAccessTokenBlocking(GoogleDriveStore(ctx), forceRefresh = true)
                            if (fresh.isNotBlank() && loadGeneration.get() == gen) {
                                val updated = resolveFreshDriveItem(ctx, curItem, forceToken = fresh)
                                mainHandler.post {
                                    if (loadGeneration.get() == gen && _state.value.usesExoPlayer) {
                                        playWithExoOnMain(ctx, updated, gen)
                                    }
                                }
                            } else if (loadGeneration.get() == gen) {
                                _state.update {
                                    it.copy(
                                        isPlaying = false,
                                        isBuffering = false,
                                        statusNotice = null,
                                        errorMessage = "Google sign-in expired — open Google Drive tab and sign in again."
                                    )
                                }
                            }
                        }
                        return
                    }
                }

                // Auto-retry transient Google Drive rate limits / socket drops up to 2 times on the SAME EXO 4K engine (never switches engines!)
                val isRateLimit = httpCode == 429 ||
                    driveReason == "userRateLimitExceeded" ||
                    driveReason == "rateLimitExceeded" ||
                    (httpCode == 403 && causeDetail.contains("rate", ignoreCase = true))
                val isTransientDriveError = httpCode == 429 || httpCode == 408 ||
                    (httpCode != null && httpCode in 500..504) ||
                    isRateLimit ||
                    (cause is IOException && httpCode == null)
                if (isTransientDriveError && curItem != null && exoRetryCount < 2) {
                    exoRetryCount++
                    val attempt = exoRetryCount
                    val delayMs = attempt * 2_500L
                    val resumeAt = _positionMs.value.takeIf { it > 2_000L }
                    _state.update {
                        it.copy(
                            isBuffering = true,
                            statusNotice = "Google Drive busy ($causeDetail) — retrying $attempt/2…",
                            errorMessage = null
                        )
                    }
                    cancelExoRetry()
                    val r = Runnable {
                        if (loadGeneration.get() == gen && _state.value.usesExoPlayer) {
                            if (resumeAt != null) pendingResumeMs = resumeAt
                            playWithExoOnMain(appContext ?: return@Runnable, curItem, gen)
                        }
                    }
                    exoRetryRunnable = r
                    mainHandler.postDelayed(r, delayMs)
                    return
                }

                // If Google Drive API v3 returned HTTP 403 (e.g. API key rate/project limit), try ONE direct
                // public download fallback on the SAME EXO 4K engine (never switches decoder engines!).
                val isHardPermissionBlock = driveReason == "cannotDownloadFile" || driveReason == "insufficientFilePermissions"
                if (httpCode == 403 &&
                    !isHardPermissionBlock &&
                    curItem != null &&
                    curItem.uriString.contains("googleapis.com/drive/v3/files/") &&
                    !exoRetriedPublicDriveFallback
                ) {
                    val fileId = GoogleDriveClient.extractDriveId(curItem.uriString)
                        ?: curItem.id.removePrefix("gdrive_").takeIf { curItem.id.startsWith("gdrive_") }
                    if (!fileId.isNullOrBlank()) {
                        exoRetriedPublicDriveFallback = true
                        val fallbackItem = curItem.copy(
                            uriString = GoogleDriveClient.buildPublicDownloadUrl(fileId),
                            vlcOptions = curItem.vlcOptions.filterNot { it.startsWith(":http-header=Authorization:", true) }
                        )
                        _state.update {
                            it.copy(
                                isBuffering = true,
                                statusNotice = "Drive API returned 403 — trying direct download route on EXO 4K…",
                                errorMessage = null
                            )
                        }
                        mainHandler.post {
                            if (loadGeneration.get() == gen && _state.value.usesExoPlayer) {
                                playWithExoOnMain(appContext ?: return@post, fallbackItem, gen)
                            }
                        }
                        return
                    }
                }

                _state.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        statusNotice = null,
                        errorMessage = "EXO 4K could not play this file ($causeDetail). Tap Retry, Next, or switch decoder engine manually below."
                    )
                }
            }
        })

        exoPlayer = exo
        attachedExoView?.let { view ->
            view.player = exo
            applyExoAspectInternal(view, _state.value)
        }
        return exo
    }

    private fun releaseExoAudioFx() {
        runCatching { exoLoudnessEnhancer?.release() }
        exoLoudnessEnhancer = null
        runCatching { exoEqualizer?.release() }
        exoEqualizer = null
    }

    private fun applyExoAudioFx(audioSessionId: Int, eqState: EqualizerState) {
        if (audioSessionId <= 0 || audioSessionId == C.AUDIO_SESSION_ID_UNSET) return
        // Keep compressed bitstreams bit-exact: never attach PCM DSP effects while passthrough is active
        val activeEnc = lastExoAudioTrackConfig?.encoding ?: 0
        if (DolbyAudioCapabilities.isCompressedPassthroughEncoding(activeEnc)) {
            releaseExoAudioFx()
            return
        }
        // Only attach DSP effects when actually needed — zero overhead at default 100% / EQ off!
        if (eqState.volumeBoostPercent > 100) {
            runCatching {
                val enhancer = exoLoudnessEnhancer ?: LoudnessEnhancer(audioSessionId).also {
                    exoLoudnessEnhancer = it
                }
                val boostRatio = ((eqState.volumeBoostPercent - 100) / 100f).coerceIn(0f, 1f)
                // Up to +12 dB (1200 mB) clean loudness boost
                enhancer.setTargetGain((boostRatio * 1200f).toInt())
                enhancer.enabled = true
            }
        } else {
            runCatching { exoLoudnessEnhancer?.enabled = false }
        }

        if (eqState.enabled) {
            runCatching {
                val eq = exoEqualizer ?: AndroidEqualizer(0, audioSessionId).also {
                    exoEqualizer = it
                }
                val bandCount = eq.numberOfBands.toInt()
                val range = eq.bandLevelRange
                val minMb = range.getOrNull(0)?.toInt() ?: -1500
                val maxMb = range.getOrNull(1)?.toInt() ?: 1500
                for (i in 0 until bandCount) {
                    val userIndex = ((i.toFloat() / bandCount.coerceAtLeast(1)) * eqState.bands.size).toInt()
                        .coerceIn(0, (eqState.bands.size - 1).coerceAtLeast(0))
                    val db = eqState.bands.getOrElse(userIndex) { 0f } + eqState.preAmp
                    val mb = (db * 100f).toInt().coerceIn(minMb, maxMb)
                    eq.setBandLevel(i.toShort(), mb.toShort())
                }
                eq.enabled = true
            }
        } else {
            runCatching { exoEqualizer?.enabled = false }
        }
    }

    private fun scheduleExoProgressPolling() {
        mainHandler.removeCallbacks(exoProgressPoller)
        mainHandler.post(exoProgressPoller)
    }

    private fun stopExoProgressPolling() {
        mainHandler.removeCallbacks(exoProgressPoller)
    }

    private fun cancelExoFirstFrameWatchdog() {
        exoFirstFrameWatchdog?.let { mainHandler.removeCallbacks(it) }
        exoFirstFrameWatchdog = null
    }

    private fun cancelExoRetry() {
        exoRetryRunnable?.let { mainHandler.removeCallbacks(it) }
        exoRetryRunnable = null
    }

    private fun extractDriveErrorReason(ex: HttpDataSource.InvalidResponseCodeException): String? {
        val body = runCatching { String(ex.responseBody, Charsets.UTF_8) }.getOrNull().orEmpty()
        if (body.isBlank()) return null
        return GoogleDriveClient.parseDriveError(body, ex.responseCode).first
    }

    private fun describeExoError(error: PlaybackException): String {
        val cause = error.cause
        if (cause is HttpDataSource.InvalidResponseCodeException) {
            val code = cause.responseCode
            val body = runCatching { String(cause.responseBody, Charsets.UTF_8) }.getOrNull().orEmpty()
            val (reason, parsedHint) = if (body.isNotBlank() && body.trimStart().startsWith("{")) {
                GoogleDriveClient.parseDriveError(body, code)
            } else {
                null to ""
            }
            val hint = parsedHint.ifBlank {
                when (code) {
                    401 -> "Sign-in token expired — reconnect Google Drive"
                    403 -> "Forbidden / Google Drive rate limit or download quota"
                    404 -> "File not found or no access"
                    416 -> "Invalid byte range on resume"
                    429 -> "Too many requests — Google Drive throttled"
                    in 500..504 -> "Google Drive server busy"
                    else -> cause.responseMessage ?: "HTTP error"
                }
            }
            return if (reason != null) "HTTP $code [$reason]: $hint" else "HTTP $code: $hint"
        }
        val shortCode = error.errorCodeName.replace("ERROR_CODE_", "").replace("_", " ").lowercase()
        val detail = cause?.message?.takeIf { it.isNotBlank() }
        return if (detail != null) "$shortCode — $detail" else shortCode
    }

    private fun startExoFirstFrameWatchdog(gen: Long) {
        cancelExoFirstFrameWatchdog()
        val r = Runnable {
            if (loadGeneration.get() == gen &&
                _state.value.usesExoPlayer &&
                exoHasVideoTrack &&
                !exoHasRenderedFirstFrame &&
                !_state.value.audioOnlyMode &&
                _state.value.errorMessage == null
            ) {
                _state.update {
                    it.copy(
                        statusNotice = "Still buffering video frame on ${_state.value.decoderMode.label} — tap decoder pill to switch manually."
                    )
                }
            }
        }
        exoFirstFrameWatchdog = r
        mainHandler.postDelayed(r, 12_000L)
    }

    private fun formatAudioCodecLabel(mimeType: String?, codecs: String?): String {
        return when (DolbyAudioCapabilities.matchDolbyFormat(mimeType, codecs)) {
            DolbyFormat.EAC3_JOC -> "E-AC-3 JOC (Dolby Digital Plus)"
            DolbyFormat.EAC3 -> "E-AC-3 (Dolby Digital Plus)"
            DolbyFormat.AC3 -> "AC-3 (Dolby Digital)"
            DolbyFormat.AC4 -> "AC-4 (Dolby AC-4)"
            DolbyFormat.TRUEHD -> "Dolby TrueHD"
            null -> mimeType?.substringAfter("/")?.uppercase() ?: codecs?.uppercase() ?: "Audio"
        }
    }

    private fun scoreAudioTrack(
        fmt: Format,
        exoSupport: Int,
        caps: DolbyAudioCapabilities.Snapshot,
        settings: AudioSettingsState,
        usePcmOnly: Boolean
    ): Triple<Boolean, String, Int> {
        val dolby = DolbyAudioCapabilities.matchDolbyFormat(fmt.sampleMimeType, fmt.codecs)
        val isAtmos = DolbyAudioCapabilities.isAtmosStream(fmt.sampleMimeType, fmt.codecs, fmt.label)
        val canPassthrough = !usePcmOnly && caps.supportsPassthroughFor(fmt.sampleMimeType, fmt.channelCount, fmt.sampleRate, fmt.codecs)
        val canDecode = caps.supportsDecodeFor(fmt.sampleMimeType, fmt.codecs) || exoSupport == C.FORMAT_HANDLED

        val compatible = when {
            exoSupport == C.FORMAT_UNSUPPORTED_SUBTYPE || exoSupport == C.FORMAT_UNSUPPORTED_TYPE -> false
            canPassthrough -> true
            canDecode && exoSupport == C.FORMAT_HANDLED -> true
            dolby != null && !canPassthrough && !canDecode -> false
            else -> exoSupport == C.FORMAT_HANDLED
        }

        val note = when {
            !compatible -> "Unsupported"
            canPassthrough && settings.outputMode != AudioOutputMode.PCM -> if (isAtmos) "Passthrough (Atmos)" else "Passthrough"
            usePcmOnly || dolby == null -> if (fmt.channelCount > 2 && caps.isStereoOnly) "Downmix PCM" else "PCM"
            canDecode -> "Decode → PCM"
            else -> "Compatible"
        }

        var score = 0
        if (compatible) score += 10_000
        val prefLang = settings.preferredLanguage.trim().lowercase()
        val trackLang = fmt.language?.trim()?.lowercase().orEmpty()
        if (prefLang.isNotEmpty() && trackLang.startsWith(prefLang)) score += 2_000

        // Quality preference tailored to actual endpoint compatibility
        val formatScore = when {
            isAtmos && canPassthrough && !usePcmOnly -> 900
            dolby == DolbyFormat.TRUEHD && canPassthrough && !usePcmOnly -> 850
            dolby == DolbyFormat.EAC3_JOC && canPassthrough && !usePcmOnly -> 820
            dolby == DolbyFormat.AC4 && canPassthrough && !usePcmOnly -> 780
            dolby == DolbyFormat.EAC3 && canPassthrough && !usePcmOnly -> 740
            dolby == DolbyFormat.AC3 && canPassthrough && !usePcmOnly -> 680
            // When outputting PCM (TV speakers / Bluetooth / PCM mode), prefer clean native non-Dolby or decoded PCM
            dolby == null && compatible -> 620
            dolby == DolbyFormat.AC3 && canDecode -> 560
            dolby == DolbyFormat.EAC3 && canDecode -> 550
            isAtmos && canDecode -> 540
            else -> 400
        }
        score += formatScore
        val chBonus = fmt.channelCount.coerceIn(0, caps.maxChannelCount.coerceAtLeast(2)) * 20
        score += chBonus
        return Triple(compatible, note, score)
    }

    private fun trySelectCompatibleFallbackAudioTrack(exo: ExoPlayer) {
        val selector = exoTrackSelector ?: return
        val caps = DolbyAudioCapabilities.snapshot.value
        val settings = _state.value.audioSettings
        val fallbackBest = mutableListOf<Pair<Int, Triple<Int, Int, Int>>>() // score to (gIdx, tIdx, encodedId)
        exo.currentTracks.groups.forEachIndexed { gIdx, group ->
            if (group.type != C.TRACK_TYPE_AUDIO) return@forEachIndexed
            for (tIdx in 0 until group.length) {
                val fmt = group.getTrackFormat(tIdx)
                val (ok, _, score) = scoreAudioTrack(fmt, group.getTrackSupport(tIdx), caps, settings, true)
                if (ok && !group.isTrackSelected(tIdx)) {
                    fallbackBest.add(score to Triple(gIdx, tIdx, (gIdx shl 16) or tIdx))
                }
            }
        }
        val best = fallbackBest.maxByOrNull { it.first }?.second
        if (best != null) {
            val group = exo.currentTracks.groups.getOrNull(best.first) ?: return
            Log.i(AUDIO_LOG_TAG, "Falling back to compatible audio track id=${best.third}")
            selector.parameters = selector.buildUponParameters()
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .addOverride(TrackSelectionOverride(group.mediaTrackGroup, best.second))
                .build()
            refreshExoTracks(exo)
        } else {
            // Last resort: switch AudioSink to PCM compatibility
            val ctx = appContext ?: return
            forceTempPcmFallback = true
            rebuildExoForAudioChange(ctx, "Audio decoder fallback — switched to PCM compatibility")
        }
    }

    private fun refreshExoTracks(exo: ExoPlayer, tracksOverride: Tracks? = null) {
        val tracks = tracksOverride ?: exo.currentTracks
        val caps = DolbyAudioCapabilities.snapshot.value
        val audioSettings = _state.value.audioSettings
        val usePcmOnly = exoSinkUsesPcmOnly || shouldUsePcmSink(caps, audioSettings)
        val audioList = mutableListOf<TrackInfo>()
        val subList = mutableListOf<TrackInfo>()
        val infoLines = mutableListOf<String>()

        val curItem = _state.value.currentItem
        if (curItem != null) {
            infoLines.add("Format: ${curItem.formatBadge}")
            if (curItem.sizeBytes > 0L) infoLines.add("Size: ${FormatUtils.formatSize(curItem.sizeBytes)}")
        }
        infoLines.add("Engine: Media3 ExoPlayer (Zero-Copy SurfaceView)")

        var badge: String? = null
        var selectedAudioFmt: Format? = null
        var bestAutoCandidate: Triple<Int, Int, Int>? = null // score to (gIdx, tIdx)
        var selectedAudioScore = Int.MIN_VALUE
        var selectedAudioCompatible = true

        tracks.groups.forEachIndexed { gIdx, group ->
            for (tIdx in 0 until group.length) {
                val fmt = group.getTrackFormat(tIdx)
                val selected = group.isTrackSelected(tIdx)
                val encodedId = (gIdx shl 16) or tIdx
                when (group.type) {
                    C.TRACK_TYPE_VIDEO -> {
                        val codec = fmt.sampleMimeType?.substringAfter("/")?.uppercase() ?: fmt.codecs ?: "VIDEO"
                        val fps = if (fmt.frameRate > 0f) String.format(" %.2f fps", fmt.frameRate) else ""
                        val supportLabel = when (group.getTrackSupport(tIdx)) {
                            C.FORMAT_HANDLED -> "HW"
                            C.FORMAT_EXCEEDS_CAPABILITIES -> "Exceeds Caps"
                            else -> "Unsupported"
                        }
                        if (fmt.width > 0 && fmt.height > 0) {
                            infoLines.add("Video: $codec • ${fmt.width}×${fmt.height}$fps ($supportLabel)")
                            if (selected || badge == null) {
                                val shortRes = when {
                                    fmt.height >= 2160 -> "4K"
                                    fmt.height >= 1440 -> "2K"
                                    fmt.height >= 1080 -> "1080p"
                                    fmt.height >= 720 -> "720p"
                                    else -> "${fmt.width}×${fmt.height}"
                                }
                                badge = "$shortRes $codec"
                            }
                        }
                    }
                    C.TRACK_TYPE_AUDIO -> {
                        val lang = fmt.language?.uppercase()?.takeIf { it.isNotBlank() }
                        val isAtmos = DolbyAudioCapabilities.isAtmosStream(fmt.sampleMimeType, fmt.codecs, fmt.label)
                        val (compatible, compatNote, score) = scoreAudioTrack(
                            fmt,
                            group.getTrackSupport(tIdx),
                            caps,
                            audioSettings,
                            usePcmOnly
                        )
                        val codecShort = when (DolbyAudioCapabilities.matchDolbyFormat(fmt.sampleMimeType, fmt.codecs)) {
                            DolbyFormat.EAC3_JOC -> "DD+ Atmos"
                            DolbyFormat.EAC3 -> if (isAtmos) "DD+ Atmos" else "DD+"
                            DolbyFormat.AC3 -> "DD (AC-3)"
                            DolbyFormat.AC4 -> if (isAtmos) "AC-4 Atmos" else "AC-4"
                            DolbyFormat.TRUEHD -> if (isAtmos) "TrueHD Atmos" else "TrueHD"
                            null -> fmt.sampleMimeType?.substringAfter("/")?.uppercase() ?: "Audio"
                        }
                        val chText = if (fmt.channelCount > 0) "${fmt.channelCount}ch" else ""
                        val label = fmt.label?.takeIf { it.isNotBlank() }
                            ?: listOfNotNull(lang, codecShort, chText.takeIf { it.isNotEmpty() }).joinToString(" • ")

                        audioList.add(
                            TrackInfo(
                                id = encodedId,
                                name = label,
                                isSelected = selected,
                                mimeType = fmt.sampleMimeType,
                                language = lang,
                                channelCount = fmt.channelCount.coerceAtLeast(0),
                                sampleRateHz = fmt.sampleRate.coerceAtLeast(0),
                                bitrate = fmt.bitrate.coerceAtLeast(0),
                                isAtmosCandidate = isAtmos,
                                isCompatible = compatible,
                                compatibilityNote = compatNote,
                                qualityScore = score
                            )
                        )
                        if (selected) {
                            selectedAudioFmt = fmt
                            selectedAudioScore = score
                            selectedAudioCompatible = compatible
                        }
                        if (compatible && (bestAutoCandidate == null || score > bestAutoCandidate!!.first)) {
                            bestAutoCandidate = Triple(score, gIdx, tIdx)
                        }
                    }
                    C.TRACK_TYPE_TEXT -> {
                        val lang = fmt.language?.uppercase()?.takeIf { it.isNotBlank() } ?: ""
                        val label = fmt.label?.takeIf { it.isNotBlank() } ?: if (lang.isNotEmpty()) lang else "Subtitle ${subList.size + 1}"
                        subList.add(TrackInfo(encodedId, label, selected))
                    }
                }
            }
        }

        // Intelligent automatic audio track selection (only if user didn't manually pick a track for this item)
        val curItemId = curItem?.id
        if (audioSettings.autoTrackSelection &&
            manualAudioTrackOverrideItemId != curItemId &&
            bestAutoCandidate != null &&
            audioList.size > 1 &&
            (!selectedAudioCompatible || bestAutoCandidate!!.first > selectedAudioScore + 100)
        ) {
            val target = bestAutoCandidate!!
            val group = tracks.groups.getOrNull(target.second)
            val selector = exoTrackSelector
            if (group != null && selector != null && !group.isTrackSelected(target.third)) {
                Log.i(AUDIO_LOG_TAG, "Auto-selecting best compatible audio track g=${target.second} t=${target.third} score=${target.first}")
                selector.parameters = selector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .addOverride(TrackSelectionOverride(group.mediaTrackGroup, target.third))
                    .build()
                return
            }
        }

        val activeFmt = selectedAudioFmt ?: lastExoAudioFormat
        val trackCfg = lastExoAudioTrackConfig
        val actualEnc = trackCfg?.encoding ?: 0
        val audioTrackReady = actualEnc != 0
        val passthroughActive = DolbyAudioCapabilities.isDolbyPassthroughEncoding(
            actualEnc,
            activeFmt?.sampleMimeType,
            activeFmt?.codecs
        )
        val compressedActive = DolbyAudioCapabilities.isCompressedPassthroughEncoding(actualEnc)
        val dolbyStreamFmt = DolbyAudioCapabilities.matchDolbyFormat(activeFmt?.sampleMimeType, activeFmt?.codecs)
        val streamAtmos = DolbyAudioCapabilities.isAtmosStream(activeFmt?.sampleMimeType, activeFmt?.codecs, activeFmt?.label)

        // Strictly verify Dolby & Atmos indicators ONLY after AudioTrack initializes (actualEnc != 0).
        // Atmos requires genuine Atmos-capable AudioTrack encoding — never fires for plain AC-3/E-AC-3!
        val ddVerified = audioTrackReady && (
            actualEnc == AudioFormat.ENCODING_AC3 ||
                (dolbyStreamFmt == DolbyFormat.AC3 && caps.supportsDecodeFor(activeFmt?.sampleMimeType, activeFmt?.codecs))
            )
        val ddpVerified = audioTrackReady && (
            actualEnc == AudioFormat.ENCODING_E_AC3 ||
                actualEnc == AudioFormat.ENCODING_E_AC3_JOC ||
                ((dolbyStreamFmt == DolbyFormat.EAC3 || dolbyStreamFmt == DolbyFormat.EAC3_JOC) &&
                    caps.supportsDecodeFor(activeFmt?.sampleMimeType, activeFmt?.codecs))
            )
        val trueHdVerified = audioTrackReady &&
            (dolbyStreamFmt == DolbyFormat.TRUEHD || actualEnc == AudioFormat.ENCODING_DOLBY_TRUEHD) &&
            passthroughActive
        val ac4Verified = audioTrackReady && (
            actualEnc == AudioFormat.ENCODING_AC4 ||
                (dolbyStreamFmt == DolbyFormat.AC4 && caps.supportsDecodeFor(activeFmt?.sampleMimeType, activeFmt?.codecs))
            )
        val atmosVerified = audioTrackReady && streamAtmos && (
            actualEnc == AudioFormat.ENCODING_E_AC3_JOC ||
                (actualEnc == AudioFormat.ENCODING_DOLBY_TRUEHD && caps.isArcOrEarc) ||
                actualEnc == AudioFormat.ENCODING_DOLBY_MAT
            )

        val fallbackReason = dolbyFallbackReason ?: when {
            audioSettings.outputMode == AudioOutputMode.PASSTHROUGH && !passthroughActive && dolbyStreamFmt != null ->
                caps.passthroughUnavailableReason(activeFmt?.sampleMimeType, activeFmt?.codecs)
            audioSettings.compatibilityMode ->
                "Audio Compatibility Mode enabled (forcing PCM output)"
            forceTempPcmFallback ->
                "Temporary PCM fallback active after passthrough/decoder error"
            else -> null
        }

        val effectiveOutputLabel = when {
            passthroughActive -> "HDMI Passthrough (${DolbyAudioCapabilities.encodingToShortName(actualEnc)})"
            compressedActive -> "Compressed Bitstream (${DolbyAudioCapabilities.encodingToShortName(actualEnc)})"
            actualEnc == AudioFormat.ENCODING_PCM_16BIT || actualEnc == AudioFormat.ENCODING_PCM_FLOAT -> {
                if (dolbyStreamFmt != null) "Decoded → PCM (${DolbyAudioCapabilities.encodingToShortName(actualEnc)})"
                else "PCM Output (${DolbyAudioCapabilities.encodingToShortName(actualEnc)})"
            }
            usePcmOnly -> "PCM Compatibility"
            else -> "Waiting for AudioTrack…"
        }

        val audioInfo = AudioOutputInfo(
            codecLabel = formatAudioCodecLabel(activeFmt?.sampleMimeType, activeFmt?.codecs),
            mimeType = activeFmt?.sampleMimeType,
            language = activeFmt?.language?.uppercase()?.takeIf { it.isNotBlank() },
            channelCount = activeFmt?.channelCount?.takeIf { it > 0 } ?: 0,
            sampleRateHz = trackCfg?.sampleRate?.takeIf { it > 0 } ?: activeFmt?.sampleRate?.takeIf { it > 0 } ?: 0,
            bitrate = activeFmt?.bitrate?.takeIf { it > 0 } ?: 0,
            outputMode = audioSettings.outputMode,
            effectiveOutputLabel = effectiveOutputLabel,
            audioTrackEncoding = actualEnc,
            audioTrackEncodingLabel = DolbyAudioCapabilities.encodingToLabel(actualEnc),
            isPassthroughActive = passthroughActive,
            isDolbyDigitalVerified = ddVerified,
            isDolbyDigitalPlusVerified = ddpVerified,
            isDolbyTrueHdVerified = trueHdVerified,
            isDolbyAc4Verified = ac4Verified,
            isDolbyAtmosVerified = atmosVerified,
            isStreamAtmosCandidate = streamAtmos,
            endpointSummary = caps.endpointSummary(),
            fallbackReason = fallbackReason
        )

        if (activeFmt != null) {
            infoLines.add("Audio: ${audioInfo.codecLabel} • ${audioInfo.channelLabel}${if (audioInfo.sampleRateHz > 0) " • ${audioInfo.sampleRateHz / 1000} kHz" else ""}${audioInfo.language?.let { " • $it" }.orEmpty()}")
            infoLines.add("Audio Output: ${audioInfo.effectiveOutputLabel} [${audioSettings.outputMode.label}]")
            infoLines.add("Passthrough: ${if (audioInfo.isPassthroughActive) "ACTIVE" else "Inactive"}")
            if (fallbackReason != null) infoLines.add("Audio Note: $fallbackReason")
        }
        infoLines.addAll(caps.diagnosticLines())

        _state.update {
            it.copy(
                videoCodecBadge = badge ?: it.videoCodecBadge,
                audioTracks = audioList.sortedByDescending { t -> t.qualityScore },
                subtitleTracks = subList,
                mediaInfoLines = infoLines.distinct(),
                audioOutputInfo = audioInfo
            )
        }
    }

    fun attachExoPlayerView(view: PlayerView) {
        if (attachedExoView === view) return
        attachedExoView = view
        val exo = exoPlayer
        if (exo != null) {
            view.player = exo
            applyExoAspectInternal(view, _state.value)
        }
    }

    fun detachExoPlayerView(view: PlayerView? = null) {
        if (view == null || attachedExoView === view) {
            attachedExoView?.player = null
            attachedExoView = null
        }
    }

    fun attachVideoLayout(layout: VLCVideoLayout) {
        if (attachedVlcLayout === layout) return
        attachedVlcLayout = layout
        val mp = _mediaPlayer
        if (mp != null) {
            attachVideoLayoutOnMain(layout, mp)
        } else if (!_state.value.usesExoPlayer) {
            val ctx = appContext ?: return
            vlcExecutor.execute {
                ensureVlcInitializedInternal(ctx)
                val readyMp = _mediaPlayer ?: return@execute
                mainHandler.post {
                    if (attachedVlcLayout === layout) {
                        attachVideoLayoutOnMain(layout, readyMp)
                    }
                }
            }
        }
    }

    private fun attachVideoLayoutOnMain(layout: VLCVideoLayout, mp: MediaPlayer) {
        runCatching {
            if (!mp.vlcVout.areViewsAttached()) {
                mp.attachViews(layout, null, true, false)
            }
        }
    }

    fun detachVideoLayout(layout: VLCVideoLayout? = null) {
        if (layout == null || attachedVlcLayout === layout) {
            attachedVlcLayout = null
            runCatching { _mediaPlayer?.detachViews() }
        }
    }

    fun getPresetNames(context: Context): List<String> {
        if (cachedPresets.isNotEmpty()) return cachedPresets
        return listOf("Flat", "Bass Boost", "Cinema", "Dialogue", "Music")
    }

    fun getBandFrequencies(): List<Float> {
        if (cachedFrequencies.isNotEmpty()) return cachedFrequencies
        return listOf(60f, 170f, 310f, 600f, 1000f, 3000f, 6000f, 12000f, 14000f, 16000f)
    }

    fun playQueue(
        context: Context,
        items: List<MediaItem>,
        startIndex: Int = 0,
        shuffle: Boolean = false
    ) {
        if (items.isEmpty()) return
        val ctx = context.applicationContext
        appContext = ctx
        originalQueue = items
        val queue = if (shuffle) {
            val chosen = items.getOrNull(startIndex)
            val rest = items.filterIndexed { i, _ -> i != startIndex }.shuffled(Random.Default)
            if (chosen != null && startIndex in items.indices) listOf(chosen) + rest else items.shuffled(Random.Default)
        } else {
            items
        }
        val idx = if (shuffle) 0 else startIndex.coerceIn(queue.indices)
        _state.update {
            it.copy(
                queue = queue,
                currentIndex = idx,
                shuffleEnabled = shuffle
            )
        }
        loadAndPlay(ctx, queue[idx], resetLoop = true, resetFallbackHistory = true)
    }

    fun updateQueueMetadata(resolvedItems: List<MediaItem>) {
        if (resolvedItems.isEmpty()) return
        val byUri = resolvedItems.associateBy { it.uriString }
        originalQueue = originalQueue.map { existing ->
            val r = byUri[existing.uriString] ?: return@map existing
            existing.copy(
                title = r.title.ifBlank { existing.title },
                extension = r.extension.ifBlank { existing.extension },
                mimeType = r.mimeType ?: existing.mimeType,
                kind = r.kind,
                sourceLabel = r.sourceLabel ?: existing.sourceLabel
            )
        }
        _state.update { cur ->
            val updatedQueue = cur.queue.map { existing ->
                val r = byUri[existing.uriString] ?: return@map existing
                existing.copy(
                    title = r.title.ifBlank { existing.title },
                    extension = r.extension.ifBlank { existing.extension },
                    mimeType = r.mimeType ?: existing.mimeType,
                    kind = r.kind,
                    sourceLabel = r.sourceLabel ?: existing.sourceLabel
                )
            }
            val updatedCurrent = cur.currentItem?.let { c ->
                val r = byUri[c.uriString] ?: return@let c
                c.copy(
                    title = r.title.ifBlank { c.title },
                    extension = r.extension.ifBlank { c.extension },
                    mimeType = r.mimeType ?: c.mimeType,
                    kind = r.kind,
                    sourceLabel = r.sourceLabel ?: c.sourceLabel
                )
            }
            cur.copy(queue = updatedQueue, currentItem = updatedCurrent)
        }
    }

    fun playSingle(context: Context, item: MediaItem) {
        playQueue(context, listOf(item), 0, shuffle = false)
    }

    fun jumpToQueueIndex(context: Context, index: Int) {
        val q = _state.value.queue
        if (index !in q.indices) return
        saveCurrentProgressAsync()
        _state.update { it.copy(currentIndex = index) }
        loadAndPlay(context.applicationContext, q[index], resetLoop = true, resetFallbackHistory = true)
    }

    fun removeFromQueue(index: Int) {
        val cur = _state.value
        if (index !in cur.queue.indices) return
        val newQueue = cur.queue.toMutableList().apply { removeAt(index) }
        val newIdx = when {
            newQueue.isEmpty() -> -1
            index < cur.currentIndex -> cur.currentIndex - 1
            index == cur.currentIndex -> cur.currentIndex.coerceAtMost(newQueue.lastIndex)
            else -> cur.currentIndex
        }
        _state.update { it.copy(queue = newQueue, currentIndex = newIdx) }
    }

    fun toggleShuffle() {
        val cur = _state.value
        val nextShuffle = !cur.shuffleEnabled
        val currentItem = cur.currentItem
        if (cur.queue.size <= 1) {
            _state.update { it.copy(shuffleEnabled = nextShuffle) }
            return
        }
        val newQueue = if (nextShuffle) {
            val rest = cur.queue.filter { it.uriString != currentItem?.uriString }.shuffled(Random.Default)
            if (currentItem != null) listOf(currentItem) + rest else cur.queue.shuffled(Random.Default)
        } else {
            if (originalQueue.isNotEmpty()) originalQueue else cur.queue
        }
        val newIdx = currentItem?.let { item ->
            newQueue.indexOfFirst { it.uriString == item.uriString }.takeIf { it >= 0 }
        } ?: 0
        _state.update { it.copy(shuffleEnabled = nextShuffle, queue = newQueue, currentIndex = newIdx) }
    }

    fun shuffleQueueNow() {
        val cur = _state.value
        if (cur.queue.size <= 1) return
        val currentItem = cur.currentItem
        val rest = cur.queue.filter { it.uriString != currentItem?.uriString }.shuffled(Random.Default)
        val newQueue = if (currentItem != null) listOf(currentItem) + rest else cur.queue.shuffled(Random.Default)
        _state.update { it.copy(shuffleEnabled = true, queue = newQueue, currentIndex = 0) }
    }

    fun cycleRepeatMode() {
        val modes = RepeatMode.entries
        val next = modes[(modes.indexOf(_state.value.repeatMode) + 1) % modes.size]
        _state.update { it.copy(repeatMode = next) }
    }

    fun playNext(context: Context? = appContext, fromEndOfTrack: Boolean = false) {
        val ctx = context?.applicationContext ?: return
        val cur = _state.value
        if (cur.queue.isEmpty()) return

        if (fromEndOfTrack && cur.sleepEndOfTrack) {
            _state.update { it.copy(sleepEndOfTrack = false) }
            pause()
            return
        }

        if (fromEndOfTrack && cur.repeatMode == RepeatMode.ONE) {
            seekTo(0L)
            play()
            return
        }

        val nextIdx = cur.currentIndex + 1
        if (nextIdx < cur.queue.size) {
            saveCurrentProgressAsync()
            _state.update { it.copy(currentIndex = nextIdx) }
            loadAndPlay(ctx, cur.queue[nextIdx], resetLoop = true, resetFallbackHistory = true)
        } else if (cur.repeatMode == RepeatMode.ALL && cur.queue.isNotEmpty()) {
            saveCurrentProgressAsync()
            _state.update { it.copy(currentIndex = 0) }
            loadAndPlay(ctx, cur.queue[0], resetLoop = true, resetFallbackHistory = true)
        }
    }

    fun playPrevious(context: Context? = appContext) {
        val ctx = context?.applicationContext ?: return
        val cur = _state.value
        if (cur.queue.isEmpty()) return
        if (_positionMs.value > 4_000L) {
            seekTo(0L)
            return
        }
        val prevIdx = if (cur.currentIndex - 1 >= 0) cur.currentIndex - 1 else cur.queue.lastIndex
        saveCurrentProgressAsync()
        _state.update { it.copy(currentIndex = prevIdx) }
        loadAndPlay(ctx, cur.queue[prevIdx], resetLoop = true, resetFallbackHistory = true)
    }

    private fun isCloudDriveUri(uriString: String): Boolean {
        return uriString.contains("com.google.android.apps.docs", ignoreCase = true) ||
            uriString.contains("drive.google.com", ignoreCase = true) ||
            uriString.contains("drive.usercontent.google.com", ignoreCase = true) ||
            uriString.contains("googleapis.com/drive", ignoreCase = true)
    }

    private fun cancelOpenWatchdog() {
        openWatchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        openWatchdogRunnable = null
    }

    private fun startOpenWatchdog(gen: Long) {
        cancelOpenWatchdog()
        val r = Runnable {
            if (loadGeneration.get() == gen && !_state.value.isPlaying && _state.value.errorMessage == null) {
                _state.update {
                    it.copy(
                        isBuffering = false,
                        statusNotice = null,
                        errorMessage = "Timed out loading on ${_state.value.decoderMode.label}. Tap Retry, Next, or switch decoder engine manually."
                    )
                }
            }
        }
        openWatchdogRunnable = r
        mainHandler.postDelayed(r, 60_000L)
    }

    private fun releaseVlcMediaObjects(media: Media?, afd: AssetFileDescriptor?, pfd: ParcelFileDescriptor?) {
        runCatching { media?.release() }
        runCatching { afd?.close() }
        runCatching { pfd?.close() }
    }

    private fun stopOrRecoverVlcPlayer(libVlc: LibVLC): MediaPlayer {
        val oldMp = _mediaPlayer
        val oldMedia = currentMedia
        val oldAfd = currentAfd
        val oldPfd = currentPfd
        currentMedia = null
        currentAfd = null
        currentPfd = null

        if (oldMp == null) {
            releaseVlcMediaObjects(oldMedia, oldAfd, oldPfd)
            val created = createConfiguredVlcPlayer(libVlc)
            _mediaPlayer = created
            reattachVlcLayout(created)
            return created
        }

        val stopFuture = teardownPool.submit {
            runCatching { oldMp.stop() }
            releaseVlcMediaObjects(oldMedia, oldAfd, oldPfd)
        }

        return try {
            stopFuture.get(3500L, TimeUnit.MILLISECONDS)
            oldMp
        } catch (_: Exception) {
            runCatching { oldMp.setEventListener(null) }
            val freshMp = createConfiguredVlcPlayer(libVlc)
            _mediaPlayer = freshMp
            reattachVlcLayout(freshMp, detachOld = oldMp)
            _state.update { it.copy(statusNotice = "Recovered hung stream — loading next video…") }
            freshMp
        }
    }

    private fun reattachVlcLayout(newMp: MediaPlayer, detachOld: MediaPlayer? = null) {
        val layout = attachedVlcLayout ?: return
        mainHandler.post {
            runCatching { detachOld?.detachViews() }
            if (attachedVlcLayout === layout && _mediaPlayer === newMp) {
                runCatching {
                    if (!newMp.vlcVout.areViewsAttached()) {
                        newMp.attachViews(layout, null, true, false)
                    }
                }
            }
        }
    }

    private fun stopInactiveEngineFor(targetIsExo: Boolean) {
        if (targetIsExo) {
            // Stop LibVLC asynchronously if it was ever instantiated
            if (_mediaPlayer != null) {
                vlcExecutor.execute {
                    val oldMp = _mediaPlayer
                    val oldMedia = currentMedia
                    val oldAfd = currentAfd
                    val oldPfd = currentPfd
                    currentMedia = null
                    currentAfd = null
                    currentPfd = null
                    teardownPool.submit {
                        runCatching { oldMp?.stop() }
                        releaseVlcMediaObjects(oldMedia, oldAfd, oldPfd)
                    }
                }
            }
        } else {
            // Stop ExoPlayer immediately on main thread so it releases its MediaCodec + SurfaceView plane!
            cancelExoFirstFrameWatchdog()
            stopExoProgressPolling()
            exoPlayer?.let { exo ->
                runCatching {
                    exo.stop()
                    exo.clearMediaItems()
                }
            }
        }
    }

    private fun loadAndPlay(
        context: Context,
        item: MediaItem,
        resetLoop: Boolean = false,
        resumeOverrideMs: Long? = null,
        resetFallbackHistory: Boolean = false,
        statusNotice: String? = null,
        forcedMode: DecoderMode? = null
    ) {
        val gen = loadGeneration.incrementAndGet()
        mainHandler.post { cancelExoRetry() }
        exoRetryCount = 0
        exoRetriedFromZero = false
        exoRetriedAuthRefresh = false
        exoRetriedPublicDriveFallback = false

        if (resetFallbackHistory || lastFallbackItemId != item.id) {
            lastFallbackItemId = item.id
            synchronized(triedFallbackModes) { triedFallbackModes.clear() }
            exoExternalSubs.clear()
            exoRetriedAudioPcmFallback = false
            forceTempPcmFallback = false
            manualAudioTrackOverrideItemId = null
            dolbyFallbackReason = null
            lastExoAudioFormat = null
            lastExoAudioTrackConfig = null
        }

        // Strictly honor the user's selected decoder engine — never switch automatically during playback or buffering!
        val activeMode = forcedMode ?: _state.value.decoderMode
        synchronized(triedFallbackModes) { triedFallbackModes.add(activeMode) }

        val initialPos = resumeOverrideMs ?: 0L
        _positionMs.value = initialPos
        exoHasRenderedFirstFrame = false
        exoHasVideoTrack = item.kind != MediaKind.AUDIO && !_state.value.audioOnlyMode

        _state.update {
            it.copy(
                currentItem = item,
                decoderMode = activeMode,
                isBuffering = true,
                bufferingPercent = 0,
                statusNotice = statusNotice,
                errorMessage = null,
                durationMs = item.durationMs,
                videoCodecBadge = null,
                audioTracks = emptyList(),
                subtitleTracks = emptyList(),
                mediaInfoLines = emptyList(),
                loopAMs = if (resetLoop) null else it.loopAMs,
                loopBMs = if (resetLoop) null else it.loopBMs
            )
        }

        mainHandler.post { startOpenWatchdog(gen) }
        PlaybackService.ensureStarted(context)
        if (!hasAudioFocus.get()) {
            mainHandler.post { requestAudioFocusAndReceiver(context) }
        }

        // Resolve resume position and refresh any expired Google OAuth token off the main thread
        ioExecutor.execute {
            if (historyStore == null) historyStore = PlaybackHistoryStore(context)
            val savedPos = resumeOverrideMs ?: (historyStore?.getPosition(item.uriString) ?: 0L)
            pendingResumeMs = savedPos
            hasAppliedInitialResume = false
            val resolvedItem = if (item.id.startsWith("gdrive_")) resolveFreshDriveItem(context, item) else item
            if (loadGeneration.get() != gen) return@execute

            if (activeMode == DecoderMode.EXO) {
                mainHandler.post {
                    if (loadGeneration.get() != gen) return@post
                    stopInactiveEngineFor(targetIsExo = true)
                    playWithExoOnMain(context, resolvedItem, gen)
                }
            } else {
                mainHandler.post { stopInactiveEngineFor(targetIsExo = false) }
                playWithVlcAsync(context, resolvedItem, activeMode, gen)
            }
        }
    }

    private fun resolveFreshDriveItem(context: Context, item: MediaItem, forceToken: String? = null): MediaItem {
        val store = GoogleDriveStore(context)
        val freshToken = forceToken ?: if (store.refreshToken.isNotBlank() && store.oauthClientId.isNotBlank()) {
            GoogleOAuthClient.getValidAccessTokenBlocking(store)
        } else {
            store.accessToken
        }
        val fileId = item.id.removePrefix("gdrive_").takeIf { item.id.startsWith("gdrive_") }
            ?: GoogleDriveClient.extractDriveId(item.uriString)
            ?: return item
        if (freshToken.isBlank()) return item
        val cleanedOpts = item.vlcOptions.filterNot { it.startsWith(":http-header=Authorization:", true) }
        return item.copy(
            uriString = GoogleDriveClient.buildStreamUrl(fileId, accessToken = freshToken, apiKey = store.apiKey),
            vlcOptions = cleanedOpts + ":http-header=Authorization: Bearer $freshToken"
        )
    }

    private fun extractHttpHeaders(item: MediaItem): Map<String, String> {
        val headers = mutableMapOf<String, String>()
        item.vlcOptions.forEach { opt ->
            if (opt.startsWith(":http-header=")) {
                val kv = opt.removePrefix(":http-header=")
                val colonIdx = kv.indexOf(':')
                if (colonIdx > 0) {
                    val k = kv.substring(0, colonIdx).trim()
                    val v = kv.substring(colonIdx + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) headers[k] = v
                }
            }
        }
        return headers
    }

    private fun playWithExoOnMain(context: Context, item: MediaItem, gen: Long, forceFromStart: Boolean = false) {
        if (loadGeneration.get() != gen) return
        val exo = ensureExoPlayerOnMain(context)

        // Cleanly stop & clear the previous stream so its HTTP/2 socket is released before opening the next Drive video
        runCatching {
            exo.stop()
            exo.clearMediaItems()
        }

        exoTrackSelector?.let { selector ->
            selector.parameters = selector.buildUponParameters()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, _state.value.audioOnlyMode)
                .clearOverrides()
                .build()
        }

        val httpHeaders = extractHttpHeaders(item)
        val okHttpFactory = OkHttpDataSource.Factory(sharedOkHttpClient)
            .setUserAgent("Mozilla/5.0 (Linux; Android 12; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
            .apply {
                if (httpHeaders.isNotEmpty()) setDefaultRequestProperties(httpHeaders)
            }
        val dataSourceFactory = DefaultDataSource.Factory(context, okHttpFactory)
        val driveLoadErrorPolicy = object : DefaultLoadErrorHandlingPolicy(5) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val ex = loadErrorInfo.exception
                if (ex is HttpDataSource.InvalidResponseCodeException) {
                    val code = ex.responseCode
                    if (code == 429 || code == 408 || code in 500..504) {
                        return (loadErrorInfo.errorCount * 1500L).coerceAtMost(6000L)
                    }
                    // Fail fast on permanent HTTP errors (401/403/404/416) so onPlayerError shows the real reason or retries from 0
                    if (code == 401 || code == 403 || code == 404 || code == 416) {
                        return C.TIME_UNSET
                    }
                }
                return super.getRetryDelayMsFor(loadErrorInfo)
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
            .setLoadErrorHandlingPolicy(driveLoadErrorPolicy)

        val uri = Uri.parse(item.uriString)
        val builder = Media3Item.Builder().setUri(uri)
        if (exoExternalSubs.isNotEmpty()) {
            builder.setSubtitleConfigurations(exoExternalSubs)
        }
        val mimeHint = when (item.extension.lowercase()) {
            "mkv", "mka" -> MimeTypes.VIDEO_MATROSKA
            "mp4", "m4v" -> MimeTypes.VIDEO_MP4
            "mov" -> MimeTypes.VIDEO_MP4
            "webm" -> MimeTypes.VIDEO_WEBM
            "ts", "m2ts", "mts" -> MimeTypes.VIDEO_MP2T
            "avi" -> MimeTypes.VIDEO_AVI
            "m3u8" -> MimeTypes.APPLICATION_M3U8
            "mpd" -> MimeTypes.APPLICATION_MPD
            "ism", "isml" -> MimeTypes.APPLICATION_SS
            "mp3" -> MimeTypes.AUDIO_MPEG
            "flac" -> MimeTypes.AUDIO_FLAC
            "aac" -> MimeTypes.AUDIO_AAC
            "opus" -> MimeTypes.AUDIO_OPUS
            "ogg" -> MimeTypes.AUDIO_OGG
            "wav" -> MimeTypes.AUDIO_WAV
            else -> item.mimeType?.takeIf { it.startsWith("video/") || it.startsWith("audio/") }
        }
        if (mimeHint != null) builder.setMimeType(mimeHint)

        val mediaSource = mediaSourceFactory.createMediaSource(builder.build())
        attachedExoView?.let { view ->
            if (view.player !== exo) view.player = exo
            applyExoAspectInternal(view, _state.value)
        }

        val validResume = !forceFromStart && pendingResumeMs > 2_000L &&
            (item.durationMs <= 0L || pendingResumeMs < item.durationMs - 5_000L)
        exo.setMediaSource(mediaSource, /* startPositionMs = */ if (validResume) pendingResumeMs else C.TIME_UNSET)
        if (validResume) {
            hasAppliedInitialResume = true
            _positionMs.value = pendingResumeMs
        }
        exo.playbackParameters = PlaybackParameters(_state.value.playbackSpeed)
        exo.prepare()
        exo.playWhenReady = true
        scheduleExoProgressPolling()
    }

    private fun playWithVlcAsync(context: Context, item: MediaItem, mode: DecoderMode, gen: Long) {
        vlcExecutor.execute {
            if (loadGeneration.get() != gen) return@execute

            val libVlc = ensureVlcInitializedInternal(context)
            val mp = stopOrRecoverVlcPlayer(libVlc)
            if (loadGeneration.get() != gen) return@execute

            // Ensure VLC surface layout is attached once user/fallback enters VLC mode
            attachedVlcLayout?.let { layout ->
                mainHandler.post {
                    if (attachedVlcLayout === layout && _mediaPlayer === mp) {
                        attachVideoLayoutOnMain(layout, mp)
                    }
                }
            }

            val uri = Uri.parse(item.uriString)
            var openedPfd: ParcelFileDescriptor? = null
            var openedAfd: AssetFileDescriptor? = null
            val media: Media? = try {
                when {
                    FormatUtils.isNetworkScheme(item.uriString) || uri.scheme == "file" -> Media(libVlc, uri)
                    else -> {
                        val afd = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r") }.getOrNull()
                        if (afd != null) {
                            openedAfd = afd
                            Media(libVlc, afd)
                        } else {
                            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                            openedPfd = pfd
                            if (pfd != null) Media(libVlc, pfd.fileDescriptor) else Media(libVlc, uri)
                        }
                    }
                }
            } catch (e: Exception) {
                runCatching { openedAfd?.close() }
                runCatching { openedPfd?.close() }
                if (loadGeneration.get() == gen) {
                    mainHandler.post { cancelOpenWatchdog() }
                    _state.update {
                        it.copy(
                            isBuffering = false,
                            isPlaying = false,
                            statusNotice = null,
                            errorMessage = "Unable to open media: ${e.message ?: "Access denied or cloud file unavailable"}"
                        )
                    }
                }
                return@execute
            }

            if (media == null || loadGeneration.get() != gen) {
                releaseVlcMediaObjects(media, openedAfd, openedPfd)
                return@execute
            }

            currentAfd = openedAfd
            currentPfd = openedPfd
            currentMedia = media

            val snapshot = _state.value
            val isDriveOrNet = isCloudDriveUri(item.uriString) || FormatUtils.isNetworkScheme(item.uriString)

            if (isDriveOrNet) {
                media.addOption(":network-caching=3500")
                media.addOption(":file-caching=1500")
                media.addOption(":live-caching=2500")
                media.addOption(":http-reconnect")
                media.addOption(":ipv4-timeout=5000")
            } else {
                media.addOption(":network-caching=2000")
                media.addOption(":file-caching=1500")
            }

            // Clean per-mode VLC options — NO duplicate :codec= bug!
            when (mode) {
                DecoderMode.HW_PLUS, DecoderMode.EXO -> {
                    media.setHWDecoderEnabled(true, true)
                    media.addOption(":mediacodec-dr")
                }
                DecoderMode.HW -> {
                    media.setHWDecoderEnabled(true, false)
                    media.addOption(":no-mediacodec-dr")
                }
                DecoderMode.HW_JNI -> {
                    // Add :codec= directly WITHOUT calling setHWDecoderEnabled first so mediacodec_ndk is NOT prepended!
                    media.addOption(":codec=mediacodec_jni,all")
                    media.addOption(":no-mediacodec-dr")
                }
                DecoderMode.SW -> {
                    media.setHWDecoderEnabled(false, false)
                    media.addOption(":avcodec-threads=0")
                    media.addOption(":avcodec-skiploopfilter=1")
                }
            }

            if (snapshot.audioOnlyMode) {
                media.addOption(":no-video")
            }
            item.vlcOptions.forEach { media.addOption(it) }

            if (loadGeneration.get() != gen) {
                releaseVlcMediaObjects(currentMedia, currentAfd, currentPfd)
                currentMedia = null
                currentAfd = null
                currentPfd = null
                return@execute
            }

            mp.media = media
            mp.rate = snapshot.playbackSpeed
            mp.audioDelay = snapshot.audioDelayMs * 1000L
            applyVlcAspectAndScaleInternal(mp, snapshot)
            mp.volume = snapshot.equalizer.volumeBoostPercent.coerceIn(0, 200)
            mp.play()
        }
    }

    private fun tryAutoDecoderFallback(notice: String? = null): Boolean {
        val ctx = appContext ?: return false
        val item = _state.value.currentItem ?: return false
        val order = listOf(DecoderMode.EXO, DecoderMode.HW_PLUS, DecoderMode.HW, DecoderMode.HW_JNI, DecoderMode.SW)
        val nextMode = synchronized(triedFallbackModes) {
            order.firstOrNull { it !in triedFallbackModes }
        } ?: return false

        val msg = notice ?: "Switching to ${nextMode.label} for TV compatibility…"
        _state.update { it.copy(decoderMode = nextMode, statusNotice = msg) }
        loadAndPlay(
            context = ctx,
            item = item,
            resetLoop = false,
            resumeOverrideMs = _positionMs.value,
            resetFallbackHistory = false,
            statusNotice = msg,
            forcedMode = nextMode
        )
        return true
    }

    fun reloadCurrent(context: Context = appContext!!) {
        val item = _state.value.currentItem ?: return
        loadAndPlay(context.applicationContext, item, resetLoop = false, resumeOverrideMs = _positionMs.value, resetFallbackHistory = false)
    }

    fun cycleDecoderMode(context: Context) {
        val modes = DecoderMode.entries
        val next = modes[(modes.indexOf(_state.value.decoderMode) + 1) % modes.size]
        setDecoderMode(context, next)
    }

    fun togglePlayPause() {
        val ctx = appContext
        if (_state.value.usesExoPlayer) {
            mainHandler.post {
                val exo = exoPlayer ?: return@post
                if (exo.isPlaying || exo.playWhenReady) {
                    saveCurrentProgressAsync()
                    exo.pause()
                } else {
                    if (ctx != null && !hasAudioFocus.get()) requestAudioFocusAndReceiver(ctx)
                    exo.play()
                }
            }
            return
        }
        vlcExecutor.execute {
            val mp = _mediaPlayer ?: return@execute
            if (mp.isPlaying) {
                saveCurrentProgressAsync()
                runCatching { mp.pause() }
            } else {
                if (ctx != null && !hasAudioFocus.get()) {
                    mainHandler.post { requestAudioFocusAndReceiver(ctx) }
                }
                runCatching { mp.play() }
            }
        }
    }

    fun play() {
        val ctx = appContext
        if (ctx != null && !hasAudioFocus.get()) {
            mainHandler.post { requestAudioFocusAndReceiver(ctx) }
        }
        if (_state.value.usesExoPlayer) {
            mainHandler.post { exoPlayer?.play() }
            return
        }
        vlcExecutor.execute { runCatching { _mediaPlayer?.play() } }
    }

    fun pause() {
        saveCurrentProgressAsync()
        if (_state.value.usesExoPlayer) {
            mainHandler.post { exoPlayer?.pause() }
            return
        }
        vlcExecutor.execute { runCatching { _mediaPlayer?.pause() } }
    }

    fun stop() {
        loadGeneration.incrementAndGet()
        mainHandler.post {
            cancelOpenWatchdog()
            cancelExoFirstFrameWatchdog()
            cancelExoRetry()
            stopExoProgressPolling()
            exoPlayer?.let { exo ->
                runCatching { exo.stop(); exo.clearMediaItems() }
            }
        }
        saveCurrentProgressAsync()
        clearSleepTimer()
        hasAudioFocus.set(false)
        _state.update { it.copy(isPlaying = false, isBuffering = false, bufferingPercent = 0, statusNotice = null) }
        if (_mediaPlayer != null) {
            vlcExecutor.execute {
                val libVlc = _libVlc
                if (libVlc != null) {
                    stopOrRecoverVlcPlayer(libVlc)
                } else {
                    releaseVlcMediaObjects(currentMedia, currentAfd, currentPfd)
                    currentMedia = null
                    currentAfd = null
                    currentPfd = null
                }
            }
        }
        appContext?.let { PlaybackService.stopService(it) }
    }

    fun seekTo(positionMs: Long, updateNotification: Boolean = false) {
        val dur = _state.value.durationMs
        val target = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        _positionMs.value = target
        if (_state.value.usesExoPlayer) {
            mainHandler.post { exoPlayer?.seekTo(target) }
            return
        }
        vlcExecutor.execute { runCatching { _mediaPlayer?.time = target } }
    }

    fun seekRelative(deltaMs: Long) {
        seekTo(_positionMs.value + deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        _state.update { it.copy(playbackSpeed = speed) }
        if (_state.value.usesExoPlayer) {
            mainHandler.post { exoPlayer?.playbackParameters = PlaybackParameters(speed) }
            return
        }
        vlcExecutor.execute { runCatching { _mediaPlayer?.rate = speed } }
    }

    fun setDecoderMode(context: Context, mode: DecoderMode) {
        synchronized(triedFallbackModes) { triedFallbackModes.add(mode) }
        val item = _state.value.currentItem
        _state.update { it.copy(decoderMode = mode) }
        if (item != null) {
            loadAndPlay(
                context = context.applicationContext,
                item = item,
                resetLoop = false,
                resumeOverrideMs = _positionMs.value,
                resetFallbackHistory = false,
                statusNotice = "Switching to ${mode.label}…",
                forcedMode = mode
            )
        }
    }

    fun setAudioOnlyMode(context: Context, enabled: Boolean) {
        _state.update { it.copy(audioOnlyMode = enabled) }
        reloadCurrent(context)
    }

    fun setBackgroundPlayEnabled(enabled: Boolean) {
        _state.update { it.copy(backgroundPlayEnabled = enabled) }
    }

    fun setAudioTrack(id: Int) {
        manualAudioTrackOverrideItemId = _state.value.currentItem?.id
        if (_state.value.usesExoPlayer) {
            mainHandler.post {
                val exo = exoPlayer ?: return@post
                val selector = exoTrackSelector ?: return@post
                val gIdx = id ushr 16
                val tIdx = id and 0xFFFF
                val group = exo.currentTracks.groups.getOrNull(gIdx) ?: return@post
                Log.i(AUDIO_LOG_TAG, "User selected audio track id=$id (g=$gIdx t=$tIdx)")
                selector.parameters = selector.buildUponParameters()
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .addOverride(TrackSelectionOverride(group.mediaTrackGroup, tIdx))
                    .build()
                refreshExoTracks(exo)
            }
            return
        }
        vlcExecutor.execute {
            runCatching { _mediaPlayer?.setAudioTrack(id) }
            refreshVlcTracksInternal()
        }
    }

    fun setAudioOutputMode(context: Context, mode: AudioOutputMode) {
        val ctx = context.applicationContext
        val updated = _state.value.audioSettings.copy(outputMode = mode)
        _state.update { it.copy(audioSettings = updated) }
        ioExecutor.execute {
            (audioSettingsStore ?: AudioSettingsStore(ctx).also { audioSettingsStore = it }).save(updated)
        }
        forceTempPcmFallback = false
        exoRetriedAudioPcmFallback = false
        dolbyFallbackReason = null
        mainHandler.post {
            if (_state.value.usesExoPlayer && exoPlayer != null) {
                rebuildExoForAudioChange(ctx, "Audio output: ${mode.label}")
            } else {
                refreshAudioCapabilities(ctx)
            }
        }
    }

    fun setAutoAudioTrackSelection(context: Context, enabled: Boolean) {
        val ctx = context.applicationContext
        val updated = _state.value.audioSettings.copy(autoTrackSelection = enabled)
        _state.update { it.copy(audioSettings = updated) }
        if (enabled) manualAudioTrackOverrideItemId = null
        ioExecutor.execute {
            (audioSettingsStore ?: AudioSettingsStore(ctx).also { audioSettingsStore = it }).save(updated)
        }
        if (enabled) refreshTracks()
    }

    fun setAudioCompatibilityMode(context: Context, enabled: Boolean) {
        val ctx = context.applicationContext
        val updated = _state.value.audioSettings.copy(compatibilityMode = enabled)
        _state.update { it.copy(audioSettings = updated) }
        ioExecutor.execute {
            (audioSettingsStore ?: AudioSettingsStore(ctx).also { audioSettingsStore = it }).save(updated)
        }
        forceTempPcmFallback = false
        exoRetriedAudioPcmFallback = false
        dolbyFallbackReason = null
        mainHandler.post {
            if (_state.value.usesExoPlayer && exoPlayer != null) {
                rebuildExoForAudioChange(ctx, if (enabled) "Audio Compatibility Mode ON (PCM)" else "Audio Compatibility Mode OFF")
            }
        }
    }

    fun setPreferredAudioLanguage(context: Context, langCode: String) {
        val ctx = context.applicationContext
        val updated = _state.value.audioSettings.copy(preferredLanguage = langCode.trim().uppercase())
        _state.update { it.copy(audioSettings = updated) }
        manualAudioTrackOverrideItemId = null
        ioExecutor.execute {
            (audioSettingsStore ?: AudioSettingsStore(ctx).also { audioSettingsStore = it }).save(updated)
        }
        refreshTracks()
    }

    fun refreshAudioCapabilities(context: Context? = appContext) {
        val ctx = context?.applicationContext ?: return
        val caps = DolbyAudioCapabilities.refresh(ctx)
        _state.update { s ->
            s.copy(audioOutputInfo = s.audioOutputInfo.copy(endpointSummary = caps.endpointSummary()))
        }
        if (_state.value.usesExoPlayer) {
            mainHandler.post { exoPlayer?.let { refreshExoTracks(it) } }
        }
    }

    fun setSubtitleTrack(id: Int) {
        if (_state.value.usesExoPlayer) {
            mainHandler.post {
                val exo = exoPlayer ?: return@post
                val selector = exoTrackSelector ?: return@post
                val builder = selector.buildUponParameters().clearOverridesOfType(C.TRACK_TYPE_TEXT)
                if (id == -1) {
                    builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                } else {
                    val gIdx = id ushr 16
                    val tIdx = id and 0xFFFF
                    val group = exo.currentTracks.groups.getOrNull(gIdx) ?: return@post
                    builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .addOverride(TrackSelectionOverride(group.mediaTrackGroup, tIdx))
                }
                selector.parameters = builder.build()
                refreshExoTracks(exo)
            }
            return
        }
        vlcExecutor.execute {
            runCatching { _mediaPlayer?.setSpuTrack(id) }
            refreshVlcTracksInternal()
        }
    }

    fun addExternalSubtitle(uri: Uri): Boolean {
        if (_state.value.usesExoPlayer) {
            val ctx = appContext ?: return false
            val item = _state.value.currentItem ?: return false
            val ext = FormatUtils.extractExtension(uri.lastPathSegment ?: "").lowercase()
            val mime = when (ext) {
                "srt" -> MimeTypes.APPLICATION_SUBRIP
                "ass", "ssa" -> MimeTypes.TEXT_SSA
                "vtt" -> MimeTypes.TEXT_VTT
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            val subConfig = Media3Item.SubtitleConfiguration.Builder(uri)
                .setMimeType(mime)
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
            exoExternalSubs.add(subConfig)
            mainHandler.post {
                loadAndPlay(ctx, item, resetLoop = false, resumeOverrideMs = _positionMs.value, resetFallbackHistory = false, forcedMode = DecoderMode.EXO)
            }
            return true
        }
        val mp = _mediaPlayer ?: return false
        val ok = runCatching {
            mp.addSlave(IMedia.Slave.Type.Subtitle, uri, true)
        }.getOrDefault(false)
        if (ok) {
            mainHandler.postDelayed({ refreshTracks() }, 400L)
        }
        return ok
    }

    fun setAspectConfig(
        mode: AspectMode = _state.value.aspectMode,
        customW: Float = _state.value.customAspectWidth,
        customH: Float = _state.value.customAspectHeight,
        scalePercent: Float = _state.value.customScalePercent,
        cropWidthPercent: Float = _state.value.cropWidthPercent,
        cropHeightPercent: Float = _state.value.cropHeightPercent
    ) {
        _state.update {
            it.copy(
                aspectMode = mode,
                customAspectWidth = customW.coerceIn(1f, 32f),
                customAspectHeight = customH.coerceIn(1f, 32f),
                customScalePercent = scalePercent.coerceIn(50f, 300f),
                cropWidthPercent = cropWidthPercent.coerceIn(50f, 250f),
                cropHeightPercent = cropHeightPercent.coerceIn(50f, 250f)
            )
        }
        val snapshot = _state.value
        if (snapshot.usesExoPlayer) {
            mainHandler.post { attachedExoView?.let { applyExoAspectInternal(it, snapshot) } }
            return
        }
        vlcExecutor.execute {
            val mp = _mediaPlayer ?: return@execute
            applyVlcAspectAndScaleInternal(mp, snapshot)
        }
    }

    fun setAudioDelayMs(delayMs: Long) {
        val clamped = delayMs.coerceIn(-5_000L, 5_000L)
        exoAudioDelayUs = clamped * 1000L
        _state.update { it.copy(audioDelayMs = clamped) }
        if (!_state.value.usesExoPlayer) {
            vlcExecutor.execute {
                runCatching { _mediaPlayer?.audioDelay = clamped * 1000L }
            }
        }
    }

    fun adjustAudioDelayMs(deltaMs: Long) {
        setAudioDelayMs(_state.value.audioDelayMs + deltaMs)
    }

    private fun targetPresetRatio(s: PlaybackUiState, videoRatio: Float): Float {
        return when (s.aspectMode) {
            AspectMode.RATIO_16_9 -> 16f / 9f
            AspectMode.RATIO_16_10 -> 16f / 10f
            AspectMode.RATIO_4_3 -> 4f / 3f
            AspectMode.RATIO_2_1 -> 2f / 1f
            AspectMode.RATIO_21_9 -> 21f / 9f
            AspectMode.RATIO_239_1 -> 2.39f
            AspectMode.RATIO_5_4 -> 5f / 4f
            AspectMode.CUSTOM -> (s.customAspectWidth / s.customAspectHeight.coerceAtLeast(1f)).coerceIn(0.25f, 8f)
            else -> videoRatio
        }
    }

    /**
     * Adjusts real pixel LayoutParams on ExoPlayer's `exo_content_frame` (wrapping the hardware SurfaceView)
     * instead of relying on transform scaleX/scaleY, which many Android TV HWComposers ignore.
     * Widening Horizontal ONLY changes width; widening Vertical ONLY changes height!
     */
    private fun applyExoAspectInternal(view: PlayerView, s: PlaybackUiState) {
        val contentFrame = view.findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame)
            ?: return
        val parentW = view.width
        val parentH = view.height
        if (parentW <= 0 || parentH <= 0) {
            view.post { if (attachedExoView === view) applyExoAspectInternal(view, _state.value) }
            return
        }

        val vW = lastVideoWidth.coerceAtLeast(1)
        val vH = lastVideoHeight.coerceAtLeast(1)
        val videoRatio = ((vW.toFloat() * lastVideoPixelRatio) / vH.toFloat()).coerceIn(0.25f, 8f)
        val screenRatio = parentW.toFloat() / parentH.toFloat()

        // Step 1: base frame dimensions from the chosen preset mode
        val baseW: Float
        val baseH: Float
        when (s.aspectMode) {
            AspectMode.FILL -> {
                if (videoRatio > screenRatio) {
                    baseH = parentH.toFloat()
                    baseW = baseH * videoRatio
                } else {
                    baseW = parentW.toFloat()
                    baseH = baseW / videoRatio
                }
            }
            AspectMode.STRETCH -> {
                baseW = parentW.toFloat()
                baseH = parentH.toFloat()
            }
            AspectMode.ORIGINAL -> {
                baseW = vW.toFloat()
                baseH = vH.toFloat()
            }
            else -> {
                val desiredRatio = targetPresetRatio(s, videoRatio)
                if (desiredRatio > screenRatio) {
                    baseW = parentW.toFloat()
                    baseH = baseW / desiredRatio
                } else {
                    baseH = parentH.toFloat()
                    baseW = baseH * desiredRatio
                }
            }
        }

        // Step 2: apply independent Horizontal & Vertical widening + optional uniform zoom
        val zoom = s.customScalePercent / 100f
        val hFactor = (s.cropWidthPercent / 100f) * zoom
        val vFactor = (s.cropHeightPercent / 100f) * zoom
        val finalW = (baseW * hFactor).roundToInt().coerceIn(64, parentW * 4)
        val finalH = (baseH * vFactor).roundToInt().coerceIn(64, parentH * 4)

        // Force FILL so AspectRatioFrameLayout & PlayerView honor our exact pixel dimensions verbatim
        view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FILL
        contentFrame.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_FILL)
        contentFrame.setAspectRatio(0f)

        val lp = (contentFrame.layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(finalW, finalH, Gravity.CENTER)
        if (lp.width != finalW || lp.height != finalH || lp.gravity != Gravity.CENTER) {
            lp.width = finalW
            lp.height = finalH
            lp.gravity = Gravity.CENTER
            contentFrame.layoutParams = lp
        }
        view.videoSurfaceView?.let { sv ->
            sv.scaleX = 1f
            sv.scaleY = 1f
        }
    }

    private fun applyVlcAspectAndScaleInternal(mp: MediaPlayer, s: PlaybackUiState) {
        runCatching {
            val hRatio = s.cropWidthPercent / 100f
            val vRatio = s.cropHeightPercent / 100f
            val hasCustomHV = abs(s.cropWidthPercent - 100f) > 0.5f || abs(s.cropHeightPercent - 100f) > 0.5f

            if (hasCustomHV) {
                val baseRatio = targetPresetRatio(
                    s,
                    (lastVideoWidth.toFloat() / lastVideoHeight.coerceAtLeast(1).toFloat()).coerceIn(0.25f, 8f)
                )
                val stretchedRatio = (baseRatio * (hRatio / vRatio.coerceAtLeast(0.1f))).coerceIn(0.25f, 8f)
                val wInt = (stretchedRatio * 1000f).roundToInt().coerceAtLeast(100)
                mp.aspectRatio = "$wInt:1000"
                mp.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                val zoomScale = maxOf(hRatio, vRatio) * (s.customScalePercent / 100f)
                mp.scale = if (abs(zoomScale - 1f) < 0.01f) 0f else zoomScale
                return@runCatching
            }

            when (s.aspectMode) {
                AspectMode.FIT -> {
                    mp.aspectRatio = null
                    mp.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                }
                AspectMode.FILL -> {
                    mp.aspectRatio = null
                    mp.videoScale = MediaPlayer.ScaleType.SURFACE_FILL
                }
                AspectMode.STRETCH -> {
                    mp.aspectRatio = null
                    mp.videoScale = MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
                }
                AspectMode.ORIGINAL -> {
                    mp.aspectRatio = null
                    mp.videoScale = MediaPlayer.ScaleType.SURFACE_ORIGINAL
                }
                AspectMode.RATIO_16_9 -> {
                    mp.aspectRatio = "16:9"
                    mp.videoScale = MediaPlayer.ScaleType.SURFACE_16_9
                }
                AspectMode.RATIO_16_10 -> {
                    mp.aspectRatio = "16:10"
                    mp.videoScale = MediaPlayer.ScaleType.SURFACE_16_10
                }
                AspectMode.RATIO_4_3 -> {
                    mp.aspectRatio = "4:3"
                    mp.videoScale = MediaPlayer.ScaleType.SURFACE_4_3
                }
                AspectMode.RATIO_2_1 -> {
                    mp.aspectRatio = "2:1"
                    mp.videoScale = MediaPlayer.ScaleType.SURFACE_2_1
                }
                AspectMode.RATIO_21_9 -> {
                    mp.aspectRatio = "21:9"
                    mp.videoScale = MediaPlayer.ScaleType.SURFACE_235_1
                }
                AspectMode.RATIO_239_1 -> {
                    mp.aspectRatio = "239:100"
                    mp.videoScale = MediaPlayer.ScaleType.SURFACE_239_1
                }
                AspectMode.RATIO_5_4 -> {
                    mp.aspectRatio = "5:4"
                    mp.videoScale = MediaPlayer.ScaleType.SURFACE_5_4
                }
                AspectMode.CUSTOM -> {
                    val w = s.customAspectWidth.toInt().coerceAtLeast(1)
                    val h = s.customAspectHeight.toInt().coerceAtLeast(1)
                    mp.videoScale = MediaPlayer.ScaleType.SURFACE_BEST_FIT
                    mp.aspectRatio = "$w:$h"
                }
            }
            mp.scale = if (abs(s.customScalePercent - 100f) < 1f) 0f else (s.customScalePercent / 100f)
        }
    }

    fun applyEqualizer(eqState: EqualizerState, persist: Boolean = true) {
        val clamped = eqState.copy(
            preAmp = eqState.preAmp.coerceIn(-20f, 20f),
            volumeBoostPercent = eqState.volumeBoostPercent.coerceIn(0, 200)
        )
        _state.update { it.copy(equalizer = clamped) }
        if (persist) {
            ioExecutor.execute { eqStore?.save(clamped) }
        }
        if (_state.value.usesExoPlayer) {
            mainHandler.post { exoPlayer?.let { applyExoAudioFx(it.audioSessionId, clamped) } }
        }
        if (_mediaPlayer != null) {
            vlcExecutor.execute {
                val mp = _mediaPlayer ?: return@execute
                applyVlcEqualizerInternal(mp, clamped)
            }
        }
    }

    private fun applyVlcEqualizerInternal(mp: MediaPlayer, eqState: EqualizerState) {
        runCatching {
            mp.volume = eqState.volumeBoostPercent.coerceIn(0, 200)
            if (!eqState.enabled) {
                mp.setEqualizer(null)
            } else {
                val eq = MediaPlayer.Equalizer.create()
                eq.preAmp = eqState.preAmp
                val bandCount = MediaPlayer.Equalizer.getBandCount()
                for (i in 0 until bandCount) {
                    val amp = eqState.bands.getOrElse(i) { 0f }.coerceIn(-20f, 20f)
                    eq.setAmp(i, amp)
                }
                mp.setEqualizer(eq)
            }
        }
    }

    fun setVolumeBoost(percent: Int, persist: Boolean = true) {
        applyEqualizer(_state.value.equalizer.copy(volumeBoostPercent = percent.coerceIn(0, 200)), persist = persist)
    }

    fun selectEqPreset(presetIndex: Int) {
        if (presetIndex < 0) {
            applyEqualizer(_state.value.equalizer.copy(enabled = false, presetIndex = -1, preAmp = 0f, bands = List(10) { 0f }))
            return
        }
        // Built-in lightweight presets work on ExoPlayer WITHOUT needing to boot LibVLC!
        val builtInPresets = listOf(
            0f to List(10) { 0f },
            2f to listOf(6f, 5f, 3f, 0f, -1f, 0f, 1f, 2f, 3f, 3f),
            1f to listOf(4f, 3f, 1f, 0f, 1f, 2f, 3f, 3f, 2f, 2f),
            2f to listOf(-2f, -2f, 0f, 3f, 5f, 5f, 3f, 1f, 0f, -1f),
            1f to listOf(3f, 2f, 1f, 0f, 1f, 2f, 3f, 4f, 4f, 3f)
        )
        if (cachedPresets.isEmpty()) {
            val (pre, bands) = builtInPresets.getOrElse(presetIndex) { builtInPresets[0] }
            applyEqualizer(_state.value.equalizer.copy(enabled = true, presetIndex = presetIndex, preAmp = pre, bands = bands))
            return
        }
        vlcExecutor.execute {
            val count = runCatching { MediaPlayer.Equalizer.getBandCount() }.getOrDefault(10)
            val preset = runCatching { MediaPlayer.Equalizer.createFromPreset(presetIndex) }.getOrNull() ?: return@execute
            val bands = List(count) { i -> preset.getAmp(i) }
            applyEqualizer(_state.value.equalizer.copy(enabled = true, presetIndex = presetIndex, preAmp = preset.preAmp, bands = bands))
        }
    }

    fun setLoopA() {
        val t = _positionMs.value
        _state.update { it.copy(loopAMs = t, loopBMs = it.loopBMs?.takeIf { b -> b > t }) }
    }

    fun setLoopB() {
        val t = _positionMs.value
        val a = _state.value.loopAMs ?: 0L
        if (t > a + 500L) {
            _state.update { it.copy(loopAMs = a, loopBMs = t) }
        }
    }

    fun clearAbLoop() {
        _state.update { it.copy(loopAMs = null, loopBMs = null) }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        mainHandler.removeCallbacks(sleepTicker)
        if (minutes <= 0) {
            sleepDeadlineMs = null
            _state.update { it.copy(sleepRemainingSec = null, sleepEndOfTrack = false) }
            return
        }
        sleepDeadlineMs = System.currentTimeMillis() + minutes * 60_000L
        _state.update { it.copy(sleepEndOfTrack = false, sleepRemainingSec = minutes * 60L) }
        mainHandler.post(sleepTicker)
    }

    fun setSleepEndOfTrack(enabled: Boolean) {
        mainHandler.removeCallbacks(sleepTicker)
        sleepDeadlineMs = null
        _state.update { it.copy(sleepRemainingSec = null, sleepEndOfTrack = enabled) }
    }

    fun clearSleepTimer() {
        mainHandler.removeCallbacks(sleepTicker)
        sleepDeadlineMs = null
        _state.update { it.copy(sleepRemainingSec = null, sleepEndOfTrack = false) }
    }

    fun startCastDiscovery(context: Context) {
        val ctx = context.applicationContext
        castExecutor.execute {
            val libVlc = ensureVlcInitializedInternal(ctx)
            stopCastDiscoveryInternal()
            val descriptions = runCatching { RendererDiscoverer.list(libVlc) }.getOrNull() ?: return@execute
            for (desc in descriptions) {
                val discoverer = RendererDiscoverer(libVlc, desc.name)
                discoverer.setEventListener { event ->
                    val item = event.item ?: return@setEventListener
                    when (event.type) {
                        RendererDiscoverer.Event.ItemAdded -> {
                            synchronized(rendererItems) {
                                rendererItems[item.displayName] = item
                                _state.update { it.copy(castDevices = rendererItems.keys.sorted()) }
                            }
                        }
                        RendererDiscoverer.Event.ItemDeleted -> {
                            synchronized(rendererItems) {
                                rendererItems.remove(item.displayName)
                                _state.update { it.copy(castDevices = rendererItems.keys.sorted()) }
                            }
                        }
                    }
                }
                if (runCatching { discoverer.start() }.getOrDefault(false)) {
                    synchronized(rendererDiscoverers) { rendererDiscoverers.add(discoverer) }
                }
            }
        }
    }

    fun stopCastDiscovery() {
        castExecutor.execute { stopCastDiscoveryInternal() }
    }

    private fun stopCastDiscoveryInternal() {
        val list = synchronized(rendererDiscoverers) { rendererDiscoverers.toList().also { rendererDiscoverers.clear() } }
        list.forEach { d ->
            runCatching { d.stop() }
            runCatching { d.release() }
        }
    }

    fun connectCastDevice(deviceName: String?) {
        val ctx = appContext ?: return
        if (deviceName == null) {
            vlcExecutor.execute { runCatching { _mediaPlayer?.setRenderer(null) } }
            _state.update { it.copy(activeCastName = null) }
            return
        }
        // Casting uses LibVLC RendererDiscoverer — switch cleanly to VLC if currently on ExoPlayer
        val wasExo = _state.value.usesExoPlayer
        vlcExecutor.execute {
            val libVlc = ensureVlcInitializedInternal(ctx)
            val mp = _mediaPlayer ?: createConfiguredVlcPlayer(libVlc).also { _mediaPlayer = it }
            val item = synchronized(rendererItems) { rendererItems[deviceName] } ?: return@execute
            val res = runCatching { mp.setRenderer(item) }.getOrDefault(-1)
            if (res == 0) {
                _state.update { it.copy(activeCastName = deviceName) }
                if (wasExo) {
                    _state.value.currentItem?.let { cur ->
                        loadAndPlay(ctx, cur, resetLoop = false, resumeOverrideMs = _positionMs.value, forcedMode = DecoderMode.HW_PLUS)
                    }
                }
            }
        }
    }

    fun refreshTracks() {
        val now = System.currentTimeMillis()
        if (now - lastTrackRefreshMs.get() < 350L) return
        lastTrackRefreshMs.set(now)
        if (_state.value.usesExoPlayer) {
            mainHandler.post { exoPlayer?.let { refreshExoTracks(it) } }
            return
        }
        vlcExecutor.execute { refreshVlcTracksInternal() }
    }

    private fun refreshVlcTracksInternal() {
        val mp = _mediaPlayer ?: return
        val aTracks = runCatching { mp.audioTracks }.getOrNull()
        val activeAudio = runCatching { mp.audioTrack }.getOrDefault(-1)
        val audioList = aTracks?.map {
            TrackInfo(it.id, it.name.ifBlank { "Track ${it.id}" }, it.id == activeAudio)
        } ?: emptyList()

        val sTracks = runCatching { mp.spuTracks }.getOrNull()
        val activeSub = runCatching { mp.spuTrack }.getOrDefault(-1)
        val subList = sTracks?.map {
            TrackInfo(it.id, it.name.ifBlank { "Subtitle ${it.id}" }, it.id == activeSub)
        } ?: emptyList()

        val curItem = _state.value.currentItem
        val lines = mutableListOf<String>()
        if (curItem != null) {
            lines.add("Format: ${curItem.formatBadge}")
            if (curItem.sizeBytes > 0L) lines.add("Size: ${FormatUtils.formatSize(curItem.sizeBytes)}")
        }
        lines.add("Engine: LibVLC (${_state.value.decoderMode.label})")
        var badge: String? = null

        val media = runCatching { mp.media }.getOrNull()
        if (media != null) {
            try {
                for (i in 0 until media.trackCount) {
                    when (val track = media.getTrack(i)) {
                        is IMedia.VideoTrack -> {
                            val fps = if (track.frameRateDen > 0) {
                                String.format("%.2f fps", track.frameRateNum.toFloat() / track.frameRateDen.toFloat())
                            } else ""
                            lines.add("Video: ${track.codec ?: "Unknown"} • ${track.width}×${track.height} $fps".trim())
                            if (badge == null && track.height > 0) {
                                val res = when {
                                    track.height >= 2160 -> "4K"
                                    track.height >= 1440 -> "2K"
                                    track.height >= 1080 -> "1080p"
                                    track.height >= 720 -> "720p"
                                    else -> "${track.width}×${track.height}"
                                }
                                badge = "$res ${track.codec?.uppercase() ?: ""}".trim()
                            }
                        }
                        is IMedia.AudioTrack -> {
                            val ch = if (track.channels > 0) "${track.channels}ch" else ""
                            val rate = if (track.rate > 0) "${track.rate / 1000} kHz" else ""
                            val lang = track.language?.takeIf { it.isNotBlank() } ?: ""
                            lines.add("Audio: ${track.codec ?: "Unknown"} $ch $rate $lang".replace(Regex("\\s+"), " ").trim())
                        }
                        is IMedia.SubtitleTrack -> {
                            val lang = track.language?.takeIf { it.isNotBlank() } ?: "Unknown"
                            lines.add("Subtitle: ${track.codec ?: "Text"} ($lang)")
                        }
                    }
                }
            } finally {
                runCatching { media.release() }
            }
        }
        _state.update {
            it.copy(
                videoCodecBadge = badge ?: it.videoCodecBadge,
                audioTracks = audioList,
                subtitleTracks = subList,
                mediaInfoLines = lines.distinct()
            )
        }
    }

    fun saveCurrentProgress(posOverride: Long? = null) {
        saveCurrentProgressAsync(posOverride)
    }

    private fun saveCurrentProgressAsync(posOverride: Long? = null) {
        val snapshot = _state.value
        val item = snapshot.currentItem ?: return
        val pos = posOverride ?: _positionMs.value
        val dur = snapshot.durationMs
        if (pos <= 0L && dur <= 0L) return
        ioExecutor.execute {
            val ctx = appContext
            if (historyStore == null && ctx != null) historyStore = PlaybackHistoryStore(ctx)
            historyStore?.saveProgress(item, pos, dur)
        }
    }

    private fun handleVlcEvent(event: MediaPlayer.Event) {
        if (_state.value.usesExoPlayer) return
        val cur = _state.value
        when (event.type) {
            MediaPlayer.Event.Opening -> {
                _state.update { it.copy(isBuffering = true, bufferingPercent = 0, errorMessage = null) }
            }
            MediaPlayer.Event.Buffering -> {
                val pct = event.buffering.toInt().coerceIn(0, 100)
                if (pct > 5) mainHandler.post { cancelOpenWatchdog() }
                _state.update { it.copy(isBuffering = pct < 100, bufferingPercent = pct) }
            }
            MediaPlayer.Event.Playing -> {
                mainHandler.post { cancelOpenWatchdog() }
                _state.update {
                    it.copy(
                        isPlaying = true,
                        isBuffering = false,
                        bufferingPercent = 100,
                        statusNotice = null,
                        errorMessage = null
                    )
                }
                vlcExecutor.execute {
                    val mp = _mediaPlayer ?: return@execute
                    val len = runCatching { mp.length }.getOrDefault(0L)
                    val finalDur = if (len > 0L) len else _state.value.durationMs
                    if (finalDur > 0L) {
                        _state.update { it.copy(durationMs = finalDur) }
                    }
                    if (!hasAppliedInitialResume && pendingResumeMs > 2_000L && finalDur > 0L && pendingResumeMs < finalDur - 5_000L) {
                        hasAppliedInitialResume = true
                        runCatching { mp.time = pendingResumeMs }
                        _positionMs.value = pendingResumeMs
                    }
                    runCatching { mp.volume = _state.value.equalizer.volumeBoostPercent.coerceIn(0, 200) }
                    refreshVlcTracksInternal()
                }
            }
            MediaPlayer.Event.Paused -> {
                _state.update { it.copy(isPlaying = false, isBuffering = false) }
            }
            MediaPlayer.Event.Stopped -> {
                _state.update { it.copy(isPlaying = false, isBuffering = false, bufferingPercent = 0) }
            }
            MediaPlayer.Event.EndReached -> {
                mainHandler.post { cancelOpenWatchdog() }
                _state.update { it.copy(isPlaying = false, isBuffering = false) }
                if (cur.durationMs > 0L) saveCurrentProgressAsync(cur.durationMs)
                mainHandler.post {
                    val s = _state.value
                    if (s.queue.size > 1 || s.repeatMode != RepeatMode.OFF || s.sleepEndOfTrack) {
                        playNext(appContext, fromEndOfTrack = true)
                    }
                }
            }
            MediaPlayer.Event.TimeChanged -> {
                val t = event.timeChanged.coerceAtLeast(0L)
                _positionMs.value = t
                val a = _state.value.loopAMs
                val b = _state.value.loopBMs
                if (a != null && b != null && t >= b) {
                    vlcExecutor.execute { runCatching { _mediaPlayer?.time = a } }
                }
            }
            MediaPlayer.Event.LengthChanged -> {
                if (event.lengthChanged > 0L) {
                    _state.update { it.copy(durationMs = event.lengthChanged) }
                }
            }
            MediaPlayer.Event.ESAdded,
            MediaPlayer.Event.ESDeleted,
            MediaPlayer.Event.ESSelected -> refreshTracks()
            MediaPlayer.Event.EncounteredError -> {
                mainHandler.post { cancelOpenWatchdog() }
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        statusNotice = null,
                        errorMessage = "${_state.value.decoderMode.label} could not play this video. Choose another decoder engine manually below or tap Retry / Next."
                    )
                }
            }
        }
    }

    private fun requestAudioFocusAndReceiver(context: Context) {
        val am = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (focusRequest == null) {
                focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(focusListener)
                    .build()
            }
            if (am.requestAudioFocus(focusRequest!!) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                hasAudioFocus.set(true)
            }
        } else {
            @Suppress("DEPRECATION")
            if (am.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                hasAudioFocus.set(true)
            }
        }
        if (!noisyReceiverRegistered) {
            ContextCompat.registerReceiver(
                context,
                noisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyReceiverRegistered = true
        }
    }
}
