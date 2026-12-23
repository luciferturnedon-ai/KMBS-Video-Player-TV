package com.omniplay.player.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.AssetFileDescriptor
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import com.omniplay.player.data.EqualizerStore
import com.omniplay.player.data.PlaybackHistoryStore
import com.omniplay.player.model.AspectMode
import com.omniplay.player.model.DecoderMode
import com.omniplay.player.model.EqualizerState
import com.omniplay.player.model.MediaItem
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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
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
    val currentTimeMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val decoderMode: DecoderMode = DecoderMode.HW,
    val aspectMode: AspectMode = AspectMode.FIT,
    val customAspectWidth: Float = 16f,
    val customAspectHeight: Float = 9f,
    val customScalePercent: Float = 100f,
    val audioOnlyMode: Boolean = false,
    val backgroundPlayEnabled: Boolean = true,
    val audioTracks: List<TrackInfo> = emptyList(),
    val subtitleTracks: List<TrackInfo> = emptyList(),
    val mediaInfoLines: List<String> = emptyList(),
    val equalizer: EqualizerState = EqualizerState(),
    val loopAMs: Long? = null,
    val loopBMs: Long? = null,
    val sleepRemainingSec: Long? = null,
    val sleepEndOfTrack: Boolean = false,
    val castDevices: List<String> = emptyList(),
    val activeCastName: String? = null
)

object PlayerEngine {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val initLock = Any()

