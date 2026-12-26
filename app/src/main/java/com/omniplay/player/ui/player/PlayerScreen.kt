package com.omniplay.player.ui.player

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Toast
import androidx.media3.ui.PlayerView
import com.omniplay.player.R
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode as AnimRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.omniplay.player.ui.theme.tvFocusHighlight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.omniplay.player.data.MediaScanner
import com.omniplay.player.model.DecoderMode
import com.omniplay.player.model.MediaKind
import com.omniplay.player.model.RepeatMode
import com.omniplay.player.playback.PlayerEngine
import com.omniplay.player.ui.theme.ElectricCyan
import com.omniplay.player.ui.theme.ErrorCoral
import com.omniplay.player.ui.theme.IndigoAccent
import com.omniplay.player.ui.theme.OutlineSubtle
import com.omniplay.player.ui.theme.SuccessMint
import com.omniplay.player.ui.theme.SurfaceDark
import com.omniplay.player.ui.theme.SurfaceElevated
import com.omniplay.player.ui.theme.TextPrimary
import com.omniplay.player.ui.theme.TextSecondary
import com.omniplay.player.util.FormatUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.videolan.libvlc.util.VLCVideoLayout
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class HudMode {
    NONE, BRIGHTNESS, VOLUME, SEEK, ZOOM, DOUBLE_TAP_BACK, DOUBLE_TAP_FORWARD
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    isInPipMode: Boolean,
    onRequestPip: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val hasTouchscreen = remember {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
    }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxSysVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    val state by PlayerEngine.state.collectAsState()
    val mediaItem = state.currentItem ?: return

    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var isLandscapeForced by remember { mutableStateOf(mediaItem.kind != MediaKind.AUDIO && !state.audioOnlyMode) }

    var isSeekingSlider by remember { mutableStateOf(false) }
    var sliderPositionMs by remember { mutableFloatStateOf(0f) }

    // Pinch-to-zoom & pan state
    var pinchZoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }

    // Modal sheets / dialogs
    var showAudioSheet by remember { mutableStateOf(false) }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showEqSheet by remember { mutableStateOf(false) }
    var showAudioSyncSheet by remember { mutableStateOf(false) }
    var showAspectSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showSleepSheet by remember { mutableStateOf(false) }
    var showCastSheet by remember { mutableStateOf(false) }
    var showInfoDialog by remember { mutableStateOf(false) }

    var hudMode by remember { mutableStateOf(HudMode.NONE) }
    var hudValue by remember { mutableFloatStateOf(0f) }
    var hudText by remember { mutableStateOf("") }
    var hudNonce by remember { mutableIntStateOf(0) }

    var brightness by remember {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
        )
    }

    val subtitlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val cached = MediaScanner.copySubtitleToCache(context, uri)
                if (cached != null) {
                    val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        PlayerEngine.addExternalSubtitle(Uri.fromFile(cached))
                    }
                    Toast.makeText(
                        context,
                        if (ok) "Subtitle loaded" else "Could not load subtitle",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(context, "Failed to read subtitle file", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Immersive fullscreen + orientation + keep screen on
    DisposableEffect(activity, isLandscapeForced) {
        val window = activity?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        activity?.requestedOrientation = if (isLandscapeForced) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {}
    }

    DisposableEffect(Unit) {
        onDispose {
            PlayerEngine.stopCastDiscovery()
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.window?.let { win ->
                WindowCompat.getInsetsController(win, win.decorView).show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    // Pause on background only if Background Play is turned OFF and not in PiP
    DisposableEffect(lifecycleOwner, isInPipMode, state.backgroundPlayEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && !isInPipMode) {
                PlayerEngine.saveCurrentProgress()
                if (!state.backgroundPlayEnabled && state.isPlaying) {
                    PlayerEngine.pause()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Periodic progress persistence
    LaunchedEffect(state.isPlaying) {
        while (state.isPlaying) {
            delay(5000)
            PlayerEngine.saveCurrentProgress()
        }
    }

    val anySheetOpen = showAudioSheet || showSubtitleSheet || showSpeedSheet || showEqSheet ||
        showAudioSyncSheet || showAspectSheet || showQueueSheet || showSleepSheet || showCastSheet || showInfoDialog

    val rootFocusRequester = remember { FocusRequester() }
    val playPauseFocusRequester = remember { FocusRequester() }
    var controlsTick by remember { mutableIntStateOf(0) }

    // Ensure root always owns focus when controls are hidden so TV remote keys are captured immediately
    LaunchedEffect(controlsVisible, anySheetOpen) {
        if (!anySheetOpen) {
            delay(80)
            runCatching {
                if (controlsVisible) playPauseFocusRequester.requestFocus()
                else rootFocusRequester.requestFocus()
            }
        }
    }

    // Auto-hide controls after 6 seconds (generous for TV remote navigation)
    LaunchedEffect(controlsVisible, controlsTick, state.isPlaying, isLocked, anySheetOpen) {
        if (controlsVisible && state.isPlaying && !isLocked && !anySheetOpen) {
            delay(6000)
            controlsVisible = false
        }
    }

    // Auto-hide HUD
    LaunchedEffect(hudNonce) {
        if (hudMode != HudMode.NONE) {
            delay(1000)
            hudMode = HudMode.NONE
        }
    }

    fun seekRelativeWithHud(deltaMs: Long) {
        PlayerEngine.seekRelative(deltaMs)
        hudMode = if (deltaMs < 0) HudMode.DOUBLE_TAP_BACK else HudMode.DOUBLE_TAP_FORWARD
        hudText = if (deltaMs < 0) "${deltaMs / 1000}s" else "+${deltaMs / 1000}s"
        hudNonce++
    }

    BackHandler {
        when {
            isLocked -> {
                controlsVisible = true
                controlsTick++
            }
            controlsVisible && !anySheetOpen -> {
                controlsVisible = false
            }
            else -> {
                PlayerEngine.saveCurrentProgress()
                onBack()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type != KeyEventType.KeyDown || anySheetOpen) return@onPreviewKeyEvent false
                val k = keyEvent.key
                // Never swallow hardware TV Volume keys
                if (k == Key.VolumeUp || k == Key.VolumeDown || k == Key.VolumeMute) {
                    return@onPreviewKeyEvent false
                }
                if (isLocked) {
                    controlsVisible = true
                    controlsTick++
                    return@onPreviewKeyEvent k != Key.Back
                }

                // Always keep auto-hide alive when user clicks TV remote
                if (controlsVisible) controlsTick++

                // Media transport keys work regardless of overlay visibility
                when (k) {
                    Key.MediaPlayPause -> {
                        PlayerEngine.togglePlayPause()
                        controlsVisible = true
                        controlsTick++
                        return@onPreviewKeyEvent true
                    }
                    Key.MediaPlay -> {
                        PlayerEngine.play()
                        controlsVisible = true
                        controlsTick++
                        return@onPreviewKeyEvent true
                    }
                    Key.MediaPause -> {
                        PlayerEngine.pause()
                        controlsVisible = true
                        controlsTick++
                        return@onPreviewKeyEvent true
                    }
                    Key.MediaNext, Key.PageUp -> {
                        if (state.queue.size > 1) {
                            PlayerEngine.playNext(context)
                            controlsVisible = true
                            controlsTick++
                            return@onPreviewKeyEvent true
                        }
                    }
                    Key.MediaPrevious, Key.PageDown -> {
                        if (state.queue.size > 1) {
                            PlayerEngine.playPrevious(context)
                            controlsVisible = true
                            controlsTick++
                            return@onPreviewKeyEvent true
                        }
                    }
                    Key.MediaFastForward -> {
                        seekRelativeWithHud(10_000L)
                        controlsVisible = true
                        controlsTick++
                        return@onPreviewKeyEvent true
                    }
                    Key.MediaRewind -> {
                        seekRelativeWithHud(-10_000L)
                        controlsVisible = true
                        controlsTick++
                        return@onPreviewKeyEvent true
                    }
                    Key.Menu -> {
                        controlsVisible = !controlsVisible
                        controlsTick++
                        return@onPreviewKeyEvent true
                    }
                    Key.Info -> {
                        PlayerEngine.refreshTracks()
                        showInfoDialog = true
                        return@onPreviewKeyEvent true
                    }
                }

                // When controls are HIDDEN, first remote click reveals controls / performs quick action!
                if (!controlsVisible) {
                    when (k) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                            controlsVisible = true
                            controlsTick++
                            PlayerEngine.togglePlayPause()
                            true
                        }
                        Key.DirectionLeft -> {
                            seekRelativeWithHud(-10_000L)
                            controlsVisible = true
                            controlsTick++
                            true
                        }
                        Key.DirectionRight -> {
                            seekRelativeWithHud(10_000L)
                            controlsVisible = true
                            controlsTick++
                            true
                        }
                        Key.DirectionUp, Key.DirectionDown -> {
                            controlsVisible = true
                            controlsTick++
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
    ) {
        // Dual-engine video surface:
        // - EXO 4K (default): Native Media3 PlayerView with single zero-copy SurfaceView (fixes 4K blank screen & lag on TVs!)
        // - VLC fallback: LibVLC VLCVideoLayout for exotic formats / Cast / software decode
        val needsCropClip = pinchZoom > 1.01f ||
            state.cropWidthPercent > 100.5f ||
            state.cropHeightPercent > 100.5f ||
            state.customScalePercent > 100.5f
        val surfaceModifier = Modifier
            .fillMaxSize()
            .then(if (needsCropClip) Modifier.clipToBounds() else Modifier)
            .then(
                if (pinchZoom > 1.01f) {
                    Modifier.graphicsLayer(
                        scaleX = pinchZoom,
                        scaleY = pinchZoom,
                        translationX = panX,
                        translationY = panY
                    )
                } else Modifier
            )

        if (state.usesExoPlayer) {
            AndroidView(
                factory = { ctx ->
                    (LayoutInflater.from(ctx).inflate(R.layout.exo_player_surface, null, false) as PlayerView).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        keepScreenOn = true
                        PlayerEngine.attachExoPlayerView(this)
                    }
                },
                update = { view -> PlayerEngine.attachExoPlayerView(view) },
                onRelease = { view -> PlayerEngine.detachExoPlayerView(view) },
                modifier = surfaceModifier
            )
        } else {
            AndroidView(
                factory = { ctx ->
                    VLCVideoLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        keepScreenOn = true
                    }
                },
                update = { layout -> PlayerEngine.attachVideoLayout(layout) },
                onRelease = { layout -> PlayerEngine.detachVideoLayout(layout) },
                modifier = surfaceModifier
            )
        }

        // Audio-only visualizer backdrop
        if (state.audioOnlyMode || state.activeCastName != null) {
            AudioVisualizerBackdrop(
                title = mediaItem.title,
                artist = if (state.activeCastName != null) "Casting to ${state.activeCastName}" else mediaItem.artist,
                formatBadge = mediaItem.formatBadge,
                isPlaying = state.isPlaying
            )
        }

        // Gesture capture: only mount multi-touch pinch/swipe detectors on touchscreen devices (saves TV CPU & memory)
        if (!isInPipMode && hasTouchscreen) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(isLocked) {
                        detectTapGestures(
                            onTap = { controlsVisible = !controlsVisible },
                            onDoubleTap = { offset ->
                                if (isLocked) return@detectTapGestures
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                when {
                                    offset.x < w * 0.35f -> seekRelativeWithHud(-10_000L)
                                    offset.x > w * 0.65f -> seekRelativeWithHud(10_000L)
                                    else -> PlayerEngine.togglePlayPause()
                                }
                            }
                        )
                    }
                    .pointerInput(isLocked, state.durationMs) {
                        var activeDrag = HudMode.NONE
                        var dragStartX = 0f
                        var totalPanX = 0f
                        var startTimeMs = 0L
                        var targetTimeMs = 0L
                        var smoothBoost = state.equalizer.volumeBoostPercent.toFloat()

                        detectTransformGestures(panZoomLock = false) { centroid, pan, zoom, _ ->
                            if (isLocked) return@detectTransformGestures
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)

                            if (abs(zoom - 1f) > 0.015f) {
                                activeDrag = HudMode.ZOOM
                                val nextZoom = (pinchZoom * zoom).coerceIn(1f, 5f)
                                pinchZoom = nextZoom
                                if (nextZoom <= 1.02f) {
                                    pinchZoom = 1f
                                    panX = 0f
                                    panY = 0f
                                } else {
                                    val maxX = (w * (nextZoom - 1f)) / 2f
                                    val maxY = (h * (nextZoom - 1f)) / 2f
                                    panX = (panX + pan.x).coerceIn(-maxX, maxX)
                                    panY = (panY + pan.y).coerceIn(-maxY, maxY)
                                }
                                hudMode = HudMode.ZOOM
                                hudText = "Zoom ${String.format("%.1fx", pinchZoom)}"
                                hudValue = (pinchZoom - 1f) / 4f
                                hudNonce++
                                return@detectTransformGestures
                            }

                            if (pinchZoom > 1.05f && (abs(pan.x) > 1f || abs(pan.y) > 1f)) {
                                val maxX = (w * (pinchZoom - 1f)) / 2f
                                val maxY = (h * (pinchZoom - 1f)) / 2f
                                panX = (panX + pan.x).coerceIn(-maxX, maxX)
                                panY = (panY + pan.y).coerceIn(-maxY, maxY)
                                return@detectTransformGestures
                            }

                            if (abs(pan.x) < 2f && abs(pan.y) < 2f) {
                                if (activeDrag == HudMode.SEEK && state.durationMs > 0L) {
                                    PlayerEngine.seekTo(targetTimeMs)
                                }
                                activeDrag = HudMode.NONE
                                totalPanX = 0f
                                return@detectTransformGestures
                            }

                            if (activeDrag == HudMode.NONE) {
                                dragStartX = centroid.x
                                totalPanX = 0f
                                startTimeMs = PlayerEngine.positionMs.value
                                targetTimeMs = startTimeMs
                                smoothBoost = state.equalizer.volumeBoostPercent.toFloat()
                                activeDrag = if (abs(pan.x) > abs(pan.y) * 1.4f && state.durationMs > 0L) {
                                    HudMode.SEEK
                                } else if (dragStartX < w / 2f) {
                                    HudMode.BRIGHTNESS
                                } else {
                                    HudMode.VOLUME
                                }
                            }

                            when (activeDrag) {
                                HudMode.BRIGHTNESS -> {
                                    val delta = -pan.y / (h * 0.65f)
                                    brightness = (brightness + delta).coerceIn(0.02f, 1f)
                                    activity?.window?.attributes = activity?.window?.attributes?.apply {
                                        screenBrightness = brightness
                                    }
                                    hudMode = HudMode.BRIGHTNESS
                                    hudValue = brightness
                                    hudText = "${(brightness * 100).roundToInt()}%"
                                    hudNonce++
                                }
                                HudMode.VOLUME -> {
                                    val curSys = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                                    val deltaPct = (-pan.y / (h * 0.55f)) * 200f
                                    if (curSys < maxSysVolume && deltaPct > 0f && smoothBoost <= 100f) {
                                        val nextSys = (curSys + (deltaPct / 10f).roundToInt().coerceAtLeast(1)).coerceIn(0, maxSysVolume)
                                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextSys, 0)
                                        val ratio = nextSys.toFloat() / maxSysVolume.toFloat()
                                        hudValue = ratio * 0.5f
                                        hudText = "${(ratio * 100).roundToInt()}%"
                                    } else {
                                        smoothBoost = (smoothBoost + deltaPct).coerceIn(0f, 200f)
                                        if (smoothBoost < 100f && deltaPct < 0f && curSys > 0) {
                                            val nextSys = (curSys + (deltaPct / 10f).roundToInt().coerceAtMost(-1)).coerceIn(0, maxSysVolume)
                                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, nextSys, 0)
                                            smoothBoost = 100f
                                            val ratio = nextSys.toFloat() / maxSysVolume.toFloat()
                                            hudValue = ratio * 0.5f
                                            hudText = "${(ratio * 100).roundToInt()}%"
                                        } else {
                                            PlayerEngine.setVolumeBoost(smoothBoost.roundToInt(), persist = false)
                                            hudValue = (smoothBoost / 200f).coerceIn(0f, 1f)
                                            hudText = if (smoothBoost > 100f) "${smoothBoost.roundToInt()}% BOOST" else "${smoothBoost.roundToInt()}%"
                                        }
                                    }
                                    hudMode = HudMode.VOLUME
                                    hudNonce++
                                }
                                HudMode.SEEK -> {
                                    totalPanX += pan.x
                                    val range = state.durationMs.coerceAtMost(180_000L).coerceAtLeast(30_000L)
                                    val deltaMs = ((totalPanX / w) * range).toLong()
                                    val nextTarget = (startTimeMs + deltaMs).coerceIn(0L, state.durationMs)
                                    if (abs(nextTarget - targetTimeMs) >= 1500L) {
                                        targetTimeMs = nextTarget
                                        PlayerEngine.seekTo(targetTimeMs, updateNotification = false)
                                    } else {
                                        targetTimeMs = nextTarget
                                    }
                                    val diffSec = (targetTimeMs - startTimeMs) / 1000L
                                    val sign = if (diffSec >= 0) "+" else ""
                                    hudMode = HudMode.SEEK
                                    hudText = "${FormatUtils.formatDuration(targetTimeMs)} ($sign${diffSec}s)"
                                    hudNonce++
                                }
                                else -> Unit
                            }
                        }
                    }
            )
        }

        // Gesture HUD
        AnimatedVisibility(
            visible = !isInPipMode && hudMode != HudMode.NONE,
            enter = fadeIn(tween(110)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            GestureHud(mode = hudMode, value = hudValue, text = hudText)
        }

        // Buffering spinner with live percentage feedback
        if (state.isBuffering && state.errorMessage == null && !isInPipMode) {
            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(
                        color = ElectricCyan,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = when {
                            !state.statusNotice.isNullOrBlank() -> state.statusNotice!!
                            state.bufferingPercent in 1..99 -> "Buffering ${state.bufferingPercent}%…"
                            mediaItem.sourceLabel == "DRIVE" -> "Loading from Google Drive…"
                            else -> "Loading…"
                        },
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // Active status pills (Pinch Zoom reset / A-B loop / Sleep Timer)
        if (!isInPipMode && !isLocked && (pinchZoom > 1.05f || state.loopAMs != null || state.sleepRemainingSec != null || state.sleepEndOfTrack)) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .safeDrawingPadding()
                    .padding(top = 60.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (pinchZoom > 1.05f) {
                    StatusPill(
                        text = "Zoom ${String.format("%.1fx", pinchZoom)} ✕",
                        color = ElectricCyan,
                        onClick = { pinchZoom = 1f; panX = 0f; panY = 0f }
                    )
                }
                if (state.loopAMs != null) {
                    val label = if (state.loopBMs != null) {
                        "Loop ${FormatUtils.formatDuration(state.loopAMs!!)}–${FormatUtils.formatDuration(state.loopBMs!!)} ✕"
                    } else {
                        "A: ${FormatUtils.formatDuration(state.loopAMs!!)} (Tap B)"
                    }
                    StatusPill(
                        text = label,
                        color = IndigoAccent,
                        onClick = { PlayerEngine.clearAbLoop() }
                    )
                }
                if (state.sleepRemainingSec != null) {
                    StatusPill(
                        text = "Sleep ${FormatUtils.formatDuration(state.sleepRemainingSec!! * 1000L)} ✕",
                        color = SuccessMint,
                        onClick = { PlayerEngine.clearSleepTimer() }
                    )
                } else if (state.sleepEndOfTrack) {
                    StatusPill(
                        text = "Sleep: End of track ✕",
                        color = SuccessMint,
                        onClick = { PlayerEngine.clearSleepTimer() }
                    )
                }
            }
        }

        // Error Overlay
        if (state.errorMessage != null && !isInPipMode) {
            Surface(
                color = SurfaceDark.copy(alpha = 0.94f),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp)
            ) {
                Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = ErrorCoral, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(state.errorMessage ?: "", color = TextPrimary, fontSize = 14.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    androidx.compose.foundation.layout.FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        DecoderMode.entries.forEach { mode ->
                            if (state.decoderMode != mode) {
                                Surface(
                                    color = if (mode == DecoderMode.EXO) ElectricCyan else SurfaceElevated,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .tvFocusHighlight(RoundedCornerShape(10.dp), Color.White)
                                        .clickable { PlayerEngine.setDecoderMode(context, mode) }
                                ) {
                                    Text(
                                        text = mode.label,
                                        color = if (mode == DecoderMode.EXO) Color(0xFF04131E) else TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                                    )
                                }
                            }
                        }
                        Surface(
                            color = SurfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .tvFocusHighlight(RoundedCornerShape(10.dp))
                                .clickable { PlayerEngine.reloadCurrent(context) }
                        ) {
                            Text("Retry", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp))
                        }
                        if (state.queue.size > 1) {
                            Surface(
                                color = IndigoAccent,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .tvFocusHighlight(RoundedCornerShape(10.dp), Color.White)
                                    .clickable { PlayerEngine.playNext(context) }
                            ) {
                                Text("Next", color = Color(0xFF0F1028), fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp))
                            }
                        }
                    }
                }
            }
        }

        // Screen lock floating unlock button
        if (isLocked && !isInPipMode) {
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.CenterStart).safeDrawingPadding().padding(start = 24.dp)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = CircleShape,
                    modifier = Modifier
                        .tvFocusHighlight(CircleShape)
                        .clickable { isLocked = false }
                ) {
                    Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.LockOpen, contentDescription = "Unlock", tint = ElectricCyan, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Unlock", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Main Controls Overlay
        AnimatedVisibility(
            visible = controlsVisible && !isLocked && !isInPipMode,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(220)),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Black.copy(alpha = 0.80f),
                                0.28f to Color.Transparent,
                                0.62f to Color.Transparent,
                                1.0f to Color.Black.copy(alpha = 0.88f)
                            )
                        )
                    )
                    .safeDrawingPadding()
            ) {
                // Top Bar
                Row(
                    modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            PlayerEngine.saveCurrentProgress()
                            onBack()
                        },
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(mediaItem.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            buildString {
                                append("${mediaItem.formatBadge} • ${state.decoderMode.label}")
                                state.videoCodecBadge?.let { append(" • $it") }
                                state.audioOutputInfo.verifiedBadge?.let { append(" • $it") }
                                if (state.queue.size > 1) append(" • ${state.currentIndex + 1}/${state.queue.size}")
                                if (state.equalizer.volumeBoostPercent > 100) append(" • ${state.equalizer.volumeBoostPercent}%")
                            },
                            color = ElectricCyan.copy(alpha = 0.9f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    // Engine/Decoder pill (EXO 4K -> VLC HW+ -> VLC HW -> VLC JNI -> VLC SW)
                    Surface(
                        color = SurfaceElevated.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .tvFocusHighlight(RoundedCornerShape(8.dp))
                            .clickable {
                                PlayerEngine.cycleDecoderMode(context)
                                Toast.makeText(context, "Engine: ${PlayerEngine.state.value.decoderMode.label}", Toast.LENGTH_SHORT).show()
                            }
                    ) {
                        Text(state.decoderMode.label, color = ElectricCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                    }
                    IconButton(
                        onClick = { PlayerEngine.startCastDiscovery(context); showCastSheet = true },
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(
                            Icons.Rounded.Cast,
                            contentDescription = "Cast",
                            tint = if (state.activeCastName != null) SuccessMint else Color.White
                        )
                    }
                    IconButton(
                        onClick = { PlayerEngine.refreshTracks(); showInfoDialog = true },
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = "Info", tint = Color.White)
                    }
                    IconButton(
                        onClick = { isLocked = true },
                        modifier = Modifier.tvFocusHighlight(CircleShape)
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = "Lock", tint = Color.White)
                    }
                }

                // Center Transport Controls: Prev, -10s, Play/Pause (auto-focused for TV remote), +10s, Next
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.queue.size > 1) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.45f),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(48.dp)
                                .tvFocusHighlight(CircleShape)
                                .clickable { PlayerEngine.playPrevious(context) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(26.dp))
                            }
                        }
                    }
                    Surface(
                        color = Color.Black.copy(alpha = 0.45f),
                        shape = CircleShape,
                        modifier = Modifier
                            .size(52.dp)
                            .tvFocusHighlight(CircleShape)
                            .clickable { seekRelativeWithHud(-10_000L) }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Replay10, contentDescription = "-10s", tint = Color.White, modifier = Modifier.size(26.dp))
                        }
                    }
                    Surface(
                        color = ElectricCyan,
                        shape = CircleShape,
                        modifier = Modifier
                            .size(72.dp)
                            .focusRequester(playPauseFocusRequester)
                            .tvFocusHighlight(CircleShape, focusColor = Color.White, focusedScale = 1.1f)
                            .clickable { PlayerEngine.togglePlayPause() }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = Color(0xFF04131E),
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                    Surface(
                        color = Color.Black.copy(alpha = 0.45f),
                        shape = CircleShape,
                        modifier = Modifier
                            .size(52.dp)
                            .tvFocusHighlight(CircleShape)
                            .clickable { seekRelativeWithHud(10_000L) }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Forward10, contentDescription = "+10s", tint = Color.White, modifier = Modifier.size(26.dp))
                        }
                    }
                    if (state.queue.size > 1) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.45f),
                            shape = CircleShape,
                            modifier = Modifier
                                .size(48.dp)
                                .tvFocusHighlight(CircleShape)
                                .clickable { PlayerEngine.playNext(context) }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(26.dp))
                            }
                        }
                    }
                }

                // Bottom Bar: Seekbar + Scrollable Action Strip
                Column(
                    modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter).padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    PlayerSeekBarRow(
                        durationMs = state.durationMs,
                        isSeeking = isSeekingSlider,
                        sliderPositionMs = sliderPositionMs,
                        onSeekChange = { v -> isSeekingSlider = true; sliderPositionMs = v },
                        onSeekFinish = {
                            if (state.durationMs > 0L) PlayerEngine.seekTo(sliderPositionMs.toLong())
                            isSeekingSlider = false
                        }
                    )

                    // Horizontally scrollable rich controls row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ControlChipButton(Icons.Rounded.Shuffle, "Shuffle", active = state.shuffleEnabled) {
                            PlayerEngine.toggleShuffle()
                            Toast.makeText(context, if (PlayerEngine.state.value.shuffleEnabled) "Shuffle ON" else "Shuffle OFF", Toast.LENGTH_SHORT).show()
                        }
                        ControlChipButton(
                            if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            "Repeat: ${state.repeatMode.label}",
                            active = state.repeatMode != RepeatMode.OFF
                        ) { PlayerEngine.cycleRepeatMode() }
                        ControlChipButton(Icons.AutoMirrored.Rounded.QueueMusic, "Queue (${state.queue.size})") {
                            showQueueSheet = true
                        }
                        ControlChipButton(Icons.Rounded.Equalizer, "EQ & Boost", active = state.equalizer.enabled || state.equalizer.volumeBoostPercent > 100) {
                            showEqSheet = true
                        }
                        ControlChipButton(
                            Icons.Rounded.Sync,
                            if (state.audioDelayMs != 0L) "Sync ${if (state.audioDelayMs > 0) "+" else ""}${state.audioDelayMs}ms" else "Audio Sync",
                            active = state.audioDelayMs != 0L
                        ) {
                            showAudioSyncSheet = true
                        }
                        val cropModified = state.aspectMode != com.omniplay.player.model.AspectMode.FIT ||
                            kotlin.math.abs(state.cropWidthPercent - 100f) > 0.5f ||
                            kotlin.math.abs(state.cropHeightPercent - 100f) > 0.5f ||
                            kotlin.math.abs(state.customScalePercent - 100f) > 0.5f
                        ControlChipButton(Icons.Rounded.AspectRatio, "Crop • ${state.aspectMode.label}", active = cropModified) {
                            showAspectSheet = true
                        }
                        val audioChipLabel = state.audioOutputInfo.verifiedBadge
                            ?.let { "Audio • $it" }
                            ?: "Audio • ${state.audioSettings.outputMode.label}"
                        ControlChipButton(
                            Icons.Rounded.Audiotrack,
                            audioChipLabel,
                            active = state.audioOutputInfo.isPassthroughActive || state.audioOutputInfo.verifiedBadge != null
                        ) {
                            PlayerEngine.refreshAudioCapabilities(context)
                            PlayerEngine.refreshTracks()
                            showAudioSheet = true
                        }
                        ControlChipButton(Icons.Rounded.Subtitles, "Subs") {
                            PlayerEngine.refreshTracks(); showSubtitleSheet = true
                        }
                        ControlChipButton(Icons.Rounded.Speed, "${state.playbackSpeed}x", active = state.playbackSpeed != 1.0f) {
                            showSpeedSheet = true
                        }
                        val abLabel = when {
                            state.loopAMs == null -> "Set A"
                            state.loopBMs == null -> "Set B"
                            else -> "Clear A-B"
                        }
                        ControlChipButton(Icons.Rounded.Loop, abLabel, active = state.loopAMs != null) {
                            when {
                                state.loopAMs == null -> PlayerEngine.setLoopA()
                                state.loopBMs == null -> PlayerEngine.setLoopB()
                                else -> PlayerEngine.clearAbLoop()
                            }
                        }
                        ControlChipButton(Icons.Rounded.Timer, "Sleep", active = state.sleepRemainingSec != null || state.sleepEndOfTrack) {
                            showSleepSheet = true
                        }
                        ControlChipButton(Icons.Rounded.Headphones, "BG Play", active = state.backgroundPlayEnabled) {
                            PlayerEngine.setBackgroundPlayEnabled(!state.backgroundPlayEnabled)
                            Toast.makeText(
                                context,
                                if (!state.backgroundPlayEnabled) "Background play ON (keeps playing when minimized)" else "Background play OFF",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        if (!state.audioOnlyMode) {
                            ControlChipButton(Icons.Rounded.ScreenRotation, "Rotate") { isLandscapeForced = !isLandscapeForced }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                ControlChipButton(Icons.Rounded.PictureInPictureAlt, "PiP") { onRequestPip() }
                            }
                        }
                        ControlChipButton(Icons.Rounded.MusicNote, if (state.audioOnlyMode) "Video" else "Audio Only", active = state.audioOnlyMode) {
                            PlayerEngine.setAudioOnlyMode(context, !state.audioOnlyMode)
                        }
                    }
                }
            }
        }
    }

    // Bottom Sheets & Dialogs
    if (showEqSheet) EqualizerBoostSheet(state.equalizer) { showEqSheet = false }
    if (showAudioSyncSheet) AudioSyncSheet(state.audioDelayMs) { showAudioSyncSheet = false }
    if (showAspectSheet) AspectRatioSheet(
        aspectMode = state.aspectMode,
        customWidth = state.customAspectWidth,
        customHeight = state.customAspectHeight,
        scalePercent = state.customScalePercent,
        cropWidthPercent = state.cropWidthPercent,
        cropHeightPercent = state.cropHeightPercent,
        onResetPinchZoom = { pinchZoom = 1f; panX = 0f; panY = 0f },
        onDismiss = { showAspectSheet = false }
    )
    if (showQueueSheet) QueueBottomSheet(state.queue, state.currentIndex, state.shuffleEnabled, state.repeatMode) { showQueueSheet = false }
    if (showSleepSheet) SleepTimerSheet(state.sleepRemainingSec, state.sleepEndOfTrack) { showSleepSheet = false }
    if (showCastSheet) CastBottomSheet(state.castDevices, state.activeCastName) { showCastSheet = false }

    if (showAudioSheet) {
        AudioSettingsSheet(
            audioSettings = state.audioSettings,
            audioInfo = state.audioOutputInfo,
            audioTracks = state.audioTracks,
            usesExoPlayer = state.usesExoPlayer,
            onSelectTrack = { id -> PlayerEngine.setAudioTrack(id) },
            onDismiss = { showAudioSheet = false }
        )
    }

    if (showSubtitleSheet) {
        ModalBottomSheet(onDismissRequest = { showSubtitleSheet = false }, containerColor = SurfaceDark) {
            Text("Subtitles", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            HorizontalDivider(color = OutlineSubtle)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        showSubtitleSheet = false
                        subtitlePicker.launch(arrayOf("*/*"))
                    }
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = ElectricCyan)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Load External Subtitle", color = ElectricCyan, fontWeight = FontWeight.SemiBold)
                    Text("SRT, ASS, SSA, VTT, SUB, SMI", color = TextSecondary, fontSize = 12.sp)
                }
            }
            HorizontalDivider(color = OutlineSubtle)
            LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                item {
                    TrackRow("Disable Subtitles", state.subtitleTracks.none { it.isSelected && it.id != -1 }) {
                        PlayerEngine.setSubtitleTrack(-1)
                        showSubtitleSheet = false
                    }
                }
                items(state.subtitleTracks.filter { it.id != -1 }) { track ->
                    TrackRow(track.name, track.isSelected) {
                        PlayerEngine.setSubtitleTrack(track.id)
                        showSubtitleSheet = false
                    }
                }
            }
        }
    }

    if (showSpeedSheet) {
        val speeds = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f)
        ModalBottomSheet(onDismissRequest = { showSpeedSheet = false }, containerColor = SurfaceDark) {
            Text("Playback Speed", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            HorizontalDivider(color = OutlineSubtle)
            LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
                items(speeds) { speed ->
                    TrackRow(if (speed == 1.0f) "1.0x (Normal)" else "${speed}x", state.playbackSpeed == speed) {
                        PlayerEngine.setPlaybackSpeed(speed)
                        showSpeedSheet = false
                    }
                }
            }
        }
    }

    if (showInfoDialog) {
        AlertDialog(
            onDismissRequest = { showInfoDialog = false },
            containerColor = SurfaceDark,
            title = { Text("Media Information", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    Text(mediaItem.title, color = ElectricCyan, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    HorizontalDivider(color = OutlineSubtle)
                    if (state.mediaInfoLines.isEmpty()) Text("Inspecting streams…", color = TextSecondary, fontSize = 13.sp)
                    else state.mediaInfoLines.forEach { Text(it, color = TextPrimary, fontSize = 12.sp) }
                }
            },
            confirmButton = { TextButton(onClick = { showInfoDialog = false }) { Text("Close", color = ElectricCyan) } }
        )
    }
}

