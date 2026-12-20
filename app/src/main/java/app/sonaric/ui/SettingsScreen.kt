package app.sonaric.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sonaric.AppGraph
import app.sonaric.BuildConfig
import app.sonaric.audio.RecStatus
import app.sonaric.data.Quality

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val rec by vm.rec.collectAsStateWithLifecycle()
    val busy = rec.status != RecStatus.IDLE
    val freeBytes = remember(busy, rec.savedTick) { AppGraph.store.freeBytes() }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.padding(top = 8.dp)) {
            Text("Settings", style = T.title, color = Brand.Text)
            Text("Everything runs on your phone. No account, no uploads.", style = T.caption, color = Brand.TextMuted)
        }

        Panel {
            PanelTitle("While recording")
            ToggleRow(
                "Keep the screen on",
                "Stops the display from sleeping so you can watch the level",
                s.keepScreenOn, { v -> vm.update { it.copy(keepScreenOn = v) } },
            )
            ToggleRow(
                "Haptic feedback",
                "A short buzz when you start, stop or add a marker",
                s.haptics, { v -> vm.update { it.copy(haptics = v) } },
            )
        }

        Panel {
            PanelTitle("Storage")
            Text(
                "Saved in Recordings/Sonaric on your phone, so Files, Gallery and other apps can open them.",
                style = T.body, color = Brand.TextMuted,
            )
            Spacer(Modifier.size(10.dp))
            if (freeBytes != Long.MAX_VALUE) {
                Text("Free space: ${formatSize(freeBytes)}", style = T.bodyStrong, color = Brand.Text)
                Spacer(Modifier.size(6.dp))
                Quality.values().forEach { q ->
                    val seconds = freeBytes / q.bytesPerSecond
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(q.label, style = T.body, color = Brand.Text, modifier = Modifier.weight(1f))
                        Text(
                            "${formatHours(seconds)}  ·  ${formatSize(q.bytesPerSecond * 3600)}/h",
                            style = T.mono, color = Brand.TextMuted,
                        )
                    }
                }
            } else {
                Text("Free space could not be read.", style = T.body, color = Brand.TextMuted)
            }
        }

        Panel {
            PanelTitle("Tips for the best sound")
            Tip("Hold the phone's bottom edge about 20 cm from the speaker and keep fingers off the mic hole.")
            Tip("Use Voice for talks and notes. Use Lecture when the speaker is across the room. Use Studio or Music when you want the sound untouched.")
            Tip("Playing music while recording? Wear headphones. If you use the loudspeaker, turn on Echo cancel on the Record tab.")
            Tip("Noise removal works best on steady noise like fans and hiss. Start at Balanced and raise it only if you still hear the noise.")
            Tip("Recordings are mono. Ultra high saves lossless WAV, about 330 MB per hour.")
        }

        Panel {
            PanelTitle("About")
            Row(verticalAlignment = Alignment.CenterVertically) {
                SonaricMark(markSize = 56.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("Sonaric", style = T.heading, color = Brand.Text)
                    Text("Version ${BuildConfig.VERSION_NAME}", style = T.caption, color = Brand.TextMuted)
                    Text("Voice recorder with noise removal and a built-in music mixer", style = T.caption, color = Brand.TextMuted)
                }
            }
        }
        Spacer(Modifier.size(24.dp))
    }
}

@Composable
private fun Tip(text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.Top) {
        Text("•", style = T.body, color = Brand.Cyan, modifier = Modifier.padding(end = 10.dp))
        Text(text, style = T.body, color = Brand.Text, modifier = Modifier.weight(1f))
    }
}
