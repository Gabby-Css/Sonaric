package app.sonaric.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

enum class RecStatus { IDLE, STARTING, RECORDING, PAUSED, SAVING }

data class RecState(
    val status: RecStatus = RecStatus.IDLE,
    val elapsedMs: Long = 0L,
    /** 0..1, loudness on a -60..0 dBFS scale. */
    val level: Float = 0f,
    val peak: Float = 0f,
    val clipping: Boolean = false,
    val history: FloatArray = FloatArray(0),
    val bytes: Long = 0L,
    val sampleRate: Int = 0,
    val markers: List<Long> = emptyList(),
    /** One-shot message for the UI (saved, error). Cleared by the UI after showing it. */
    val message: String? = null,
    /** Bumps whenever a recording was saved so the library reloads. */
    val savedTick: Int = 0,
)

/** Process-wide channel between the recording service and the UI. */
object RecorderBus {
    val state = MutableStateFlow(RecState())

    fun update(block: (RecState) -> RecState) {
        state.update(block)
    }

    fun clearMessage() {
        state.update { it.copy(message = null) }
    }
}