    // Dedicated single-threaded executor for MediaPlayer orchestration.
    private val vlcExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "KMBS-TV-VLC").apply { priority = Thread.NORM_PRIORITY + 1 }
    }
    // Cached daemon pool for timeout-guarded stop() calls on hung Android TV Google Drive streams.
    private val teardownPool = Executors.newCachedThreadPool { r ->
        Thread(r, "KMBS-TV-Teardown").apply { isDaemon = true }
    }
    // Separate executor for Cast/Renderer discovery so mDNS scans never block video switching.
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
    private var _libVlc: LibVLC? = null
    @Volatile
    private var _mediaPlayer: MediaPlayer? = null

    private var currentPfd: ParcelFileDescriptor? = null
    private var currentAfd: AssetFileDescriptor? = null
    private var currentMedia: Media? = null

    @Volatile
    private var attachedLayout: VLCVideoLayout? = null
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

    // Watchdog so a stalled Google Drive HTTP stream on Android TV surfaces options instead of hanging forever.
    private var watchdogRunnable: Runnable? = null

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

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

    fun initAsync(context: Context) {
        val ctx = context.applicationContext
        appContext = ctx
        if (audioManager == null) {
            audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        }
        ioExecutor.execute {
            if (historyStore == null) historyStore = PlaybackHistoryStore(ctx)
            if (eqStore == null) {
                val store = EqualizerStore(ctx)
                eqStore = store
                val savedEq = store.load()
                _state.update { it.copy(equalizer = savedEq) }
            }
        }
        vlcExecutor.execute {
            ensureInitializedInternal(ctx)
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
        return ensureInitializedInternal(ctx)
    }

    private fun createConfiguredMediaPlayer(libVlc: LibVLC): MediaPlayer {
        val mp = MediaPlayer(libVlc)
        mp.setEventListener { event -> handleVlcEvent(event) }
        applyEqualizerInternal(mp, _state.value.equalizer)
        return mp
    }

    private fun ensureInitializedInternal(ctx: Context): LibVLC {
        _libVlc?.let { existing ->
            if (_mediaPlayer != null) return existing
        }
        synchronized(initLock) {
            if (_libVlc == null) {
                // TV-safe LibVLC options:
                // - Do NOT force --mediacodec-dr globally (causes "failed to render" on many Amlogic/MediaTek/Realtek TVs)
                // - Let MediaCodec negotiate non-DR surface buffers by default; user can opt into HW+ (DR) anytime
                // - Auto multi-threaded FFmpeg fallback for 4K software decode
                // - Remove strict --clock-jitter=0 / --clock-synchro=0 to prevent drops on TV SoCs
                val options = arrayListOf(
                    "--avcodec-threads=0",
                    "--audio-time-stretch",
                    "--network-caching=6000",
                    "--file-caching=2000",
                    "--live-caching=3500",
                    "--drop-late-frames",
                    "--skip-frames",
                    "--http-reconnect",
                    "--ipv4-timeout=5000",
                    "--http-user-agent=KMBSVideoPlayerTV/1.0"
                )
                _libVlc = LibVLC(ctx, options)
            }
            if (_mediaPlayer == null) {
                _mediaPlayer = createConfiguredMediaPlayer(_libVlc!!)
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

    fun getPresetNames(context: Context): List<String> {
        if (cachedPresets.isNotEmpty()) return cachedPresets
        initAsync(context)
        return emptyList()
    }

    fun getBandFrequencies(): List<Float> {
        if (cachedFrequencies.isNotEmpty()) return cachedFrequencies
        return listOf(60f, 170f, 310f, 600f, 1000f, 3000f, 6000f, 12000f, 14000f, 16000f)
    }

    fun attachVideoLayout(layout: VLCVideoLayout) {
        if (attachedLayout === layout) return
        attachedLayout = layout
        val mp = _mediaPlayer
        if (mp != null) {
            attachVideoLayoutOnMain(layout, mp)
        } else {
            val ctx = appContext ?: return
            vlcExecutor.execute {
                ensureInitializedInternal(ctx)
                val readyMp = _mediaPlayer ?: return@execute
                mainHandler.post {
                    if (attachedLayout === layout) {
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
        if (layout == null || attachedLayout === layout) {
            attachedLayout = null
            runCatching { _mediaPlayer?.detachViews() }
        }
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
        loadAndPlayAsync(ctx, queue[idx], resetLoop = true, resetFallbackHistory = true)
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
        loadAndPlayAsync(context.applicationContext, q[index], resetLoop = true, resetFallbackHistory = true)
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
            loadAndPlayAsync(ctx, cur.queue[nextIdx], resetLoop = true, resetFallbackHistory = true)
        } else if (cur.repeatMode == RepeatMode.ALL && cur.queue.isNotEmpty()) {
            saveCurrentProgressAsync()
            _state.update { it.copy(currentIndex = 0) }
            loadAndPlayAsync(ctx, cur.queue[0], resetLoop = true, resetFallbackHistory = true)
        }
    }

    fun playPrevious(context: Context? = appContext) {
        val ctx = context?.applicationContext ?: return
        val cur = _state.value
        if (cur.queue.isEmpty()) return
        if (cur.currentTimeMs > 4_000L) {
            seekTo(0L)
            return
        }
        val prevIdx = if (cur.currentIndex - 1 >= 0) cur.currentIndex - 1 else cur.queue.lastIndex
        saveCurrentProgressAsync()
        _state.update { it.copy(currentIndex = prevIdx) }
        loadAndPlayAsync(ctx, cur.queue[prevIdx], resetLoop = true, resetFallbackHistory = true)
    }

    private fun isCloudDriveUri(uriString: String): Boolean {
        return uriString.contains("com.google.android.apps.docs", ignoreCase = true) ||
            uriString.contains("drive.google.com", ignoreCase = true) ||
            uriString.contains("drive.usercontent.google.com", ignoreCase = true) ||
            uriString.contains("googleapis.com/drive", ignoreCase = true)
    }

    private fun cancelWatchdog() {
        watchdogRunnable?.let { mainHandler.removeCallbacks(it) }
        watchdogRunnable = null
    }

    private fun startOpenWatchdog(gen: Long) {
        cancelWatchdog()
        val r = Runnable {
            if (loadGeneration.get() == gen && !_state.value.isPlaying && _state.value.errorMessage == null) {
                _state.update {
                    it.copy(
                        isBuffering = false,
                        statusNotice = null,
                        errorMessage = "Timed out loading this Google Drive / 4K video on TV. Try switching decoder (HW / HW-JNI / SW), Retry, or Next."
                    )
                }
            }
        }
        watchdogRunnable = r
        mainHandler.postDelayed(r, 28_000L)
    }

    private fun releaseMediaObjects(media: Media?, afd: AssetFileDescriptor?, pfd: ParcelFileDescriptor?) {
        runCatching { media?.release() }
        runCatching { afd?.close() }
        runCatching { pfd?.close() }
    }

    /**
     * Stops the current MediaPlayer with a 3.5-second timeout guard!
     * Crucial for Android TV + Google Drive: if a stalled HTTP/TLS socket or 4K MediaCodec hangs
     * inside mp.stop(), we swap to a fresh MediaPlayer cleanly instead of getting permanently stuck.
     */
    private fun stopOrRecoverPlayer(libVlc: LibVLC): MediaPlayer {
        val oldMp = _mediaPlayer
        val oldMedia = currentMedia
        val oldAfd = currentAfd
        val oldPfd = currentPfd
        currentMedia = null
        currentAfd = null
        currentPfd = null

        if (oldMp == null) {
            releaseMediaObjects(oldMedia, oldAfd, oldPfd)
            val created = createConfiguredMediaPlayer(libVlc)
            _mediaPlayer = created
            reattachLayoutToPlayer(created)
            return created
        }

        val stopFuture = teardownPool.submit {
            runCatching { oldMp.stop() }
            releaseMediaObjects(oldMedia, oldAfd, oldPfd)
        }

        return try {
            stopFuture.get(3500L, TimeUnit.MILLISECONDS)
            oldMp
        } catch (_: Exception) {
            // Previous Google Drive / 4K decode hung during stop()! Abandon it cleanly and swap to a fresh MediaPlayer.
            runCatching { oldMp.setEventListener(null) }
            val freshMp = createConfiguredMediaPlayer(libVlc)
            _mediaPlayer = freshMp
            reattachLayoutToPlayer(freshMp, detachOld = oldMp)
            _state.update { it.copy(statusNotice = "Recovered hung stream — loading next video…") }
            freshMp
        }
    }

    private fun reattachLayoutToPlayer(newMp: MediaPlayer, detachOld: MediaPlayer? = null) {
        val layout = attachedLayout ?: return
        mainHandler.post {
            runCatching { detachOld?.detachViews() }
            if (attachedLayout === layout && _mediaPlayer === newMp) {
                runCatching {
                    if (!newMp.vlcVout.areViewsAttached()) {
                        newMp.attachViews(layout, null, true, false)
                    }
                }
            }
        }
    }

    private fun loadAndPlayAsync(
        context: Context,
        item: MediaItem,
        resetLoop: Boolean = false,
        resumeOverrideMs: Long? = null,
        resetFallbackHistory: Boolean = false,
        statusNotice: String? = null
    ) {
        val gen = loadGeneration.incrementAndGet()

        if (resetFallbackHistory || lastFallbackItemId != item.id) {
            lastFallbackItemId = item.id
            synchronized(triedFallbackModes) { triedFallbackModes.clear() }
        }
        synchronized(triedFallbackModes) { triedFallbackModes.add(_state.value.decoderMode) }

        _state.update {
            it.copy(
                currentItem = item,
                isBuffering = true,
                bufferingPercent = 0,
                statusNotice = statusNotice,
                errorMessage = null,
                currentTimeMs = resumeOverrideMs ?: 0L,
                durationMs = item.durationMs,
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

        vlcExecutor.execute {
            if (loadGeneration.get() != gen) return@execute

            val libVlc = ensureInitializedInternal(context)
            if (historyStore == null) historyStore = PlaybackHistoryStore(context)
            pendingResumeMs = resumeOverrideMs ?: (historyStore?.getPosition(item.uriString) ?: 0L)
            hasAppliedInitialResume = false

            // Timeout-guarded stop/recovery — guarantees switching videos NEVER freezes permanently on Android TV!
            val mp = stopOrRecoverPlayer(libVlc)

            if (loadGeneration.get() != gen) return@execute

            val uri = Uri.parse(item.uriString)
            var openedPfd: ParcelFileDescriptor? = null
            var openedAfd: AssetFileDescriptor? = null
            val media: Media? = try {
                when {
                    FormatUtils.isNetworkScheme(item.uriString) || uri.scheme == "file" -> {
                        Media(libVlc, uri)
                    }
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
                    mainHandler.post { cancelWatchdog() }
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
                releaseMediaObjects(media, openedAfd, openedPfd)
                return@execute
            }

            currentAfd = openedAfd
            currentPfd = openedPfd
            currentMedia = media

            val snapshot = _state.value
            val isDriveOrNet = isCloudDriveUri(item.uriString) || FormatUtils.isNetworkScheme(item.uriString)

            // TV-optimized decoder configurations (fixes "failed to render" & 4K TV issues!)
            when (snapshot.decoderMode) {
                DecoderMode.HW -> {
                    // Safe MediaCodec without forced direct rendering — widest 4K compatibility across Android TVs
                    media.setHWDecoderEnabled(true, false)
                    media.addOption(":no-mediacodec-dr")
                }
                DecoderMode.HW_JNI -> {
                    // JNI MediaCodec fallback for Amlogic/MediaTek/Realtek TVs where NDK MediaCodec breaks
                    media.setHWDecoderEnabled(true, false)
                    media.addOption(":codec=mediacodec_jni,all")
                    media.addOption(":no-mediacodec-dr")
                }
                DecoderMode.HW_PLUS -> {
                    // Zero-copy direct rendering (fastest when TV SoC supports DR buffers)
                    media.setHWDecoderEnabled(true, true)
                    media.addOption(":mediacodec-dr")
                }
                DecoderMode.SW -> {
                    // Multi-threaded software decode with light loop filter skip for smoother 4K on lower-end TV CPUs
                    media.setHWDecoderEnabled(false, false)
                    media.addOption(":avcodec-threads=0")
                    media.addOption(":avcodec-skiploopfilter=1")
                }
            }

            if (isDriveOrNet) {
                media.addOption(":network-caching=6000")
                media.addOption(":file-caching=2500")
                media.addOption(":live-caching=3500")
                media.addOption(":http-reconnect")
                media.addOption(":ipv4-timeout=5000")
            } else {
                media.addOption(":network-caching=3500")
                media.addOption(":file-caching=2000")
            }
            media.addOption(":drop-late-frames")
            media.addOption(":skip-frames")

            if (snapshot.audioOnlyMode) {
                media.addOption(":no-video")
            }
            item.vlcOptions.forEach { media.addOption(it) }

            if (loadGeneration.get() != gen) {
                releaseMediaObjects(currentMedia, currentAfd, currentPfd)
                currentMedia = null
                currentAfd = null
                currentPfd = null
                return@execute
            }

            mp.media = media
            mp.rate = snapshot.playbackSpeed
            applyAspectAndScaleInternal(mp, snapshot)
            mp.volume = snapshot.equalizer.volumeBoostPercent.coerceIn(0, 200)
            mp.play()
        }
    }

    private fun tryAutoDecoderFallback(): Boolean {
        val ctx = appContext ?: return false
        val item = _state.value.currentItem ?: return false
        val order = listOf(DecoderMode.HW, DecoderMode.HW_JNI, DecoderMode.SW)
        val nextMode = synchronized(triedFallbackModes) {
            order.firstOrNull { it !in triedFallbackModes }
        } ?: return false

        _state.update {
            it.copy(
                decoderMode = nextMode,
                statusNotice = "Retrying with ${nextMode.label} decoder for TV compatibility…"
            )
        }
        loadAndPlayAsync(
            context = ctx,
            item = item,
            resetLoop = false,
            resumeOverrideMs = _state.value.currentTimeMs,
            resetFallbackHistory = false,
            statusNotice = "Auto-switching to ${nextMode.label} decoder…"
        )
        return true
    }

    fun reloadCurrent(context: Context = appContext!!) {
        val item = _state.value.currentItem ?: return
        val pos = _state.value.currentTimeMs
        loadAndPlayAsync(context.applicationContext, item, resetLoop = false, resumeOverrideMs = pos, resetFallbackHistory = false)
    }

    fun cycleDecoderMode(context: Context) {
        val modes = DecoderMode.entries
        val next = modes[(modes.indexOf(_state.value.decoderMode) + 1) % modes.size]
        setDecoderMode(context, next)
    }

    fun togglePlayPause() {
        val ctx = appContext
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
        vlcExecutor.execute {
            runCatching { _mediaPlayer?.play() }
        }
    }

    fun pause() {
        saveCurrentProgressAsync()
        vlcExecutor.execute {
            runCatching { _mediaPlayer?.pause() }
        }
    }

    fun stop() {
        loadGeneration.incrementAndGet()
        mainHandler.post { cancelWatchdog() }
        saveCurrentProgressAsync()
        clearSleepTimer()
        hasAudioFocus.set(false)
        _state.update { it.copy(isPlaying = false, isBuffering = false, bufferingPercent = 0, statusNotice = null) }
        vlcExecutor.execute {
            val libVlc = _libVlc
            if (libVlc != null) {
                stopOrRecoverPlayer(libVlc)
            } else {
                releaseMediaObjects(currentMedia, currentAfd, currentPfd)
                currentMedia = null
                currentAfd = null
                currentPfd = null
            }
        }
        appContext?.let { PlaybackService.stopService(it) }
    }

    fun seekTo(positionMs: Long, updateNotification: Boolean = false) {
        val dur = _state.value.durationMs
        val target = if (dur > 0L) positionMs.coerceIn(0L, dur) else positionMs.coerceAtLeast(0L)
        _state.update { it.copy(currentTimeMs = target) }
        vlcExecutor.execute {
            runCatching { _mediaPlayer?.time = target }
        }
    }

    fun seekRelative(deltaMs: Long) {
        seekTo(_state.value.currentTimeMs + deltaMs)
    }

    fun setPlaybackSpeed(speed: Float) {
        _state.update { it.copy(playbackSpeed = speed) }
        vlcExecutor.execute {
            runCatching { _mediaPlayer?.rate = speed }
        }
    }

    fun setDecoderMode(context: Context, mode: DecoderMode) {
        synchronized(triedFallbackModes) { triedFallbackModes.add(mode) }
        _state.update { it.copy(decoderMode = mode) }
        reloadCurrent(context)
    }

    fun setAudioOnlyMode(context: Context, enabled: Boolean) {
        _state.update { it.copy(audioOnlyMode = enabled) }
        reloadCurrent(context)
    }

    fun setBackgroundPlayEnabled(enabled: Boolean) {
        _state.update { it.copy(backgroundPlayEnabled = enabled) }
    }

    fun setAudioTrack(id: Int) {
        vlcExecutor.execute {
            runCatching { _mediaPlayer?.setAudioTrack(id) }
            refreshTracksInternal()
        }
    }

    fun setSubtitleTrack(id: Int) {
        vlcExecutor.execute {
            runCatching { _mediaPlayer?.setSpuTrack(id) }
            refreshTracksInternal()
        }
    }

    fun addExternalSubtitle(uri: Uri): Boolean {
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
        mode: AspectMode,
        customW: Float = _state.value.customAspectWidth,
        customH: Float = _state.value.customAspectHeight,
        scalePercent: Float = _state.value.customScalePercent
    ) {
        _state.update {
            it.copy(
                aspectMode = mode,
                customAspectWidth = customW.coerceIn(1f, 32f),
                customAspectHeight = customH.coerceIn(1f, 32f),
                customScalePercent = scalePercent.coerceIn(50f, 300f)
            )
        }
        val snapshot = _state.value
        vlcExecutor.execute {
            val mp = _mediaPlayer ?: return@execute
            applyAspectAndScaleInternal(mp, snapshot)
        }
    }

    private fun applyAspectAndScaleInternal(mp: MediaPlayer, s: PlaybackUiState) {
        runCatching {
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
            mp.scale = if (kotlin.math.abs(s.customScalePercent - 100f) < 1f) 0f else (s.customScalePercent / 100f)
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
        vlcExecutor.execute {
            val mp = _mediaPlayer ?: return@execute
            applyEqualizerInternal(mp, clamped)
        }
    }

    private fun applyEqualizerInternal(mp: MediaPlayer, eqState: EqualizerState) {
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
        vlcExecutor.execute {
            val count = runCatching { MediaPlayer.Equalizer.getBandCount() }.getOrDefault(10)
            if (presetIndex < 0) {
                applyEqualizer(
                    _state.value.equalizer.copy(
                        enabled = false,
                        presetIndex = -1,
                        preAmp = 0f,
                        bands = List(count) { 0f }
                    )
                )
                return@execute
            }
            val preset = runCatching { MediaPlayer.Equalizer.createFromPreset(presetIndex) }.getOrNull() ?: return@execute
            val bands = List(count) { i -> preset.getAmp(i) }
            applyEqualizer(
                _state.value.equalizer.copy(
                    enabled = true,
                    presetIndex = presetIndex,
                    preAmp = preset.preAmp,
                    bands = bands
                )
            )
        }
    }

    fun setLoopA() {
        val t = _state.value.currentTimeMs
        _state.update { it.copy(loopAMs = t, loopBMs = it.loopBMs?.takeIf { b -> b > t }) }
    }

    fun setLoopB() {
        val t = _state.value.currentTimeMs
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
            val libVlc = ensureInitializedInternal(ctx)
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
        vlcExecutor.execute {
            val mp = _mediaPlayer ?: return@execute
            if (deviceName == null) {
                runCatching { mp.setRenderer(null) }
                _state.update { it.copy(activeCastName = null) }
                return@execute
            }
            val item = synchronized(rendererItems) { rendererItems[deviceName] } ?: return@execute
            val res = runCatching { mp.setRenderer(item) }.getOrDefault(-1)
            if (res == 0) {
                _state.update { it.copy(activeCastName = deviceName) }
            }
        }
    }

    fun refreshTracks() {
        val now = System.currentTimeMillis()
        if (now - lastTrackRefreshMs.get() < 350L) return
        lastTrackRefreshMs.set(now)
        vlcExecutor.execute { refreshTracksInternal() }
    }

    private fun refreshTracksInternal() {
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
        lines.add("Decoder: ${_state.value.decoderMode.label} (TV Safe Pipeline)")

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
        val pos = posOverride ?: snapshot.currentTimeMs
        val dur = snapshot.durationMs
        if (pos <= 0L && dur <= 0L) return
        ioExecutor.execute {
            val ctx = appContext
            if (historyStore == null && ctx != null) historyStore = PlaybackHistoryStore(ctx)
            historyStore?.saveProgress(item, pos, dur)
        }
    }

    private fun handleVlcEvent(event: MediaPlayer.Event) {
        val cur = _state.value
        when (event.type) {
            MediaPlayer.Event.Opening -> {
                _state.update { it.copy(isBuffering = true, bufferingPercent = 0, errorMessage = null) }
            }
            MediaPlayer.Event.Buffering -> {
                val pct = event.buffering.toInt().coerceIn(0, 100)
                if (pct > 5) {
                    mainHandler.post { cancelWatchdog() }
                }
                _state.update { it.copy(isBuffering = pct < 100, bufferingPercent = pct) }
            }
            MediaPlayer.Event.Playing -> {
                mainHandler.post { cancelWatchdog() }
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
                    }
                    runCatching { mp.volume = _state.value.equalizer.volumeBoostPercent.coerceIn(0, 200) }
                    refreshTracksInternal()
                }
            }
            MediaPlayer.Event.Paused -> {
                _state.update { it.copy(isPlaying = false, isBuffering = false) }
            }
            MediaPlayer.Event.Stopped -> {
                _state.update { it.copy(isPlaying = false, isBuffering = false, bufferingPercent = 0) }
            }
            MediaPlayer.Event.EndReached -> {
                mainHandler.post { cancelWatchdog() }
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
                _state.update { it.copy(currentTimeMs = t) }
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
                mainHandler.post { cancelWatchdog() }
                // Automatically fall back HW -> HW-JNI -> SW before showing any error popup on TV!
                if (tryAutoDecoderFallback()) {
                    return
                }
                _state.update {
                    it.copy(
                        isPlaying = false,
                        isBuffering = false,
                        statusNotice = null,
                        errorMessage = "Could not render this video with HW, HW-JNI, or SW decoders. Check Drive access or skip to Next."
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
