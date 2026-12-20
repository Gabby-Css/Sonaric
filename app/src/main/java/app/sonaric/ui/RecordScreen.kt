package app.sonaric.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sonaric.AppGraph
import app.sonaric.audio.RecStatus
import app.sonaric.data.Profile
import app.sonaric.data.Quality
import app.sonaric.service.RecordingService
import kotlin.math.roundToInt

@Composable
fun RecordScreen(vm: MainViewModel, onStartRequested: () -> Unit, onPickMusic: () -> Unit) {
    val rec by vm.rec.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    val music by vm.music.collectAsStateWithLifecycle()
    val headphones by vm.headphones.collectAsStateWithLifecycle()
    val inputs by vm.inputs.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current

    val recording = rec.status == RecStatus.RECORDING || rec.status == RecStatus.PAUSED
    val busy = rec.status != RecStatus.IDLE
    val locked = busy

    val freeBytes = remember(busy) { AppGraph.store.freeBytes() }
    val secondsLeft = if (freeBytes == Long.MAX_VALUE) 0L else freeBytes / s.quality.bytesPerSecond

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            SonaricMark(markSize = 36.dp)
            Spacer(Modifier.width(10.dp))
            Text("Sonaric", style = T.title, color = Brand.Text, modifier = Modifier.weight(1f))
            RoutePill(headphones)
        }

        // ---- hero: timer + live meter
        Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            StatusPill(rec.status)
            Text(
                formatClock(rec.elapsedMs),
                style = T.timer,
                color = Brand.Text,
                modifier = Modifier.semantics { contentDescription = "Elapsed time ${formatClock(rec.elapsedMs)}" },
            )
            val sub = buildString {
                append(s.quality.label).append("  ·  ").append(s.quality.detail)
                if (recording && rec.bytes > 0) append("  ·  ").append(formatSize(rec.bytes))
                else if (secondsLeft > 0) append("  ·  ").append(formatHours(secondsLeft)).append(" free")
            }
            Text(sub, style = T.caption, color = Brand.TextMuted, textAlign = TextAlign.Center)
            LiveWave(
                history = rec.history,
                active = recording && rec.status == RecStatus.RECORDING,
                modifier = Modifier.fillMaxWidth().height(72.dp).padding(top = 10.dp),
            )
            Box(Modifier.heightIn(min = 28.dp).padding(top = 6.dp), contentAlignment = Alignment.Center) {
                if (rec.clipping) {
                    Text("Too loud. Lower the input level.", style = T.label, color = Brand.Amber)
                } else if (recording) {
                    Text("Level ${levelDb(rec.level)} dB", style = T.caption, color = Brand.TextMuted)
                }
            }
        }

        // ---- transport
        Row(
            Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SideButton(
                glyph = Glyph.Flag,
                label = "Add marker",
                enabled = recording,
                onClick = {
                    if (s.haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    RecordingService.send(ctx, RecordingService.ACTION_MARK)
                },
            )
            RecordButton(
                status = rec.status,
                level = rec.level,
                onClick = {
                    if (s.haptics) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    when (rec.status) {
                        RecStatus.IDLE -> onStartRequested()
                        RecStatus.RECORDING, RecStatus.PAUSED -> RecordingService.send(ctx, RecordingService.ACTION_STOP)
                        else -> Unit
                    }
                },
            )
            SideButton(
                glyph = if (rec.status == RecStatus.PAUSED) Glyph.Play else Glyph.Pause,
                label = if (rec.status == RecStatus.PAUSED) "Resume recording" else "Pause recording",
                enabled = recording,
                onClick = {
                    RecordingService.send(
                        ctx,
                        if (rec.status == RecStatus.PAUSED) RecordingService.ACTION_RESUME else RecordingService.ACTION_PAUSE,
                    )
                },
            )
        }
        if (rec.markers.isNotEmpty()) {
            Text(
                "${rec.markers.size} marker${if (rec.markers.size == 1) "" else "s"}",
                style = T.caption, color = Brand.Amber, modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }

        // ---- settings cards
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MusicPanel(vm, onPickMusic, headphones, recording)
            SoundPanel(vm, locked, inputs)
            QualityPanel(vm, locked)
        }
    }
}

