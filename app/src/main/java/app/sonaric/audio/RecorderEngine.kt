package app.sonaric.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor as HwNoiseSuppressor
import app.sonaric.data.OpenedSink
import app.sonaric.dsp.DspChain
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

data class RecordConfig(
    val sampleRate: Int,
    val rawSource: Boolean,
    val echoCancel: Boolean,
    val gainDb: Float,
    val highPassHz: Float,
    val noiseStrength: Float,
    val leveler: Boolean,
    val deviceNoiseFilter: Boolean,
    val inputDeviceId: Int,
)

class EngineResult(
    val durationMs: Long,
    val peaks: IntArray,
    val markersMs: List<Long>,
    val bytes: Long,
)

/**
 * Captures the microphone on its own thread, runs the DSP chain, and feeds the encoder.
 * [openSink] is called once the real sample rate is known and must return where to write.
 * [onDone] is always called exactly once, on the engine thread, after everything is closed.
 */
class RecorderEngine(
    private val context: Context,
    private val cfg: RecordConfig,
    private val openSink: (sampleRate: Int) -> OpenedSink,
    private val freeBytes: () -> Long,
    private val onDone: (opened: OpenedSink?, result: EngineResult?, error: String?) -> Unit,
) {
    @Volatile private var paused = false
    @Volatile private var stopRequested = false
    private val markers = CopyOnWriteArrayList<Long>()
    @Volatile private var elapsedMsShared = 0L
    private val thread = Thread({ runLoop() }, "sonaric-recorder")

    fun start() = thread.start()

    fun pause() {
        if (stopRequested || paused) return
        paused = true
        RecorderBus.update { it.copy(status = RecStatus.PAUSED) }
    }

    fun resume() {
        if (stopRequested || !paused) return
        paused = false
        RecorderBus.update { it.copy(status = RecStatus.RECORDING) }
    }

    fun stop() {
        stopRequested = true
        RecorderBus.update { it.copy(status = RecStatus.SAVING) }
    }

    fun addMarker() {
        if (stopRequested) return
        val t = elapsedMsShared
        markers.add(t)
        RecorderBus.update { it.copy(markers = markers.toList()) }
    }

    private class Opened(val record: AudioRecord, val rate: Int)

    @SuppressLint("MissingPermission")
    private fun buildRecord(rate: Int, source: Int): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) return null
        val size = max(minBuf * 4, rate)
        return try {
            val r = AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(size)
                .build()
            if (r.state == AudioRecord.STATE_INITIALIZED) {
                r
            } else {
                r.release()
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun openRecord(): Opened? {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val unprocessedOk = audio.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val preferred = when {
            cfg.echoCancel -> MediaRecorder.AudioSource.VOICE_COMMUNICATION
            cfg.rawSource && unprocessedOk -> MediaRecorder.AudioSource.UNPROCESSED
            else -> MediaRecorder.AudioSource.MIC
        }
        val attempts = listOf(
            cfg.sampleRate to preferred,
            cfg.sampleRate to MediaRecorder.AudioSource.MIC,
            44_100 to preferred,
            44_100 to MediaRecorder.AudioSource.MIC,
            16_000 to MediaRecorder.AudioSource.MIC,
        )
        for ((rate, source) in attempts) {
            val r = buildRecord(rate, source) ?: continue
            if (cfg.inputDeviceId != 0) {
                val dev: AudioDeviceInfo? = audio.getDevices(AudioManager.GET_DEVICES_INPUTS)
                    .firstOrNull { it.id == cfg.inputDeviceId }
                if (dev != null) r.setPreferredDevice(dev)
            }
            return Opened(r, r.sampleRate)
        }
        return null
    }

    private fun levelOf(rms: Double): Float {
        val db = 20.0 * log10(max(rms, 1e-6))
        return ((db + 60.0) / 60.0).coerceIn(0.0, 1.0).toFloat()
    }

    private fun runLoop() {
        var opened: Opened? = null
        var out: OpenedSink? = null
        val effects = ArrayList<AudioEffect>()
        var error: String? = null
        var result: EngineResult? = null
        try {
            opened = openRecord()
            if (opened == null) {
                error = "Could not open the microphone. Another app may be using it."
            } else {
                result = capture(opened, effects) { sink -> out = sink }
                // capture() reports mid-run problems through the shared message below
                error = pendingError
            }
        } catch (t: Throwable) {
            error = t.message ?: "Recording failed"
            if (result == null) {
                // best effort: finish whatever was captured
                try {
                    out?.sink?.finish()
                } catch (ignored: Throwable) {
                    out?.sink?.abort()
                }
            }
        } finally {
            for (e in effects) {
                try {
                    e.release()
                } catch (ignored: Exception) {
                }
            }
            try {
                opened?.record?.release()
            } catch (ignored: Exception) {
            }
        }
        onDone(out, result, error)
    }

    @Volatile private var pendingError: String? = null

    private fun capture(opened: Opened, effects: MutableList<AudioEffect>, setSink: (OpenedSink) -> Unit): EngineResult? {
        val rec = opened.record
        val rate = opened.rate

        if (cfg.deviceNoiseFilter && HwNoiseSuppressor.isAvailable()) {
            HwNoiseSuppressor.create(rec.audioSessionId)?.let { it.setEnabled(true); effects.add(it) }
        }
        if (cfg.echoCancel && AcousticEchoCanceler.isAvailable()) {
            AcousticEchoCanceler.create(rec.audioSessionId)?.let { it.setEnabled(true); effects.add(it) }
        }
        if (cfg.echoCancel && AutomaticGainControl.isAvailable()) {
            AutomaticGainControl.create(rec.audioSessionId)?.let { it.setEnabled(true); effects.add(it) }
        }

        val sinkHolder = openSink(rate)
        setSink(sinkHolder)
        val sink = sinkHolder.sink

        val dsp = DspChain.Config().also {
            it.sampleRate = rate
            it.gainDb = cfg.gainDb
            it.highPassHz = cfg.highPassHz
            it.noiseStrength = cfg.noiseStrength
            it.leveler = cfg.leveler
            it.limiter = true
        }
        val chain = DspChain(dsp)

        val chunk = ShortArray(CHUNK)
        val fin = FloatArray(CHUNK)
        val fout = FloatArray(CHUNK + DspChain.extraCapacity())
        val ftail = FloatArray(DspChain.flushCapacity())
        val sout = ShortArray(CHUNK + DspChain.extraCapacity())
        val stail = ShortArray(DspChain.flushCapacity())

        rec.startRecording()
        if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            sink.abort()
            throw IllegalStateException("Microphone is busy. Close other recording apps and try again.")
        }

        var totalSamples = 0L
        val bucketSamples = max(1, rate / 10)
        var bucketCount = 0
        var bucketMax = 0f
        val buckets = ArrayList<Float>()
        val history = ArrayDeque<Float>()
        var accPeak = 0f
        var accSq = 0.0
        var accN = 0
        var lastUi = System.nanoTime()
        var lastFreeCheck = System.nanoTime()
        var clipUntil = 0L

        RecorderBus.update {
            it.copy(
                status = RecStatus.RECORDING, elapsedMs = 0L, level = 0f, peak = 0f, clipping = false,
                history = FloatArray(0), bytes = 0L, sampleRate = rate, markers = emptyList(), message = null,
            )
        }

        try {
            while (!stopRequested) {
                if (paused) {
                    if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) rec.stop()
                    try {
                        Thread.sleep(40)
                    } catch (e: InterruptedException) {
                        break
                    }
                    continue
                }
                if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    rec.startRecording()
                }
                val n = rec.read(chunk, 0, CHUNK)
                if (n < 0) {
                    pendingError = "The microphone stopped responding. What was recorded so far is saved."
                    break
                }
                if (n == 0) continue

                var pk = 0f
                var sq = 0.0
                for (i in 0 until n) {
                    val v = chunk[i] / 32768f
                    fin[i] = v
                    val a = abs(v)
                    if (a > pk) pk = a
                    sq += v.toDouble() * v
                }
                accPeak = max(accPeak, pk)
                accSq += sq
                accN += n

                val m = chain.process(fin, n, fout)
                for (i in 0 until m) {
                    val s = fout[i]
                    val q = (s * 32767f).toInt().coerceIn(-32768, 32767)
                    sout[i] = q.toShort()
                    val a = abs(s)
                    if (a > bucketMax) bucketMax = a
                }
                if (m > 0) sink.write(sout, m)

                totalSamples += n
                bucketCount += n
                while (bucketCount >= bucketSamples) {
                    bucketCount -= bucketSamples
                    buckets.add(bucketMax)
                    bucketMax = 0f
                }

                val elapsedMs = totalSamples * 1000L / rate
                elapsedMsShared = elapsedMs
                val now = System.nanoTime()
                if (pk >= 0.985f) clipUntil = now + 1_500_000_000L

                if (now - lastUi >= 50_000_000L) {
                    lastUi = now
                    val rms = if (accN > 0) sqrt(accSq / accN) else 0.0
                    val lvl = levelOf(rms)
                    history.addLast(lvl)
                    while (history.size > HISTORY) history.removeFirst()
                    val snapshot = history.toFloatArray()
                    val peakLvl = levelOf(accPeak.toDouble())
                    val clipping = now < clipUntil
                    val bytes = sink.bytesWritten
                    accPeak = 0f
                    accSq = 0.0
                    accN = 0
                    RecorderBus.update {
                        it.copy(
                            elapsedMs = elapsedMs, level = lvl, peak = peakLvl, clipping = clipping,
                            history = snapshot, bytes = bytes,
                        )
                    }
                }
                if (now - lastFreeCheck >= 2_000_000_000L) {
                    lastFreeCheck = now
                    if (freeBytes() < MIN_FREE_BYTES) {
                        pendingError = "Storage is almost full. Recording stopped and saved."
                        break
                    }
                }
            }
        } catch (t: Throwable) {
            pendingError = t.message ?: "Recording stopped unexpectedly. What was recorded is saved."
        }

        try {
            if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) rec.stop()
        } catch (ignored: Exception) {
        }

        return try {
            val tailCount = chain.flush(ftail)
            for (i in 0 until tailCount) {
                stail[i] = (ftail[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                bucketMax = max(bucketMax, abs(ftail[i]))
            }
            if (tailCount > 0) sink.write(stail, tailCount)
            buckets.add(bucketMax)
            val bytes = sink.bytesWritten
            sink.finish()
            EngineResult(
                durationMs = totalSamples * 1000L / rate,
                peaks = downsample(buckets),
                markersMs = markers.toList(),
                bytes = bytes,
            )
        } catch (t: Throwable) {
            pendingError = t.message ?: "Could not finish the file"
            try {
                sink.abort()
            } catch (ignored: Throwable) {
            }
            null
        }
    }

    companion object {
        private const val CHUNK = 1024
        private const val HISTORY = 72
        private const val MIN_FREE_BYTES = 40L * 1024 * 1024
        private const val PEAK_BINS = 96

        /** 0..100 per bin, sqrt-scaled so quiet speech is still visible. */
        fun downsample(buckets: List<Float>): IntArray {
            if (buckets.isEmpty()) return IntArray(0)
            val bins = min(PEAK_BINS, buckets.size)
            val res = IntArray(bins)
            for (b in 0 until bins) {
                val from = (b.toLong() * buckets.size / bins).toInt()
                val to = max(from + 1, ((b + 1).toLong() * buckets.size / bins).toInt())
                var mx = 0f
                for (i in from until min(to, buckets.size)) mx = max(mx, buckets[i])
                res[b] = (sqrt(mx.coerceIn(0f, 1f).toDouble()) * 100.0).toInt().coerceIn(0, 100)
            }
            return res
        }
    }
}
