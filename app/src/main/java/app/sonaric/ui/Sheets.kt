package app.sonaric.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sonaric.AppGraph
import app.sonaric.audio.AudioDecoder
import app.sonaric.audio.EnhanceOptions
import app.sonaric.audio.Enhancer
import app.sonaric.data.Recording
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSheet(
    vm: MainViewModel,
    rec: Recording,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onEnhance: () -> Unit,
) {
    val st by vm.player.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val peaks = remember(rec.id) { AppGraph.meta.peaks(rec.id) }
    val markers = remember(rec.id) { AppGraph.meta.markers(rec.id) }
    val player = AppGraph.player

    val total = if (st.durationMs > 0) st.durationMs else rec.durationMs.toInt()
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val shown = if (dragging) dragValue else st.positionMs.toFloat()
    val progress = if (total > 0) (shown / total).coerceIn(0f, 1f) else 0f

    ModalBottomSheet(
        onDismissRequest = { player.close() },
        sheetState = sheetState,
        containerColor = Brand.Surface,
        contentColor = Brand.Text,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
        ) {
            Text(rec.name, style = T.title, color = Brand.Text, maxLines = 2)
            Text(
                (if (total > 0) formatClock(total.toLong()) + "  ·  " else "") + rec.qualityLabel + "  ·  " + formatSize(rec.sizeBytes),
                style = T.caption, color = Brand.TextMuted, modifier = Modifier.padding(top = 2.dp, bottom = 16.dp),
            )
            PeakBars(
                peaks = peaks,
                progress = progress,
                markers = if (total > 0) markers.map { it.toFloat() / total } else emptyList(),
                modifier = Modifier.fillMaxWidth().height(84.dp),
            )
            Slider(
                value = shown.coerceIn(0f, total.coerceAtLeast(1).toFloat()),
                onValueChange = {
                    dragging = true
                    dragValue = it
                },
                onValueChangeFinished = {
                    player.seekTo(dragValue.toInt())
                    dragging = false
                },
                valueRange = 0f..total.coerceAtLeast(1).toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = Brand.Violet,
                    activeTrackColor = Brand.Violet,
                    inactiveTrackColor = Color(0xFF4A4F8C),
                ),
                modifier = Modifier.semantics { contentDescription = "Playback position ${formatClock(shown.toLong())}" },
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatClock(shown.toLong()), style = T.mono, color = Brand.TextMuted, modifier = Modifier.weight(1f))
                Text(formatClock(total.toLong()), style = T.mono, color = Brand.TextMuted)
            }

            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SecondaryButton("−10 s", null, onClick = { player.skip(-10_000) })
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Brand.Violet)
                        .clickable(role = Role.Button, onClickLabel = if (st.playing) "Pause" else "Play") { player.toggle() }
                        .semantics { contentDescription = if (st.playing) "Pause" else "Play" },
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(if (st.playing) Glyph.Pause else Glyph.Play, tint = Brand.Ink, iconSize = 32.dp)
                }
                SecondaryButton("+10 s", null, onClick = { player.skip(10_000) })
            }
            if (st.error != null) {
                Text(st.error ?: "", style = T.label, color = Brand.Amber, modifier = Modifier.padding(bottom = 8.dp))
            }

            Text("Speed", style = T.caption, color = Brand.TextMuted, modifier = Modifier.padding(bottom = 6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0.75f to "0.75×", 1f to "1×", 1.25f to "1.25×", 1.5f to "1.5×", 2f to "2×").forEach { (v, label) ->
                    ChoiceChip(label, st.speed == v, onClick = { player.setSpeed(v) }, modifier = Modifier.weight(1f), contentPadding = 2.dp)
                }
            }

            if (markers.isNotEmpty()) {
                Text("Markers", style = T.caption, color = Brand.TextMuted, modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    markers.forEachIndexed { i, ms ->
                        ChoiceChip("${i + 1} · ${formatClock(ms)}", false, onClick = { player.seekTo(ms.toInt()) })
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Share", Glyph.Share, onShare, Modifier.weight(1f))
                SecondaryButton("Rename", Glyph.Edit, onRename, Modifier.weight(1f))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Clean noise", Glyph.Sparkle, onEnhance, Modifier.weight(1f))
                SecondaryButton("Delete", Glyph.Trash, onDelete, Modifier.weight(1f), danger = true)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnhanceSheet(vm: MainViewModel, target: EnhanceTarget, onDismiss: () -> Unit) {
    val ui by vm.enhance.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var durationMs by remember { mutableLongStateOf(0L) }
    var denoise by remember { mutableStateOf(true) }
    var strength by remember { mutableFloatStateOf(0.7f) }
    var rumble by remember { mutableStateOf(true) }
    var normalize by remember { mutableStateOf(true) }
    var leveler by remember { mutableStateOf(false) }
    var trimStart by remember { mutableFloatStateOf(0f) }
    var trimEnd by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(target.uri) {
        durationMs = withContext(Dispatchers.IO) {
            try {
                AudioDecoder.probe(ctx, target.uri).durationUs / 1000L
            } catch (e: Exception) {
                0L
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            vm.cancelEnhance()
            vm.clearEnhance()
            onDismiss()
        },
        sheetState = sheetState,
        containerColor = Brand.Surface,
        contentColor = Brand.Text,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
        ) {
            Text("Clean up", style = T.title, color = Brand.Text)
            Text(
                target.name + "  ·  a new copy is saved, the original stays untouched",
                style = T.caption, color = Brand.TextMuted, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp),
            )

            val result = ui.result
            when {
                result != null -> {
                    Text("Done. Saved as", style = T.body, color = Brand.Mint)
                    Text(result.name, style = T.bodyStrong, color = Brand.Text, modifier = Modifier.padding(top = 2.dp))
                    Text(
                        formatClock(result.durationMs) + "  ·  find it at the top of your library",
                        style = T.caption, color = Brand.TextMuted, modifier = Modifier.padding(top = 2.dp, bottom = 16.dp),
                    )
                    PrimaryButton("Done", Glyph.Check, onClick = {
                        vm.clearEnhance()
                        onDismiss()
                    })
                }
                ui.running -> {
                    Text("Cleaning… ${(ui.progress * 100).roundToInt()}%", style = T.body, color = Brand.Text)
                    LinearProgressIndicator(
                        progress = { ui.progress },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp).height(6.dp),
                        color = Brand.Violet,
                        trackColor = Color(0xFF4A4F8C),
                    )
                    Text("Longer files take a little while. You can leave this screen on.", style = T.caption, color = Brand.TextMuted)
                    Spacer(Modifier.height(14.dp))
                    SecondaryButton("Cancel", Glyph.Close, onClick = { vm.cancelEnhance() }, modifier = Modifier.fillMaxWidth())
                }
                else -> {
                    ToggleRow("Remove background noise", "Fans, hiss, hum, traffic and room tone", denoise, { denoise = it })
                    SliderRow(
                        label = "Strength",
                        valueText = when {
                            strength < 0.34f -> "Light"
                            strength < 0.67f -> "Balanced"
                            else -> "Strong"
                        },
                        value = strength, onChange = { strength = it }, range = 0.1f..1f, enabled = denoise,
                    )
                    ToggleRow("Cut low rumble", "Removes thumps and wind below 90 Hz", rumble, { rumble = it })
                    ToggleRow("Make it louder", "Lifts the loudest peak to just below clipping", normalize, { normalize = it })
                    ToggleRow("Even out volume", "Lifts quiet speech, tames loud parts", leveler, { leveler = it })
                    if (durationMs > 2000L) {
                        Text("Trim", style = T.body, color = Brand.Text, modifier = Modifier.padding(top = 8.dp))
                        SliderRow(
                            label = "Start at",
                            valueText = formatClock((trimStart * durationMs).toLong()),
                            value = trimStart,
                            onChange = { trimStart = it.coerceAtMost((trimEnd - 1000f / durationMs).coerceAtLeast(0f)) },
                            range = 0f..1f,
                        )
                        SliderRow(
                            label = "End at",
                            valueText = formatClock((trimEnd * durationMs).toLong()),
                            value = trimEnd,
                            onChange = { trimEnd = it.coerceAtLeast((trimStart + 1000f / durationMs).coerceAtMost(1f)) },
                            range = 0f..1f,
                        )
                    }
                    if (ui.error != null) {
                        Text(ui.error ?: "", style = T.label, color = Brand.Amber, modifier = Modifier.padding(top = 8.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    PrimaryButton("Clean and save a copy", Glyph.Sparkle, onClick = {
                        val endMs = if (durationMs <= 0L || trimEnd >= 0.999f) Long.MAX_VALUE else (trimEnd * durationMs).toLong()
                        val startMs = if (durationMs <= 0L) 0L else (trimStart * durationMs).toLong()
                        vm.startEnhance(
                            target.uri,
                            Enhancer.cleanName(target.name),
                            EnhanceOptions(
                                denoise = denoise, strength = strength, rumbleFilter = rumble,
                                normalize = normalize, leveler = leveler, startMs = startMs, endMs = endMs,
                            ),
                        )
                    })
                }
            }
        }
    }
}
