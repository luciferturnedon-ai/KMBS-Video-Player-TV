package com.omniplay.player.ui.player

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.omniplay.player.model.AspectMode
import com.omniplay.player.model.AudioOutputInfo
import com.omniplay.player.model.AudioOutputMode
import com.omniplay.player.model.AudioSettingsState
import com.omniplay.player.model.EqualizerState
import com.omniplay.player.model.MediaItem
import com.omniplay.player.model.RepeatMode
import com.omniplay.player.model.TrackInfo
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
import com.omniplay.player.ui.theme.tvFocusHighlight
import com.omniplay.player.util.FormatUtils
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerBoostSheet(
    eqState: EqualizerState,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val presets = remember { PlayerEngine.getPresetNames(context) }
    val frequencies = remember { PlayerEngine.getBandFrequencies() }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceDark) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Equalizer, contentDescription = null, tint = ElectricCyan)
                Spacer(Modifier.width(8.dp))
                Text("Equalizer & Volume Boost", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Switch(
                    checked = eqState.enabled,
                    onCheckedChange = { enabled ->
                        PlayerEngine.applyEqualizer(eqState.copy(enabled = enabled))
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF04131E), checkedTrackColor = ElectricCyan)
                )
            }
            Spacer(Modifier.height(10.dp))

            // Volume Boost (0% - 200%)
            val isBoosted = eqState.volumeBoostPercent > 100
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Software Volume Boost", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(
                    "${eqState.volumeBoostPercent}%",
                    color = if (isBoosted) ErrorCoral else ElectricCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Slider(
                value = eqState.volumeBoostPercent.toFloat(),
                onValueChange = { PlayerEngine.setVolumeBoost(it.roundToInt()) },
                valueRange = 0f..200f,
                colors = SliderDefaults.colors(
                    thumbColor = if (isBoosted) ErrorCoral else ElectricCyan,
                    activeTrackColor = if (isBoosted) ErrorCoral else ElectricCyan
                )
            )
            Text(
                text = if (isBoosted) "Boosted above 100% — watch speaker distortion at high volume." else "Slide above 100% to boost quiet videos up to 200%.",
                color = TextSecondary,
                fontSize = 11.sp
            )

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = OutlineSubtle)
            Spacer(Modifier.height(10.dp))

            // Presets
            Text("Presets", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = !eqState.enabled || eqState.presetIndex < 0,
                        onClick = { PlayerEngine.selectEqPreset(-1) },
                        label = { Text("Off / Flat", fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                            selectedLabelColor = ElectricCyan
                        )
                    )
                }
                itemsIndexed(presets) { index, name ->
                    FilterChip(
                        selected = eqState.enabled && eqState.presetIndex == index,
                        onClick = { PlayerEngine.selectEqPreset(index) },
                        label = { Text(name, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                            selectedLabelColor = ElectricCyan
                        )
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            // Preamp
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Pre-amp", color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text("${String.format("%+.1f", eqState.preAmp)} dB", color = IndigoAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Slider(
                value = eqState.preAmp,
                onValueChange = {
                    PlayerEngine.applyEqualizer(eqState.copy(enabled = true, presetIndex = -1, preAmp = it))
                },
                valueRange = -20f..20f,
                colors = SliderDefaults.colors(thumbColor = IndigoAccent, activeTrackColor = IndigoAccent)
            )

            // 10 Frequency Bands
            frequencies.forEachIndexed { idx, freq ->
                val bandAmp = eqState.bands.getOrElse(idx) { 0f }
                val freqLabel = if (freq >= 1000f) "${(freq / 1000f).roundToInt()} kHz" else "${freq.roundToInt()} Hz"
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(freqLabel, color = TextSecondary, fontSize = 11.sp, modifier = Modifier.width(56.dp))
                    Slider(
                        value = bandAmp,
                        onValueChange = { newVal ->
                            val updated = eqState.bands.toMutableList()
                            while (updated.size <= idx) updated.add(0f)
                            updated[idx] = newVal
                            PlayerEngine.applyEqualizer(
                                eqState.copy(enabled = true, presetIndex = -1, bands = updated)
                            )
                        },
                        valueRange = -20f..20f,
                        colors = SliderDefaults.colors(thumbColor = ElectricCyan, activeTrackColor = ElectricCyan),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        String.format("%+.0f", bandAmp),
                        color = TextPrimary,
                        fontSize = 11.sp,
                        modifier = Modifier.width(34.dp)
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AspectRatioSheet(
    aspectMode: AspectMode,
    customWidth: Float,
    customHeight: Float,
    scalePercent: Float,
    cropWidthPercent: Float,
    cropHeightPercent: Float,
    onResetPinchZoom: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceDark) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Crop & Aspect Ratio", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = {
                        PlayerEngine.setAspectConfig(
                            mode = AspectMode.FIT,
                            customW = 16f,
                            customH = 9f,
                            scalePercent = 100f,
                            cropWidthPercent = 100f,
                            cropHeightPercent = 100f
                        )
                        onResetPinchZoom()
                    },
                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                ) {
                    Text("Reset All", color = ElectricCyan, fontWeight = FontWeight.Bold)
                }
            }
            Text("Use remote buttons to pick a preset or widen Horizontal / Vertical independently.", color = TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))

            // Preset Aspect Ratio Buttons
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AspectMode.entries.forEach { mode ->
                    FilterChip(
                        selected = aspectMode == mode,
                        onClick = { PlayerEngine.setAspectConfig(mode = mode) },
                        label = { Text(mode.label, fontSize = 12.sp, fontWeight = if (aspectMode == mode) FontWeight.Bold else FontWeight.Medium) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricCyan.copy(alpha = 0.24f),
                            selectedLabelColor = ElectricCyan
                        ),
                        modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = OutlineSubtle)
            Spacer(Modifier.height(12.dp))

            // Independent Horizontal Widening (Vertical stays LOCKED!)
            ButtonAdjustSection(
                title = "Horizontal Width (Vertical locked)",
                valueText = "${cropWidthPercent.roundToInt()}%",
                accent = ElectricCyan,
                onReset = { PlayerEngine.setAspectConfig(cropWidthPercent = 100f) },
                steps = listOf(
                    "-10%" to { PlayerEngine.setAspectConfig(cropWidthPercent = cropWidthPercent - 10f) },
                    "-5%" to { PlayerEngine.setAspectConfig(cropWidthPercent = cropWidthPercent - 5f) },
                    "-2%" to { PlayerEngine.setAspectConfig(cropWidthPercent = cropWidthPercent - 2f) },
                    "+2%" to { PlayerEngine.setAspectConfig(cropWidthPercent = cropWidthPercent + 2f) },
                    "+5%" to { PlayerEngine.setAspectConfig(cropWidthPercent = cropWidthPercent + 5f) },
                    "+10%" to { PlayerEngine.setAspectConfig(cropWidthPercent = cropWidthPercent + 10f) }
                )
            )

            Spacer(Modifier.height(12.dp))

            // Independent Vertical Widening (Horizontal stays LOCKED!)
            ButtonAdjustSection(
                title = "Vertical Height (Horizontal locked)",
                valueText = "${cropHeightPercent.roundToInt()}%",
                accent = IndigoAccent,
                onReset = { PlayerEngine.setAspectConfig(cropHeightPercent = 100f) },
                steps = listOf(
                    "-10%" to { PlayerEngine.setAspectConfig(cropHeightPercent = cropHeightPercent - 10f) },
                    "-5%" to { PlayerEngine.setAspectConfig(cropHeightPercent = cropHeightPercent - 5f) },
                    "-2%" to { PlayerEngine.setAspectConfig(cropHeightPercent = cropHeightPercent - 2f) },
                    "+2%" to { PlayerEngine.setAspectConfig(cropHeightPercent = cropHeightPercent + 2f) },
                    "+5%" to { PlayerEngine.setAspectConfig(cropHeightPercent = cropHeightPercent + 5f) },
                    "+10%" to { PlayerEngine.setAspectConfig(cropHeightPercent = cropHeightPercent + 10f) }
                )
            )

            Spacer(Modifier.height(12.dp))

            // Uniform Zoom (both axes together)
            ButtonAdjustSection(
                title = "Uniform Zoom",
                valueText = "${scalePercent.roundToInt()}%",
                accent = SuccessMint,
                onReset = { PlayerEngine.setAspectConfig(scalePercent = 100f) },
                steps = listOf(
                    "-10%" to { PlayerEngine.setAspectConfig(scalePercent = scalePercent - 10f) },
                    "-5%" to { PlayerEngine.setAspectConfig(scalePercent = scalePercent - 5f) },
                    "+5%" to { PlayerEngine.setAspectConfig(scalePercent = scalePercent + 5f) },
                    "+10%" to { PlayerEngine.setAspectConfig(scalePercent = scalePercent + 10f) }
                )
            )

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = OutlineSubtle)
            Spacer(Modifier.height(10.dp))

            // Custom Ratio W:H buttons (no sliders!)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Custom W:H Ratio", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(
                    "${customWidth.roundToInt()} : ${customHeight.roundToInt()}  (${String.format("%.2f", customWidth / customHeight.coerceAtLeast(1f))})",
                    color = ElectricCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StepAdjustButton("W -1", ElectricCyan) {
                    PlayerEngine.setAspectConfig(mode = AspectMode.CUSTOM, customW = customWidth - 1f)
                }
                StepAdjustButton("W +1", ElectricCyan) {
                    PlayerEngine.setAspectConfig(mode = AspectMode.CUSTOM, customW = customWidth + 1f)
                }
                StepAdjustButton("H -1", IndigoAccent) {
                    PlayerEngine.setAspectConfig(mode = AspectMode.CUSTOM, customH = customHeight - 1f)
                }
                StepAdjustButton("H +1", IndigoAccent) {
                    PlayerEngine.setAspectConfig(mode = AspectMode.CUSTOM, customH = customHeight + 1f)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioSyncSheet(
    audioDelayMs: Long,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceDark) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Sync, contentDescription = null, tint = ElectricCyan)
                Spacer(Modifier.width(8.dp))
                Text("Audio Sync", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = { PlayerEngine.setAudioDelayMs(0L) },
                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                ) {
                    Text("Reset (0 ms)", color = ElectricCyan, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(6.dp))
            val statusLabel = when {
                audioDelayMs < 0L -> "Hastened (Earlier): ${audioDelayMs} ms"
                audioDelayMs > 0L -> "Delayed (Later): +${audioDelayMs} ms"
                else -> "In Sync (0 ms)"
            }
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = statusLabel,
                    color = if (audioDelayMs == 0L) SuccessMint else ElectricCyan,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
            Spacer(Modifier.height(14.dp))

            Text("Hasten Audio (Play Audio Earlier)", color = ElectricCyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(-500L, -250L, -100L, -50L, -25L).forEach { delta ->
                    StepAdjustButton("$delta ms", ElectricCyan) {
                        PlayerEngine.adjustAudioDelayMs(delta)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text("Delay Audio (Play Audio Later)", color = IndigoAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(25L, 50L, 100L, 250L, 500L).forEach { delta ->
                    StepAdjustButton("+$delta ms", IndigoAccent) {
                        PlayerEngine.adjustAudioDelayMs(delta)
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "If voices happen AFTER lips move, press Hasten (-ms). If voices happen BEFORE lips move, press Delay (+ms). Works live on EXO 4K & VLC.",
                color = TextSecondary,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(22.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ButtonAdjustSection(
    title: String,
    valueText: String,
    accent: Color,
    onReset: () -> Unit,
    steps: List<Pair<String, () -> Unit>>
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(valueText, color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            TextButton(
                onClick = onReset,
                modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
            ) {
                Text("100%", color = TextSecondary, fontSize = 11.sp)
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            steps.forEach { (label, action) ->
                StepAdjustButton(label = label, accent = accent, onClick = action)
            }
        }
    }
}

@Composable
private fun StepAdjustButton(
    label: String,
    accent: Color,
    onClick: () -> Unit
) {
    Surface(
        color = accent.copy(alpha = 0.16f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .tvFocusHighlight(RoundedCornerShape(10.dp), Color.White)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = label,
            color = accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueBottomSheet(
    queue: List<MediaItem>,
    currentIndex: Int,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceDark) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Play Queue (${queue.size})", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(
                onClick = { PlayerEngine.shuffleQueueNow() },
                modifier = Modifier.tvFocusHighlight(RoundedCornerShape(20.dp))
            ) {
                Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", tint = if (shuffleEnabled) ElectricCyan else TextSecondary)
            }
            IconButton(
                onClick = { PlayerEngine.cycleRepeatMode() },
                modifier = Modifier.tvFocusHighlight(RoundedCornerShape(20.dp))
            ) {
                Icon(
                    imageVector = if (repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = "Repeat",
                    tint = if (repeatMode != RepeatMode.OFF) ElectricCyan else TextSecondary
                )
            }
        }
        HorizontalDivider(color = OutlineSubtle)
        if (queue.isEmpty()) {
            Text("Queue is empty.", color = TextSecondary, modifier = Modifier.padding(20.dp))
        } else {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp).padding(bottom = 24.dp)) {
                itemsIndexed(
                    items = queue,
                    key = { idx, item -> "${item.id}_$idx" }
                ) { idx, item ->
                    val isCurrent = idx == currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isCurrent) ElectricCyan.copy(alpha = 0.1f) else Color.Transparent)
                            .tvFocusHighlight(RoundedCornerShape(8.dp))
                            .clickable { PlayerEngine.jumpToQueueIndex(context, idx) }
                            .padding(start = 20.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isCurrent) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                        } else {
                            Text("${idx + 1}", color = TextSecondary, fontSize = 12.sp, modifier = Modifier.width(26.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                item.title,
                                color = if (isCurrent) ElectricCyan else TextPrimary,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${item.formatBadge}${if (item.durationMs > 0L) " • ${FormatUtils.formatDuration(item.durationMs)}" else ""}",
                                color = TextSecondary,
                                fontSize = 11.sp
                            )
                        }
                        if (queue.size > 1 && !isCurrent) {
                            IconButton(onClick = { PlayerEngine.removeFromQueue(idx) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove", tint = TextSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(
    sleepRemainingSec: Long?,
    sleepEndOfTrack: Boolean,
    onDismiss: () -> Unit
) {
    val options = listOf(5, 10, 15, 30, 45, 60, 90, 120)
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceDark) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Timer, contentDescription = null, tint = ElectricCyan)
            Spacer(Modifier.width(8.dp))
            Text("Sleep Timer", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (sleepRemainingSec != null || sleepEndOfTrack) {
                TextButton(onClick = {
                    PlayerEngine.clearSleepTimer()
                    onDismiss()
                }) { Text("Turn Off", color = ErrorCoral) }
            }
        }
        HorizontalDivider(color = OutlineSubtle)
        LazyColumn(modifier = Modifier.padding(bottom = 24.dp)) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            PlayerEngine.setSleepEndOfTrack(true)
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("End of current video / track", color = if (sleepEndOfTrack) ElectricCyan else TextPrimary, modifier = Modifier.weight(1f))
                    if (sleepEndOfTrack) Icon(Icons.Rounded.Check, contentDescription = null, tint = ElectricCyan)
                }
            }
            items(options) { mins ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            PlayerEngine.setSleepTimerMinutes(mins)
                            onDismiss()
                        }
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("$mins minutes", color = TextPrimary)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastBottomSheet(
    devices: List<String>,
    activeCastName: String?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceDark) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Cast, contentDescription = null, tint = ElectricCyan)
            Spacer(Modifier.width(8.dp))
            Text("Cast Playback", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton(onClick = { PlayerEngine.startCastDiscovery(context) }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Rescan", tint = ElectricCyan)
            }
        }
        HorizontalDivider(color = OutlineSubtle)
        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (activeCastName != null) {
                Surface(
                    color = SuccessMint.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Casting to $activeCastName", color = SuccessMint, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        TextButton(onClick = { PlayerEngine.connectCastDevice(null) }) {
                            Icon(Icons.Rounded.Close, contentDescription = null, tint = ErrorCoral, modifier = Modifier.size(16.dp))
                            Text("Stop", color = ErrorCoral)
                        }
                    }
                }
            }
            if (devices.isEmpty()) {
                Text(
                    "Scanning Wi-Fi for Chromecast / renderer receivers… Ensure both devices are on the same Wi-Fi network.",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
            } else {
                devices.forEach { name ->
                    val selected = name == activeCastName
                    Surface(
                        color = SurfaceElevated,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                PlayerEngine.connectCastDevice(if (selected) null else name)
                                onDismiss()
                            }
                    ) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Cast, contentDescription = null, tint = if (selected) SuccessMint else ElectricCyan)
                            Spacer(Modifier.width(12.dp))
                            Text(name, color = TextPrimary, modifier = Modifier.weight(1f))
                            if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = SuccessMint)
                        }
                    }
                }
            }
            Button(
                onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_CAST_SETTINGS)) }
                },
                colors = ButtonDefaults.buttonColors(containerColor = IndigoAccent, contentColor = Color(0xFF0F1028)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Open Android Screen Cast / Miracast", fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AudioSettingsSheet(
    audioSettings: AudioSettingsState,
    audioInfo: AudioOutputInfo,
    audioTracks: List<TrackInfo>,
    usesExoPlayer: Boolean = true,
    onSelectTrack: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val languages = remember {
        listOf("" to "Any", "ENG" to "ENG", "HIN" to "HIN", "TAM" to "TAM", "TEL" to "TEL", "MAL" to "MAL", "KAN" to "KAN", "JPN" to "JPN", "KOR" to "KOR", "SPA" to "SPA")
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = SurfaceDark) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 580.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Audiotrack, contentDescription = null, tint = ElectricCyan)
                Spacer(Modifier.width(8.dp))
                Text("Audio & Dolby Output", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = { PlayerEngine.refreshAudioCapabilities(context) },
                    modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Refresh", color = ElectricCyan, fontSize = 12.sp)
                }
            }

            if (!usesExoPlayer) {
                Surface(
                    color = Color(0xFFFBBF24).copy(alpha = 0.12f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, Color(0xFFFBBF24).copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                ) {
                    Text(
                        text = "Auto / Passthrough / PCM modes and live AudioTrack verification apply to EXO 4K only. LibVLC manages audio output internally.",
                        color = Color(0xFFFBBF24),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // Live Audio Information Card (strictly verified from stream + AudioTrack!)
            Surface(
                color = SurfaceElevated,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, ElectricCyan.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ACTIVE AUDIO PIPELINE", color = ElectricCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    AudioInfoRow("Codec", audioInfo.codecLabel)
                    AudioInfoRow("Language", audioInfo.language ?: "—")
                    AudioInfoRow("Channels", audioInfo.channelLabel)
                    AudioInfoRow("Output Mode", audioSettings.outputMode.label)
                    AudioInfoRow("Output Path", audioInfo.effectiveOutputLabel)
                    AudioInfoRow(
                        "Passthrough",
                        if (audioInfo.isPassthroughActive) "ACTIVE (Bit-exact HDMI)" else "Inactive",
                        valueColor = if (audioInfo.isPassthroughActive) SuccessMint else TextPrimary
                    )
                    AudioInfoRow("Endpoint", audioInfo.endpointSummary)

                    // Verified Format Indicators — lit ONLY when genuinely verified!
                    Spacer(Modifier.height(2.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VerifiedFormatChip("Dolby Digital", audioInfo.isDolbyDigitalVerified)
                        VerifiedFormatChip("Dolby Digital Plus", audioInfo.isDolbyDigitalPlusVerified)
                        VerifiedFormatChip("Dolby TrueHD", audioInfo.isDolbyTrueHdVerified)
                        VerifiedFormatChip("Dolby AC-4", audioInfo.isDolbyAc4Verified)
                        VerifiedFormatChip("Dolby Atmos", audioInfo.isDolbyAtmosVerified, highlightColor = IndigoAccent)
                    }
                    if (audioInfo.isStreamAtmosCandidate && !audioInfo.isDolbyAtmosVerified) {
                        Text(
                            "Stream contains Atmos metadata, but active AudioTrack/endpoint is not outputting verified Atmos.",
                            color = TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                    audioInfo.fallbackReason?.let { reason ->
                        Text(
                            "Note: $reason",
                            color = Color(0xFFFBBF24),
                            fontSize = 11.sp
                        )
                    }
                    Text(
                        "Indicators reflect real stream & hardware AudioTrack output — not a Dolby certification claim.",
                        color = TextSecondary.copy(alpha = 0.78f),
                        fontSize = 9.sp
                    )
                }
            }

            // Output Mode Selector: Auto / Passthrough / PCM
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Audio Output Mode", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    AudioOutputMode.entries.forEach { mode ->
                        val selected = audioSettings.outputMode == mode
                        Surface(
                            color = if (selected) ElectricCyan.copy(alpha = 0.2f) else SurfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .border(1.dp, if (selected) ElectricCyan else OutlineSubtle, RoundedCornerShape(10.dp))
                                .tvFocusHighlight(RoundedCornerShape(10.dp), ElectricCyan)
                                .clickable { PlayerEngine.setAudioOutputMode(context, mode) }
                        ) {
                            Text(
                                text = mode.label,
                                color = if (selected) ElectricCyan else TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
                            )
                        }
                    }
                }
                Text(audioSettings.outputMode.summary, color = TextSecondary, fontSize = 11.sp)
            }

            // Toggles
            HorizontalDivider(color = OutlineSubtle)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Automatic Audio Track Selection", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Prefer highest-quality compatible track for your TV/AVR", color = TextSecondary, fontSize = 11.sp)
                }
                Switch(
                    checked = audioSettings.autoTrackSelection,
                    onCheckedChange = { PlayerEngine.setAutoAudioTrackSelection(context, it) },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF04131E), checkedTrackColor = ElectricCyan)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Audio Compatibility Mode", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Force compatible PCM output (prevents silent playback)", color = TextSecondary, fontSize = 11.sp)
                }
                Switch(
                    checked = audioSettings.compatibilityMode,
                    onCheckedChange = { PlayerEngine.setAudioCompatibilityMode(context, it) },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color(0xFF04131E), checkedTrackColor = ElectricCyan)
                )
            }

            // Preferred Audio Language
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Preferred Audio Language", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    languages.forEach { (code, label) ->
                        val selected = audioSettings.preferredLanguage.equals(code, ignoreCase = true)
                        FilterChip(
                            selected = selected,
                            onClick = { PlayerEngine.setPreferredAudioLanguage(context, code) },
                            label = { Text(label, fontSize = 11.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricCyan.copy(alpha = 0.2f),
                                selectedLabelColor = ElectricCyan
                            ),
                            modifier = Modifier.tvFocusHighlight(RoundedCornerShape(8.dp))
                        )
                    }
                }
            }

            // Selectable Audio Tracks List
            HorizontalDivider(color = OutlineSubtle)
            Text("Audio Tracks (${audioTracks.size})", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            if (audioTracks.isEmpty()) {
                Text("No selectable audio tracks reported yet.", color = TextSecondary, fontSize = 12.sp)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    audioTracks.forEach { track ->
                        Surface(
                            color = if (track.isSelected) ElectricCyan.copy(alpha = 0.14f) else SurfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(
                                    1.dp,
                                    if (track.isSelected) ElectricCyan else OutlineSubtle,
                                    RoundedCornerShape(10.dp)
                                )
                                .tvFocusHighlight(RoundedCornerShape(10.dp), ElectricCyan)
                                .clickable {
                                    onSelectTrack(track.id)
                                    onDismiss()
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.name,
                                        color = if (track.isSelected) ElectricCyan else TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = if (track.isSelected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val meta = buildString {
                                        if (track.channelCount > 0) append("${track.channelCount}ch")
                                        if (track.sampleRateHz > 0) {
                                            if (isNotEmpty()) append(" • ")
                                            append("${track.sampleRateHz / 1000} kHz")
                                        }
                                        if (track.bitrate > 0) {
                                            if (isNotEmpty()) append(" • ")
                                            append("${track.bitrate / 1000} kbps")
                                        }
                                        track.compatibilityNote?.let {
                                            if (isNotEmpty()) append(" • ")
                                            append(it)
                                        }
                                    }
                                    if (meta.isNotBlank()) {
                                        Text(
                                            text = meta,
                                            color = if (track.isCompatible) TextSecondary else ErrorCoral,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                                if (track.isAtmosCandidate) {
                                    Box(
                                        modifier = Modifier
                                            .padding(end = 8.dp)
                                            .background(IndigoAccent.copy(alpha = 0.22f), RoundedCornerShape(5.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    ) {
                                        Text("ATMOS", color = IndigoAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                if (track.isSelected) {
                                    Icon(Icons.Rounded.Check, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun AudioInfoRow(label: String, value: String, valueColor: Color = TextPrimary) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = TextSecondary, fontSize = 11.sp, modifier = Modifier.width(96.dp))
        Text(value, color = valueColor, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun VerifiedFormatChip(label: String, verified: Boolean, highlightColor: Color = SuccessMint) {
    Box(
        modifier = Modifier
            .background(
                if (verified) highlightColor.copy(alpha = 0.18f) else SurfaceDark,
                RoundedCornerShape(6.dp)
            )
            .border(
                1.dp,
                if (verified) highlightColor else OutlineSubtle,
                RoundedCornerShape(6.dp)
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = if (verified) "✓ $label" else label,
            color = if (verified) highlightColor else TextSecondary.copy(alpha = 0.65f),
            fontSize = 10.sp,
            fontWeight = if (verified) FontWeight.Bold else FontWeight.Normal
        )
    }
}
