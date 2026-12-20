package app.sonaric.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sonaric.AppGraph
import app.sonaric.audio.RecStatus
import app.sonaric.audio.RecorderBus
import app.sonaric.service.RecordingService
import kotlinx.coroutines.delay

private const val TAB_RECORD = 0
private const val TAB_LIBRARY = 1
private const val TAB_SETTINGS = 2

private fun hasMic(ctx: Context): Boolean =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

private fun hasNotifications(ctx: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

@Composable
fun SonaricRoot(vm: MainViewModel) {
    val ctx = LocalContext.current
    val rec by vm.rec.collectAsStateWithLifecycle()
    val s by vm.settings.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(TAB_RECORD) }
    var micDenied by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }

    val recording = rec.status == RecStatus.RECORDING || rec.status == RecStatus.PAUSED

    // Screen stays on only while a recording is running, and only if the person wants that.
    val view = LocalView.current
    val keepOn = s.keepScreenOn && recording
    DisposableEffect(keepOn) {
        view.keepScreenOn = keepOn
        onDispose { view.keepScreenOn = false }
    }

    var askedNotifications by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasMic(ctx)) {
            RecordingService.start(ctx)
        } else {
            micDenied = true
        }
    }

    val musicPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val picked = uris.take(100)
            picked.forEach { uri ->
                try {
                    ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (ignored: Exception) {
                }
            }
            AppGraph.music.setQueue(picked)
        }
    }

    val startRecording: () -> Unit = {
        val wanted = ArrayList<String>()
        if (!hasMic(ctx)) wanted.add(Manifest.permission.RECORD_AUDIO)
        if (!hasNotifications(ctx) && !askedNotifications) {
            askedNotifications = true
            wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (wanted.isEmpty()) {
            RecordingService.start(ctx)
        } else {
            permissionLauncher.launch(wanted.toTypedArray())
        }
    }

    LaunchedEffect(rec.message) {
        val message = rec.message
        if (message != null) {
            snackbar.showSnackbar(message, duration = SnackbarDuration.Short)
            RecorderBus.clearMessage()
        }
    }

    // MediaStore can take a moment to show a freshly published file, so look twice.
    LaunchedEffect(rec.savedTick) {
        if (rec.savedTick > 0) {
            vm.refreshLibrary()
            delay(2000)
            vm.refreshLibrary()
        }
    }
    LaunchedEffect(tab) {
        if (tab == TAB_LIBRARY) vm.refreshLibrary()
    }

    BackHandler(enabled = tab != TAB_RECORD) { tab = TAB_RECORD }

    Box(Modifier.fillMaxSize()) {
    GlassBackdrop()
    Scaffold(
        containerColor = Color.Transparent,
        contentColor = Brand.Text,
        snackbarHost = {
            SnackbarHost(snackbar) { data ->
                Snackbar(snackbarData = data, containerColor = Glass.sheet, contentColor = Brand.Text)
            }
        },
        bottomBar = {
            Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(
                    Modifier.fillMaxWidth().glass(RoundedCornerShape(32.dp)).padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    NavItem(tab == TAB_RECORD, Glyph.Mic, "Record") { tab = TAB_RECORD }
                    NavItem(tab == TAB_LIBRARY, Glyph.Library, "Library") { tab = TAB_LIBRARY }
                    NavItem(tab == TAB_SETTINGS, Glyph.Tune, "Settings") { tab = TAB_SETTINGS }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                TAB_LIBRARY -> LibraryScreen(vm)
                TAB_SETTINGS -> SettingsScreen(vm)
                else -> RecordScreen(
                    vm = vm,
                    onStartRequested = startRecording,
                    onPickMusic = { musicPicker.launch(arrayOf("audio/*")) },
                )
            }
        }
    }
    }

    if (micDenied) {
        AlertDialog(
            onDismissRequest = { micDenied = false },
            containerColor = Glass.sheet,
            titleContentColor = Brand.Text,
            textContentColor = Brand.TextMuted,
            title = { Text("Microphone is turned off", style = T.heading) },
            text = {
                Text(
                    "Sonaric needs the microphone to record. Open the app settings, choose Permissions, then Microphone, and allow it.",
                    style = T.body,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    micDenied = false
                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
                    try {
                        ctx.startActivity(intent)
                    } catch (ignored: Exception) {
                    }
                }) { Text("Open settings", color = Brand.Cyan) }
            },
            dismissButton = { TextButton(onClick = { micDenied = false }) { Text("Not now", color = Brand.Text) } },
        )
    }
}

@Composable
private fun RowScope.NavItem(selected: Boolean, glyph: Glyph, label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val tint = if (selected) Brand.Cyan else Brand.TextMuted
    Column(
        Modifier
            .weight(1f)
            .heightIn(min = 56.dp)
            .clip(shape)
            .then(if (selected) Modifier.background(Brand.Cyan.copy(alpha = 0.16f)).border(1.dp, Brand.Cyan.copy(alpha = 0.55f), shape) else Modifier)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        GlyphIcon(glyph, tint = tint)
        Text(label, style = T.caption, color = tint)
    }
}
