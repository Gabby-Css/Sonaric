package app.sonaric.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sonaric.AppGraph
import app.sonaric.data.Recording
import java.text.DateFormat
import java.util.Date

class EnhanceTarget(val uri: Uri, val name: String)

@Composable
fun LibraryScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val list by vm.library.collectAsStateWithLifecycle()
    val loaded by vm.libraryLoaded.collectAsStateWithLifecycle()
    val player by vm.player.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var renaming by remember { mutableStateOf<Recording?>(null) }
    var deleting by remember { mutableStateOf<Recording?>(null) }
    var enhanceTarget by remember { mutableStateOf<EnhanceTarget?>(null) }

    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) enhanceTarget = EnhanceTarget(uri, displayName(ctx, uri))
    }

    val filtered = remember(list, query) {
        if (query.isBlank()) list else list.filter { it.name.contains(query.trim(), ignoreCase = true) }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Library", style = T.title, color = Brand.Text)
                Text(
                    if (list.isEmpty()) "Recordings you save appear here" else "${list.size} recording${if (list.size == 1) "" else "s"}",
                    style = T.caption, color = Brand.TextMuted,
                )
            }
            SecondaryButton("Clean a file", Glyph.Sparkle, onClick = { pickFile.launch(arrayOf("audio/*")) })
        }

        if (list.size > 3) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                placeholder = { Text("Search recordings", color = Brand.TextMuted) },
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                shape = RoundedCornerShape(16.dp),
                colors = fieldColors(),
            )
        }

        when {
            !loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Loading…", style = T.body, color = Brand.TextMuted)
            }
            list.isEmpty() -> EmptyLibrary()
            filtered.isEmpty() -> Box(Modifier.fillMaxSize().padding(top = 32.dp), contentAlignment = Alignment.TopCenter) {
                Text("Nothing matches \"$query\"", style = T.body, color = Brand.TextMuted)
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(filtered, key = { it.id }) { rec ->
                    RecordingRow(rec, playing = player.recording?.id == rec.id) { AppGraph.player.open(rec) }
                }
            }
        }
    }

    val open = player.recording
    if (open != null) {
        PlayerSheet(
            vm = vm,
            rec = open,
            onShare = { shareRecording(ctx, open) },
            onRename = { renaming = open },
            onDelete = { deleting = open },
            onEnhance = { enhanceTarget = EnhanceTarget(open.uri, open.name) },
        )
    }

    val target = enhanceTarget
    if (target != null) {
        EnhanceSheet(vm, target, onDismiss = { enhanceTarget = null })
    }

    val rn = renaming
    if (rn != null) {
        var text by remember(rn.id) { mutableStateOf(rn.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            containerColor = Brand.Surface,
            titleContentColor = Brand.Text,
            textContentColor = Brand.Text,
            title = { Text("Rename recording", style = T.heading) },
            text = {
                OutlinedTextField(
                    value = text, onValueChange = { text = it }, singleLine = true,
                    shape = RoundedCornerShape(14.dp), colors = fieldColors(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.rename(rn, text)
                    renaming = null
                }) { Text("Save", color = Brand.Cyan) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel", color = Brand.TextMuted) } },
        )
    }

    val del = deleting
    if (del != null) {
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = Brand.Surface,
            titleContentColor = Brand.Text,
            textContentColor = Brand.TextMuted,
            title = { Text("Delete this recording?", style = T.heading) },
            text = { Text("\"${del.name}\" will be removed from your phone. This can't be undone.", style = T.body) },
            confirmButton = {
                TextButton(onClick = {
                    vm.delete(del)
                    deleting = null
                }) { Text("Delete", color = Brand.Coral) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep it", color = Brand.Text) } },
        )
    }
}

@Composable
fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Brand.Text,
    unfocusedTextColor = Brand.Text,
    cursorColor = Brand.Violet,
    focusedBorderColor = Brand.Violet,
    unfocusedBorderColor = Brand.OutlineStrong,
    focusedContainerColor = Brand.SurfaceHigh,
    unfocusedContainerColor = Brand.SurfaceHigh,
)

@Composable
private fun EmptyLibrary() {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SonaricMark(markSize = 96.dp)
        Spacer(Modifier.size(16.dp))
        Text("No recordings yet", style = T.heading, color = Brand.Text)
        Spacer(Modifier.size(6.dp))
        Text(
            "Press the red button on the Record tab. Your recordings are saved in Recordings/Sonaric, so other apps can open them too.",
            style = T.body, color = Brand.TextMuted, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.size(6.dp))
        Text("You can also clean noise out of any audio file with Clean a file.", style = T.caption, color = Brand.TextMuted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun RecordingRow(rec: Recording, playing: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val date = remember(rec.addedSec) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(rec.addedSec * 1000L))
    }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(shape)
            .background(if (playing) Brand.SurfaceHigh else Brand.Surface)
            .border(1.dp, if (playing) Brand.Violet else Brand.Outline, shape)
            .clickable(role = Role.Button, onClickLabel = "Open ${rec.name}", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Brand.SurfaceHigh).border(1.dp, Brand.OutlineStrong, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            GlyphIcon(Glyph.Play, tint = Brand.Cyan, iconSize = 22.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(rec.name, style = T.bodyStrong, color = Brand.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(date, style = T.caption, color = Brand.TextMuted, maxLines = 1)
            Text(
                (if (rec.durationMs > 0) formatClock(rec.durationMs) + "  ·  " else "") + rec.qualityLabel + "  ·  " + formatSize(rec.sizeBytes),
                style = T.caption, color = Brand.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

fun shareRecording(ctx: Context, rec: Recording) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = rec.mime
        putExtra(Intent.EXTRA_STREAM, rec.uri)
        clipData = ClipData.newRawUri(rec.name, rec.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    val chooser = Intent.createChooser(send, "Share recording")
    chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        ctx.startActivity(chooser)
    } catch (ignored: Exception) {
    }
}

fun displayName(ctx: Context, uri: Uri): String {
    try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val n = c.getString(0)
                if (!n.isNullOrBlank()) return n.substringBeforeLast('.')
            }
        }
    } catch (ignored: Exception) {
    }
    return "Audio"
}
