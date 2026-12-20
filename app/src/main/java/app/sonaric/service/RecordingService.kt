package app.sonaric.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import app.sonaric.AppGraph
import app.sonaric.MainActivity
import app.sonaric.R
import app.sonaric.SonaricApp
import app.sonaric.audio.EngineResult
import app.sonaric.audio.RecStatus
import app.sonaric.audio.RecordConfig
import app.sonaric.audio.RecorderBus
import app.sonaric.audio.RecorderEngine
import app.sonaric.data.OpenedSink
import app.sonaric.data.Settings
import java.util.Locale

/** Keeps the microphone alive with the screen off and owns the recording engine. */
class RecordingService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var engine: RecorderEngine? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var startedMusic = false
    private var qualityLabel = ""

    private val tick = object : Runnable {
        override fun run() {
            val st = RecorderBus.state.value.status
            if (engine != null && (st == RecStatus.RECORDING || st == RecStatus.PAUSED)) {
                notifyNow()
                main.postDelayed(this, 1000L)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording()
            ACTION_PAUSE -> engine?.pause()
            ACTION_RESUME -> engine?.resume()
            ACTION_MARK -> engine?.addMarker()
            ACTION_STOP -> engine?.stop()
        }
        if (engine != null) notifyNow() else stopSelf()
        return START_NOT_STICKY
    }

    private fun startRecording() {
        if (engine != null) return
        SonaricApp.ensureChannel(application)
        val settings = AppGraph.prefs.settings.value
        qualityLabel = settings.quality.label
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIF_ID, buildNotification(0L, false), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, buildNotification(0L, false))
            }
        } catch (e: Exception) {
            RecorderBus.update { it.copy(status = RecStatus.IDLE, message = "Android would not start the recorder. Check the microphone permission.") }
            stopSelf()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            RecorderBus.update { it.copy(status = RecStatus.IDLE, message = "Microphone permission is needed to record.") }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        RecorderBus.update { it.copy(status = RecStatus.STARTING, message = null) }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Sonaric:recording").apply {
            setReferenceCounted(false)
            acquire(6L * 60L * 60L * 1000L)
        }

        val music = AppGraph.music
        startedMusic = false
        if (settings.musicAutoStart && music.state.value.queue.isNotEmpty() && !music.state.value.playing) {
            music.play()
            startedMusic = true
        }

        val store = AppGraph.store
        val name = store.defaultName()
        val e = RecorderEngine(
            context = applicationContext,
            cfg = configFrom(settings),
            openSink = { rate -> store.openSink(name, settings.quality, rate) },
            freeBytes = { store.freeBytes() },
            onDone = { opened, result, error -> handleDone(opened, result, error) },
        )
        engine = e
        e.start()
        main.postDelayed(tick, 1000L)
    }

    private fun configFrom(s: Settings) = RecordConfig(
        sampleRate = s.quality.sampleRate,
        rawSource = s.profile.rawSource,
        echoCancel = s.echoCancel,
        gainDb = s.gainDb,
        highPassHz = if (s.rumbleFilter) 90f else 0f,
        noiseStrength = if (s.noiseOn) s.noiseStrength else 0f,
        leveler = s.leveler,
        deviceNoiseFilter = s.deviceNoiseFilter,
        inputDeviceId = s.inputDeviceId,
    )

    /** Runs on the engine thread once the file is closed. */
    private fun handleDone(opened: OpenedSink?, result: EngineResult?, error: String?) {
        var message: String? = error
        var saved = false
        if (opened != null) {
            if (result != null && result.durationMs >= MIN_SAVE_MS) {
                try {
                    AppGraph.store.publish(opened.uri)
                    val id = ContentUris.parseId(opened.uri)
                    AppGraph.meta.save(id, result.durationMs, result.peaks, result.markersMs)
                    saved = true
                    if (message == null) message = "Saved to Recordings/Sonaric"
                } catch (e: Exception) {
                    AppGraph.store.discard(opened.uri)
                    message = "Could not save the recording"
                }
            } else {
                AppGraph.store.discard(opened.uri)
                if (message == null) message = "Too short, nothing saved"
            }
        }
        val finalMessage = message
        val didSave = saved
        RecorderBus.update {
            it.copy(
                status = RecStatus.IDLE, elapsedMs = 0L, level = 0f, peak = 0f, clipping = false,
                history = FloatArray(0), bytes = 0L, markers = emptyList(), message = finalMessage,
                savedTick = if (didSave) it.savedTick + 1 else it.savedTick,
            )
        }
        main.post { finishService() }
    }

    private fun finishService() {
        main.removeCallbacks(tick)
        releaseWakeLock()
        if (startedMusic) {
            AppGraph.music.pause()
            startedMusic = false
        }
        engine = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.takeIf { it.isHeld }?.release()
        } catch (ignored: Exception) {
        }
        wakeLock = null
    }

    override fun onDestroy() {
        main.removeCallbacks(tick)
        engine?.stop()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun notifyNow() {
        val st = RecorderBus.state.value
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(st.elapsedMs, st.status == RecStatus.PAUSED))
    }

    private fun buildNotification(elapsedMs: Long, paused: Boolean): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val pauseOrResume = if (paused) {
            action(ACTION_RESUME, getString(R.string.notif_resume), 1)
        } else {
            action(ACTION_PAUSE, getString(R.string.notif_pause), 1)
        }
        return NotificationCompat.Builder(this, SonaricApp.CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(if (paused) getString(R.string.notif_paused) else getString(R.string.notif_recording))
            .setContentText(formatClock(elapsedMs) + "  ·  " + qualityLabel)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(pauseOrResume)
            .addAction(action(ACTION_MARK, getString(R.string.notif_marker), 2))
            .addAction(action(ACTION_STOP, getString(R.string.notif_stop), 3))
            .build()
    }

    private fun action(act: String, label: String, code: Int): NotificationCompat.Action {
        val pi = PendingIntent.getService(
            this, code,
            Intent(this, RecordingService::class.java).setAction(act),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Action.Builder(0, label, pi).build()
    }

    private fun formatClock(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
    }

    companion object {
        const val ACTION_START = "app.sonaric.action.START"
        const val ACTION_STOP = "app.sonaric.action.STOP"
        const val ACTION_PAUSE = "app.sonaric.action.PAUSE"
        const val ACTION_RESUME = "app.sonaric.action.RESUME"
        const val ACTION_MARK = "app.sonaric.action.MARK"
        private const val NOTIF_ID = 42
        private const val MIN_SAVE_MS = 500L

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, RecordingService::class.java).setAction(ACTION_START),
            )
        }

        fun send(context: Context, action: String) {
            context.startService(Intent(context, RecordingService::class.java).setAction(action))
        }
    }
}
