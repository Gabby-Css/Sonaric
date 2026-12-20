package app.sonaric.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Handler
import android.os.Looper
import app.sonaric.data.Recording
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class PlayerState(
    val recording: Recording? = null,
    val playing: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val speed: Float = 1f,
    val error: String? = null,
)

/** Plays back one saved recording at a time. Call from the main thread only. */
class PlayerController(private val context: Context, private val music: MusicController) {
    private val main = Handler(Looper.getMainLooper())
    private var player: MediaPlayer? = null
    private var prepared = false
    private var wantPlay = false

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    private val poll = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && prepared && _state.value.playing) {
                try {
                    val pos = p.currentPosition
                    _state.update { it.copy(positionMs = pos) }
                } catch (ignored: IllegalStateException) {
                }
                main.postDelayed(this, 100L)
            }
        }
    }

    fun open(rec: Recording, autoPlay: Boolean = true) {
        if (_state.value.recording?.id == rec.id && player != null) {
            if (autoPlay && !_state.value.playing) toggle()
            return
        }
        music.pause()
        release()
        val speed = _state.value.speed
        _state.value = PlayerState(recording = rec, speed = speed)
        wantPlay = autoPlay
        val p = MediaPlayer()
        player = p
        try {
            p.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            p.setDataSource(context, rec.uri)
            p.setOnPreparedListener { pl ->
                if (pl !== player) return@setOnPreparedListener
                prepared = true
                _state.update { it.copy(durationMs = pl.duration) }
                if (wantPlay) startPlayback(pl)
            }
            p.setOnCompletionListener { pl ->
                if (pl === player) {
                    main.removeCallbacks(poll)
                    _state.update { it.copy(playing = false, positionMs = it.durationMs) }
                }
            }
            p.setOnErrorListener { pl, _, _ ->
                if (pl === player) {
                    _state.update { it.copy(playing = false, error = "Can't play this file") }
                }
                true
            }
            p.prepareAsync()
        } catch (e: Exception) {
            _state.update { it.copy(error = "Can't open this file") }
        }
    }

    private fun startPlayback(p: MediaPlayer) {
        try {
            if (_state.value.positionMs >= _state.value.durationMs - 50 && _state.value.durationMs > 0) {
                p.seekTo(0)
                _state.update { it.copy(positionMs = 0) }
            }
            p.start()
            applySpeed(p, _state.value.speed)
            _state.update { it.copy(playing = true, error = null) }
            main.removeCallbacks(poll)
            main.post(poll)
        } catch (e: Exception) {
            _state.update { it.copy(playing = false, error = "Can't play this file") }
        }
    }

    fun toggle() {
        val p = player ?: return
        if (!prepared) {
            wantPlay = !wantPlay
            return
        }
        if (_state.value.playing) {
            wantPlay = false
            try {
                p.pause()
            } catch (ignored: IllegalStateException) {
            }
            _state.update { it.copy(playing = false) }
            main.removeCallbacks(poll)
        } else {
            wantPlay = true
            music.pause()
            startPlayback(p)
        }
    }

    fun seekTo(ms: Int) {
        val p = player ?: return
        if (!prepared) return
        try {
            p.seekTo(ms)
            _state.update { it.copy(positionMs = ms) }
        } catch (ignored: IllegalStateException) {
        }
    }

    fun skip(deltaMs: Int) {
        val s = _state.value
        seekTo((s.positionMs + deltaMs).coerceIn(0, s.durationMs))
    }

    fun setSpeed(speed: Float) {
        _state.update { it.copy(speed = speed) }
        val p = player ?: return
        if (prepared && _state.value.playing) applySpeed(p, speed)
    }

    private fun applySpeed(p: MediaPlayer, speed: Float) {
        try {
            val params = PlaybackParams()
            params.setSpeed(speed)
            p.setPlaybackParams(params)
        } catch (ignored: Exception) {
        }
    }

    /** Keeps the open recording's name in sync after a rename. */
    fun refreshOpen(rec: Recording) {
        _state.update { if (it.recording?.id == rec.id) it.copy(recording = rec) else it }
    }

    fun close() {
        release()
        _state.update { it.copy(recording = null, playing = false, positionMs = 0, durationMs = 0, error = null) }
    }

    private fun release() {
        main.removeCallbacks(poll)
        val p = player
        player = null
        prepared = false
        wantPlay = false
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
}