private fun levelDb(level: Float): Int = (level * 60f - 60f).roundToInt()

@Composable
private fun RoutePill(headphones: Boolean) {
    val shape = RoundedCornerShape(50)
    Row(
        Modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(Brand.SurfaceHigh)
            .border(1.dp, Brand.Outline, shape)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlyphIcon(if (headphones) Glyph.Headphones else Glyph.Speaker, tint = if (headphones) Brand.Mint else Brand.Amber, iconSize = 18.dp)
        Spacer(Modifier.width(6.dp))
        Text(if (headphones) "Headphones" else "Speaker", style = T.caption, color = Brand.Text)
    }
}

@Composable
private fun StatusPill(status: RecStatus) {
    val (text, color) = when (status) {
        RecStatus.IDLE -> "READY" to Brand.TextMuted
        RecStatus.STARTING -> "STARTING" to Brand.Amber
        RecStatus.RECORDING -> "RECORDING" to Brand.Coral
        RecStatus.PAUSED -> "PAUSED" to Brand.Amber
        RecStatus.SAVING -> "SAVING" to Brand.Cyan
    }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(text, style = T.label, color = color)
    }
}

@Composable
private fun SideButton(glyph: Glyph, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(64.dp)
            .alpha(if (enabled) 1f else 0.35f)
            .clip(CircleShape)
            .background(Brand.SurfaceHigh)
            .border(1.dp, Brand.OutlineStrong, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, tint = Brand.Text, iconSize = 28.dp)
    }
}

@Composable
private fun RecordButton(status: RecStatus, level: Float, onClick: () -> Unit) {
    val active = status == RecStatus.RECORDING || status == RecStatus.PAUSED
    val enabled = status == RecStatus.IDLE || active
    val target = if (status == RecStatus.RECORDING) 1f + level * 0.28f else 1f
    val halo by animateFloatAsState(target, tween(90), label = "halo")
    val label = if (active) "Stop and save recording" else "Start recording"
    Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(92.dp)
                .graphicsLayer {
                    scaleX = halo
                    scaleY = halo
                }
                .clip(CircleShape)
                .background(Brand.Coral.copy(alpha = 0.22f)),
        )
        Box(
            Modifier
                .size(84.dp)
                .alpha(if (enabled) 1f else 0.5f)
                .clip(CircleShape)
                .background(Brand.recordBrush)
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            if (active) {
                GlyphIcon(Glyph.Stop, tint = Color.White, iconSize = 34.dp)
            } else {
                GlyphIcon(Glyph.Mic, tint = Color.White, iconSize = 38.dp)
            }
        }
    }
}

// ---------------------------------------------------------------- music mixer