@Composable
private fun PlayerSeekBarRow(
    durationMs: Long,
    isSeeking: Boolean,
    sliderPositionMs: Float,
    onSeekChange: (Float) -> Unit,
    onSeekFinish: () -> Unit
) {
    val currentTimeMs by PlayerEngine.positionMs.collectAsState()
    val displayPos = if (isSeeking) sliderPositionMs.toLong() else currentTimeMs
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(FormatUtils.formatDuration(displayPos), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Slider(
            value = if (durationMs > 0L) displayPos.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
            onValueChange = onSeekChange,
            onValueChangeFinished = onSeekFinish,
            valueRange = 0f..(durationMs.coerceAtLeast(1L).toFloat()),
            colors = SliderDefaults.colors(
                thumbColor = ElectricCyan,
                activeTrackColor = ElectricCyan,
                inactiveTrackColor = Color.White.copy(alpha = 0.25f)
            ),
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
        )
        Text(if (durationMs > 0L) FormatUtils.formatDuration(durationMs) else "LIVE", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun StatusPill(text: String, color: Color, onClick: () -> Unit) {
    Surface(
        color = Color.Black.copy(alpha = 0.7f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun ControlChipButton(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val tint = if (active) ElectricCyan else Color.White
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .tvFocusHighlight(RoundedCornerShape(10.dp))
            .background(if (active) ElectricCyan.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(2.dp))
        Text(label, color = tint.copy(alpha = 0.92f), fontSize = 10.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun TrackRow(name: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .tvFocusHighlight(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, color = if (selected) ElectricCyan else TextPrimary, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun GestureHud(mode: HudMode, value: Float, text: String) {
    Surface(color = Color.Black.copy(alpha = 0.74f), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val icon = when (mode) {
                HudMode.BRIGHTNESS -> Icons.Rounded.BrightnessHigh
                HudMode.VOLUME -> Icons.AutoMirrored.Rounded.VolumeUp
                HudMode.DOUBLE_TAP_BACK -> Icons.Rounded.FastRewind
                HudMode.DOUBLE_TAP_FORWARD -> Icons.Rounded.FastForward
                else -> Icons.Rounded.AspectRatio
            }
            Icon(icon, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(30.dp))
            Spacer(Modifier.height(8.dp))
            Text(text = text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (mode == HudMode.BRIGHTNESS || mode == HudMode.VOLUME || mode == HudMode.ZOOM) {
                Spacer(Modifier.height(8.dp))
                Box(modifier = Modifier.width(120.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.25f))) {
                    Box(modifier = Modifier.fillMaxHeight().fillMaxWidth(value.coerceIn(0f, 1f)).background(if (text.contains("BOOST")) ErrorCoral else ElectricCyan))
                }
            }
        }
    }
}

@Composable
private fun AudioVisualizerBackdrop(
    title: String,
    artist: String?,
    formatBadge: String,
    isPlaying: Boolean
) {
    val infinite = rememberInfiniteTransition(label = "audioPulse")
    val pulse by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(animation = tween(1100, easing = LinearEasing), repeatMode = AnimRepeatMode.Reverse),
        label = "pulse"
    )
    Box(
        modifier = Modifier.fillMaxSize().background(Brush.radialGradient(colors = listOf(Color(0xFF172554), Color(0xFF0A0C10)), radius = 1200f)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 32.dp)) {
            Box(
                modifier = Modifier.size((if (isPlaying) 140f * pulse else 140f).dp).clip(CircleShape).background(Brush.linearGradient(listOf(ElectricCyan, IndigoAccent))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = Color(0xFF04131E), modifier = Modifier.size(64.dp))
            }
            Spacer(Modifier.height(28.dp))
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
            if (!artist.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(artist, color = TextSecondary, fontSize = 14.sp)
            }
            Spacer(Modifier.height(10.dp))
            Surface(color = ElectricCyan.copy(alpha = 0.16f), shape = RoundedCornerShape(8.dp)) {
                Text(formatBadge, color = ElectricCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            }
        }
    }
}
