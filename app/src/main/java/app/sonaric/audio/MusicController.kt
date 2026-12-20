package app.sonaric.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.OpenableColumns
import app.sonaric.data.Prefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class Track(val uri: Uri, val title: String)

data class MusicState(
    val queue: List<Track> = emptyList(),
    val index: Int = -1,
    val playing: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val error: String? = null,
) {
    val current: Track? get() = queue.getOrNull(index)
}

/**
 * Backing-track player used while recording. Volume and loudness boost come from [Prefs] so they survive
 * restarts. Call from the main thread only.
 */
class MusicController(private val context: Context, private val prefs: Prefs) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private var player: MediaPlayer? = null
    private var enhancer: LoudnessEnhancer? = null
    private var prepared = false
    private var wantPlay = false
    private var errorStreak = 0
    private var focus: AudioFocusRequest? = null

    private val _state = MutableStateFlow(MusicState())
    val state: StateFlow<MusicState> = _state.asStateFlow()

    private val poll = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && prepared && _state.value.playing) {
                try {
                    val pos = p.currentPosition
                    _state.update { it.copy(positionMs = pos) }
                } catch (ignored: IllegalStateException) {
                }
                main.postDelayed(this, 250L)
            }
        }
    }

    init {
        val saved = prefs.settings.value.musicQueue
            .mapNotNull { runCatching { Uri.parse(it) }.getOrNull() }
        if (saved.isNotEmpty()) {
            _state.value = MusicState(queue = saved.map { Track(it, fallbackTitle(it)) }, index = 0)
            resolveTitles(saved)
        }
    }

    private fun fallbackTitle(uri: Uri): String =
        uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Track"

    /** Reads the real file name from the provider. Done off the main thread because providers can be slow. */
    private fun titleOf(uri: Uri): String {
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) return n.substringBeforeLast('.')
                }
            }
        } catch (ignored: Exception) {
        }
        return fallbackTitle(uri)
    }

    private fun resolveTitles(uris: List<Uri>) {
        Thread {
            val titles = uris.map { titleOf(it) }
            main.post {
                _state.update { s ->
                    if (s.queue.map { it.uri } != uris) {
                        s
                    } else {
                        s.copy(queue = s.queue.mapIndexed { i, t -> Track(t.uri, titles[i]) })
                    }
                }
            }
        }.start()
    }

    fun setQueue(uris: List<Uri>) {
        releasePlayer()
        abandonFocus()
        val tracks = uris.map { Track(it, fallbackTitle(it)) }
        _state.value = MusicState(queue = tracks, index = if (tracks.isEmpty()) -1 else 0)
        prefs.update { it.copy(musicQueue = uris.map(Uri::toString)) }
        if (tracks.isNotEmpty()) {
            resolveTitles(uris)
            load(0, false)
        }
    }

    fun clear() = setQueue(emptyList())

    fun toggle() {
        if (_state.value.playing) pause() else play()
    }

    fun play() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        val p = player
        if (p == null || !prepared) {
            load(s.index.coerceAtLeast(0), true)
            return
        }
        wantPlay = true
        requestFocus()
        try {
            p.start()
            _state.update { it.copy(playing = true, error = null) }
            main.removeCallbacks(poll)
            main.post(poll)
        } catch (e: IllegalStateException) {
            load(s.index.coerceAtLeast(0), true)
        }
    }

    fun pause() {
        wantPlay = false
        val p = player
        if (p != null && prepared) {
            try {
                if (p.isPlaying) p.pause()
            } catch (ignored: IllegalStateException) {
            }
        }
        _state.update { it.copy(playing = false) }
        main.removeCallbacks(poll)
    }

    fun next() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        load((s.index + 1) % s.queue.size, s.playing || wantPlay)
    }

    fun previous() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        if (s.positionMs > 3000) {
            seekTo(0)
        } else {
            load((s.index - 1 + s.queue.size) % s.queue.size, s.playing || wantPlay)
        }
    }

    fun seekTo(ms: Int) {
        val p = player
        if (p != null && prepared) {
            try {
                p.seekTo(ms)
                _state.update { it.copy(positionMs = ms) }
            } catch (ignored: IllegalStateException) {
            }
        }
    }

    fun setVolume(v: Float) {
        prefs.update { it.copy(musicVolume = v.coerceIn(0f, 1f)) }
        applyVolume()
    }

    fun setBoost(db: Int) {
        prefs.update { it.copy(musicBoostDb = db.coerceIn(0, 12)) }
        applyVolume()
    }

    fun applyVolume() {
        val s = prefs.settings.value
        val amp = s.musicVolume * s.musicVolume
        try {
            player?.setVolume(amp, amp)
        } catch (ignored: IllegalStateException) {
        }
        try {
            enhancer?.setTargetGain(s.musicBoostDb * 100)
            enhancer?.setEnabled(s.musicBoostDb > 0)
        } catch (ignored: Exception) {
        }
    }

    fun release() {
        pause()
        releasePlayer()
        abandonFocus()
    }

    private fun load(index: Int, autoPlay: Boolean) {
        releasePlayer()
        val track = _state.value.queue.getOrNull(index) ?: return
        _state.update { it.copy(index = index, playing = false, positionMs = 0, durationMs = 0, error = null) }
        wantPlay = autoPlay
        val p = MediaPlayer()
        player = p
        prepared = false
        try {
            p.setAudioAttributes(attrs)
            p.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
            p.setDataSource(context, track.uri)
            p.setOnPreparedListener { pl ->
                if (pl !== player) return@setOnPreparedListener
                prepared = true
                errorStreak = 0
                attachBoost(pl)
                applyVolume()
                _state.update { it.copy(durationMs = pl.duration) }
                if (wantPlay) {
                    requestFocus()
                    pl.start()
                    _state.update { it.copy(playing = true) }
                    main.removeCallbacks(poll)
                    main.post(poll)
                }
            }
            p.setOnCompletionListener { pl ->
                if (pl === player) onTrackEnd()
            }
            p.setOnErrorListener { pl, _, _ ->
                if (pl === player) onPlayError(track.title)
                true
            }
            p.prepareAsync()
        } catch (e: Exception) {
            onPlayError(track.title)
        }
    }

    private fun attachBoost(p: MediaPlayer) {
        try {
            enhancer?.release()
            enhancer = LoudnessEnhancer(p.audioSessionId)
        } catch (e: Exception) {
            enhancer = null
        }
    }

    private fun onTrackEnd() {
        val s = _state.value
        val next = s.index + 1
        when {
            next < s.queue.size -> load(next, true)
            prefs.settings.value.musicLoop && s.queue.isNotEmpty() -> load(0, true)
            else -> {
                wantPlay = false
                _state.update { it.copy(playing = false, positionMs = 0) }
                main.removeCallbacks(poll)
            }
        }
    }

    private fun onPlayError(title: String) {
        errorStreak++
        val s = _state.value
        releasePlayer()
        if (errorStreak < s.queue.size && s.queue.size > 1) {
            _state.update { it.copy(error = "Skipped \"$title\": can't play it") }
            load((s.index + 1) % s.queue.size, wantPlay)
        } else {
            wantPlay = false
            _state.update { it.copy(playing = false, error = "Can't play \"$title\"") }
        }
    }

    private fun releasePlayer() {
        main.removeCallbacks(poll)
        try {
            enhancer?.release()
        } catch (ignored: Exception) {
        }
        enhancer = null
        val p = player
        player = null
        prepared = false
        if (p != null) {
            p.setOnPreparedListener(null)
            p.setOnCompletionListener(null)
            p.setOnErrorListener(null)
            try {
                p.release()
            } catch (ignored: Exception) {
            }
        }
    }

    private fun requestFocus() {
        if (focus != null) return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    pause()
                }
            }
            .build()
        audio.requestAudioFocus(req)
        focus = req
    }

    private fun abandonFocus() {
        focus?.let { audio.abandonAudioFocusRequest(it) }
        focus = null
    }
}