@Composable
private fun MusicPanel(vm: MainViewModel, onPick: () -> Unit, headphones: Boolean, recording: Boolean) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val m by vm.music.collectAsStateWithLifecycle()
    val controller = AppGraph.music
    Panel {
        PanelTitle(
            "Backing music",
            trailing = {
                if (m.queue.isNotEmpty()) {
                    TextButton(onClick = onPick) { Text(if (m.queue.size > 1) "Change (${m.queue.size})" else "Change", color = Brand.Cyan) }
                }
            },
        )
        if (m.queue.isEmpty()) {
            Text(
                "Play a song while you record. Pick one or more tracks from your phone.",
                style = T.body, color = Brand.TextMuted,
            )
            Spacer(Modifier.height(12.dp))
            PrimaryButton("Choose music", Glyph.Music, onPick)
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.current?.title ?: "—", style = T.bodyStrong, color = Brand.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${formatClock(m.positionMs.toLong())} / ${formatClock(m.durationMs.toLong())}" +
                            if (m.queue.size > 1) "  ·  track ${m.index + 1} of ${m.queue.size}" else "",
                        style = T.caption, color = Brand.TextMuted,
                    )
                }
            }
            LinearProgressIndicator(
                progress = { if (m.durationMs > 0) m.positionMs.toFloat() / m.durationMs else 0f },
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp).height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = Brand.Violet,
                trackColor = Color(0xFF4A4F8C),
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MiniButton(Glyph.Prev, "Previous track", true) { controller.previous() }
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Brand.Violet)
                        .clickable(role = Role.Button, onClickLabel = if (m.playing) "Pause music" else "Play music") { controller.toggle() }
                        .semantics { contentDescription = if (m.playing) "Pause music" else "Play music" },
                    contentAlignment = Alignment.Center,
                ) {
                    GlyphIcon(if (m.playing) Glyph.Pause else Glyph.Play, tint = Brand.Ink, iconSize = 28.dp)
                }
                MiniButton(Glyph.Next, "Next track", true) { controller.next() }
            }
            Spacer(Modifier.height(8.dp))
            SliderRow(
                label = "Music volume",
                valueText = "${(s.musicVolume * 100).roundToInt()}%",
                value = s.musicVolume,
                onChange = { controller.setVolume(it) },
                range = 0f..1f,
            )
            Text("Loudness boost (dB)", style = T.body, color = Brand.Text, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Off", 3 to "+3", 6 to "+6", 9 to "+9", 12 to "+12").forEach { (db, label) ->
                    ChoiceChip(label, s.musicBoostDb == db, onClick = { controller.setBoost(db) }, modifier = Modifier.weight(1f), contentPadding = 4.dp)
                }
            }
            Spacer(Modifier.height(4.dp))
            ToggleRow("Start with recording", "Music begins when you press record", s.musicAutoStart, { v -> vm.update { it.copy(musicAutoStart = v) } })
            ToggleRow("Loop playlist", null, s.musicLoop, { v -> vm.update { it.copy(musicLoop = v) } })
            if (m.error != null) Text(m.error ?: "", style = T.caption, color = Brand.Amber)
            RouteHint(headphones, s.echoCancel, recording, recording || m.playing) { vm.update { it.copy(echoCancel = true) } }
        }
    }
}

@Composable
private fun RouteHint(headphones: Boolean, echoCancel: Boolean, recording: Boolean, relevant: Boolean, enableEcho: () -> Unit) {
    if (!relevant) return
    val ok = headphones
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Brand.SurfaceHigh)
            .padding(12.dp),
    ) {
        Text(
            if (ok) "Headphones connected. Your voice is recorded without the music." else "Music is playing from the speaker, so the mic will pick it up.",
            style = T.label, color = if (ok) Brand.Mint else Brand.Amber,
        )
        if (!ok && !echoCancel && !recording) {
            Text("Plug in headphones, or turn on echo cancel to reduce it.", style = T.caption, color = Brand.TextMuted, modifier = Modifier.padding(top = 4.dp))
            TextButton(onClick = enableEcho) { Text("Turn on echo cancel", color = Brand.Cyan) }
        }
    }
}

@Composable
private fun MiniButton(glyph: Glyph, label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(48.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        GlyphIcon(glyph, tint = Brand.Text, iconSize = 26.dp)
    }
}

@Composable
fun PrimaryButton(text: String, glyph: Glyph?, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(Brand.Violet)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) {
            GlyphIcon(glyph, tint = Brand.Ink, iconSize = 22.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = T.bodyStrong, color = Brand.Ink)
    }
}

