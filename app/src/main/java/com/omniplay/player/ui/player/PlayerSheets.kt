package com.omniplay.player.ui.player

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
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
import com.omniplay.player.model.EqualizerState
import com.omniplay.player.model.MediaItem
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
    onResetPinchZoom: () -> Unit,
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
                Text("Custom Aspect Ratio & Scale", color = TextPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    PlayerEngine.setAspectConfig(AspectMode.FIT, 16f, 9f, 100f)
                    onResetPinchZoom()
                }) {
                    Text("Reset", color = ElectricCyan, fontWeight = FontWeight.Bold)
                }
            }
            Text("Like MX Player: choose a preset, set a custom W:H ratio, or fine-tune video scale.", color = TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AspectMode.entries.forEach { mode ->
                    FilterChip(
                        selected = aspectMode == mode,
                        onClick = { PlayerEngine.setAspectConfig(mode) },
                        label = { Text(mode.label, fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = ElectricCyan.copy(alpha = 0.22f),
                            selectedLabelColor = ElectricCyan
                        )
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = OutlineSubtle)
            Spacer(Modifier.height(12.dp))

            // Custom W:H sliders
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Custom Ratio", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(
                    "${customWidth.roundToInt()} : ${customHeight.roundToInt()}  (${String.format("%.2f", customWidth / customHeight.coerceAtLeast(1f))})",
                    color = ElectricCyan,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Width", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.width(48.dp))
                Slider(
                    value = customWidth,
                    onValueChange = { PlayerEngine.setAspectConfig(AspectMode.CUSTOM, customW = it) },
                    valueRange = 1f..32f,
                    colors = SliderDefaults.colors(thumbColor = ElectricCyan, activeTrackColor = ElectricCyan),
                    modifier = Modifier.weight(1f)
                )
                Text("${customWidth.roundToInt()}", color = TextPrimary, fontSize = 12.sp, modifier = Modifier.width(28.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Height", color = TextSecondary, fontSize = 11.sp, modifier = Modifier.width(48.dp))
                Slider(
                    value = customHeight,
                    onValueChange = { PlayerEngine.setAspectConfig(AspectMode.CUSTOM, customH = it) },
                    valueRange = 1f..32f,
                    colors = SliderDefaults.colors(thumbColor = IndigoAccent, activeTrackColor = IndigoAccent),
                    modifier = Modifier.weight(1f)
                )
                Text("${customHeight.roundToInt()}", color = TextPrimary, fontSize = 12.sp, modifier = Modifier.width(28.dp))
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Video Scale / Zoom", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("${scalePercent.roundToInt()}%", color = IndigoAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Slider(
                value = scalePercent,
                onValueChange = { PlayerEngine.setAspectConfig(aspectMode, scalePercent = it) },
                valueRange = 50f..300f,
                colors = SliderDefaults.colors(thumbColor = IndigoAccent, activeTrackColor = IndigoAccent)
            )
            Text("Tip: You can also pinch with two fingers on the video to zoom & pan!", color = TextSecondary, fontSize = 11.sp)
            Spacer(Modifier.height(20.dp))
        }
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
            IconButton(onClick = { PlayerEngine.shuffleQueueNow() }) {
                Icon(Icons.Rounded.Shuffle, contentDescription = "Shuffle", tint = if (shuffleEnabled) ElectricCyan else TextSecondary)
            }
            IconButton(onClick = { PlayerEngine.cycleRepeatMode() }) {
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
                itemsIndexed(queue) { idx, item ->
                    val isCurrent = idx == currentIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isCurrent) ElectricCyan.copy(alpha = 0.1f) else Color.Transparent)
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