@Composable
fun SecondaryButton(text: String, glyph: Glyph?, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, danger: Boolean = false) {
    val shape = RoundedCornerShape(50)
    val tint = if (danger) Brand.Coral else Brand.Text
    Row(
        modifier
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(Brand.SurfaceHigh)
            .border(1.dp, Brand.OutlineStrong, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) {
            GlyphIcon(glyph, tint = tint, iconSize = 20.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = T.label, color = tint)
    }
}

// ---------------------------------------------------------------- sound / noise

@Composable
private fun SoundPanel(vm: MainViewModel, locked: Boolean, inputs: List<InputChoice>) {
    val s by vm.settings.collectAsStateWithLifecycle()
    Panel {
        PanelTitle("Sound", trailing = { if (locked) Text("Locked while recording", style = T.caption, color = Brand.TextMuted) })
        Text("What are you recording?", style = T.caption, color = Brand.TextMuted, modifier = Modifier.padding(bottom = 8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Profile.values().take(2).forEach { p ->
                ChoiceChip(p.label, s.profile == p, onClick = { vm.applyProfile(p) }, enabled = !locked, modifier = Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Profile.values().drop(2).forEach { p ->
                ChoiceChip(p.label, s.profile == p, onClick = { vm.applyProfile(p) }, enabled = !locked, modifier = Modifier.weight(1f))
            }
        }
        Text(s.profile.blurb, style = T.caption, color = Brand.TextMuted, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(8.dp))
        ToggleRow(
            "Remove background noise",
            "Fans, hiss, hum, traffic and room tone",
            s.noiseOn, { v -> vm.update { it.copy(noiseOn = v) } }, enabled = !locked,
        )
        SliderRow(
            label = "Noise removal strength",
            valueText = when {
                s.noiseStrength < 0.34f -> "Light"
                s.noiseStrength < 0.67f -> "Balanced"
                else -> "Strong"
            },
            value = s.noiseStrength,
            onChange = { v -> vm.update { it.copy(noiseStrength = v) } },
            range = 0.1f..1f,
            enabled = !locked && s.noiseOn,
        )
        ToggleRow("Cut low rumble", "Removes handling thumps and wind below 90 Hz", s.rumbleFilter, { v -> vm.update { it.copy(rumbleFilter = v) } }, enabled = !locked)
        ToggleRow("Even out volume", "Lifts quiet speech, tames loud peaks", s.leveler, { v -> vm.update { it.copy(leveler = v) } }, enabled = !locked)
        SliderRow(
            label = "Input boost",
            valueText = (if (s.gainDb > 0) "+" else "") + s.gainDb.roundToInt() + " dB",
            value = s.gainDb,
            onChange = { v -> vm.update { it.copy(gainDb = v.roundToInt().toFloat()) } },
            range = -12f..24f,
            steps = 35,
            enabled = !locked,
        )
        ToggleRow("Phone noise filter", "Samsung's built-in filter, if your phone has one", s.deviceNoiseFilter, { v -> vm.update { it.copy(deviceNoiseFilter = v) } }, enabled = !locked)
        ToggleRow("Echo cancel", "For music from the speaker. Voice-call style capture", s.echoCancel, { v -> vm.update { it.copy(echoCancel = v) } }, enabled = !locked)
        if (inputs.size > 1) {
            Text("Microphone", style = T.body, color = Brand.Text, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ChoiceChip("Automatic", s.inputDeviceId == 0, onClick = { vm.update { it.copy(inputDeviceId = 0) } }, enabled = !locked, modifier = Modifier.fillMaxWidth())
                inputs.forEach { d ->
                    ChoiceChip(d.label, s.inputDeviceId == d.id, onClick = { vm.update { it.copy(inputDeviceId = d.id) } }, enabled = !locked, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

// ---------------------------------------------------------------- quality

@Composable
private fun QualityPanel(vm: MainViewModel, locked: Boolean) {
    val s by vm.settings.collectAsStateWithLifecycle()
    Panel {
        PanelTitle("Quality", trailing = { if (locked) Text("Locked while recording", style = T.caption, color = Brand.TextMuted) })
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Quality.values().forEach { q ->
                QualityRow(q, selected = s.quality == q, enabled = !locked) { vm.update { it.copy(quality = q) } }
            }
        }
    }
}

@Composable
private fun QualityRow(q: Quality, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val perMin = q.bytesPerSecond * 60
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(shape)
            .background(if (selected) Brand.SurfaceHigh else Brand.Surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) Brand.Violet else Brand.OutlineStrong, shape)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(q.label, style = T.bodyStrong, color = Brand.Text)
            Text(q.tagline, style = T.caption, color = Brand.TextMuted)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(q.detail, style = T.label, color = if (selected) Brand.Cyan else Brand.TextMuted)
            Text("≈ ${formatSize(perMin)} / min", style = T.caption, color = Brand.TextMuted)
        }
    }
}

