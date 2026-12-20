package app.sonaric.audio

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import app.sonaric.data.MetaStore
import app.sonaric.data.RecordingStore
import app.sonaric.dsp.DspChain
import java.io.IOException
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min

data class EnhanceOptions(
    val denoise: Boolean = true,
    val strength: Float = 0.7f,
    val rumbleFilter: Boolean = true,
    val normalize: Boolean = true,
    val leveler: Boolean = false,
    val startMs: Long = 0L,
    /** Long.MAX_VALUE means "to the end". */
    val endMs: Long = Long.MAX_VALUE,
)

class EnhanceResult(val uri: Uri, val id: Long, val name: String, val durationMs: Long)

/**
 * Offline clean-up for any audio file: decode, remove background noise, optionally normalise and trim, then save
 * as a new file. The original is never touched.
 */
object Enhancer {
    fun run(
        context: Context,
        store: RecordingStore,
        meta: MetaStore,
        source: Uri,
        baseName: String,
        opts: EnhanceOptions,
        isCancelled: () -> Boolean,
        onProgress: (Float) -> Unit,
    ): EnhanceResult {
        val info = AudioDecoder.probe(context, source)
        val lossless = info.mime.contains("raw") || info.mime.contains("wav") || info.mime.contains("flac")
        var rate = info.sampleRate

        // Pass 1: find the loudest sample in the range so quiet recordings can be lifted safely.
        var gainDb = 0f
        if (opts.normalize) {
            var peak = 0f
            var pos = 0L
            var startIdx = 0L
            var endIdx = Long.MAX_VALUE
            AudioDecoder.decode(
                context, source, isCancelled,
                onRate = {
                    rate = it
                    startIdx = opts.startMs * it / 1000L
                    endIdx = if (opts.endMs == Long.MAX_VALUE) Long.MAX_VALUE else opts.endMs * it / 1000L
                },
                onProgress = { onProgress(it * 0.25f) },
                onChunk = { buf, n ->
                    for (i in 0 until n) {
                        val idx = pos + i
                        if (idx in startIdx until endIdx) {
                            val a = abs(buf[i].toInt())
                            if (a > peak) peak = a.toFloat()
                        }
                    }
                    pos += n
                    pos < endIdx
                },
            )
            val p = peak / 32768f
            if (p > 1e-4f) {
                gainDb = (20.0 * log10(0.89 / p)).toFloat().coerceIn(0f, 24f)
            }
        }

        val progressBase = if (opts.normalize) 0.25f else 0f
        val cfg = DspChain.Config().also {
            it.sampleRate = rate
            it.gainDb = gainDb
            it.highPassHz = if (opts.rumbleFilter) 90f else 0f
            it.noiseStrength = if (opts.denoise) opts.strength else 0f
            it.leveler = opts.leveler
            it.limiter = true
        }

        var opened: OpenedSinkHolder? = null
        try {
            var chain: DspChain? = null
            var startIdx = 0L
            var endIdx = Long.MAX_VALUE
            var pos = 0L
            var written = 0L
            val buckets = ArrayList<Float>()
            var bucketMax = 0f
            var bucketCount = 0
            var bucketSamples = 4800
            val fin = FloatArray(16_384)
            val fout = FloatArray(16_384 + DspChain.extraCapacity())
            val sout = ShortArray(fout.size)

            AudioDecoder.decode(
                context, source, isCancelled,
                onRate = { r ->
                    rate = r
                    cfg.sampleRate = r
                    chain = DspChain(cfg)
                    startIdx = opts.startMs * r / 1000L
                    endIdx = if (opts.endMs == Long.MAX_VALUE) Long.MAX_VALUE else opts.endMs * r / 1000L
                    bucketSamples = max(1, r / 10)
                    val o = store.openCopySink(baseName, lossless, r, 192_000)
                    opened = OpenedSinkHolder(o.uri, o.sink)
                },
                onProgress = { onProgress(progressBase + it * (1f - progressBase)) },
                onChunk = { buf, n ->
                    val sink = opened!!.sink
                    val c = chain!!
                    var from = 0
                    var to = n
                    if (pos < startIdx) from = min(n.toLong(), startIdx - pos).toInt()
                    if (pos + n > endIdx) to = max(from.toLong(), endIdx - pos).toInt()
                    val count = to - from
                    if (count > 0) {
                        for (i in 0 until count) fin[i] = buf[from + i] / 32768f
                        val m = c.process(fin, count, fout)
                        for (i in 0 until m) {
                            val s = fout[i]
                            sout[i] = (s * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                            bucketMax = max(bucketMax, abs(s))
                        }
                        if (m > 0) sink.write(sout, m)
                        written += m
                        bucketCount += m
                        while (bucketCount >= bucketSamples) {
                            bucketCount -= bucketSamples
                            buckets.add(bucketMax)
                            bucketMax = 0f
                        }
                    }
                    pos += n
                    pos < endIdx
                },
            )

            val holder = opened ?: throw IOException("Nothing to process")
            val c = chain ?: throw IOException("Nothing to process")
            val tail = FloatArray(DspChain.flushCapacity())
            val tailCount = c.flush(tail)
            if (tailCount > 0) {
                val ts = ShortArray(tailCount) { (tail[it] * 32767f).toInt().coerceIn(-32768, 32767).toShort() }
                holder.sink.write(ts, tailCount)
                written += tailCount
                for (i in 0 until tailCount) bucketMax = max(bucketMax, abs(tail[i]))
            }
            buckets.add(bucketMax)
            holder.sink.finish()
            if (written < rate / 10) {
                store.discard(holder.uri)
                opened = null
                throw IOException("The selected range is empty")
            }
            store.publish(holder.uri)
            val id = ContentUris.parseId(holder.uri)
            val durationMs = written * 1000L / rate
            meta.save(id, durationMs, RecorderEngine.downsample(buckets), emptyList())
            opened = null
            onProgress(1f)
            return EnhanceResult(holder.uri, id, baseName, durationMs)
        } catch (t: Throwable) {
            val h = opened
            if (h != null) {
                try {
                    h.sink.abort()
                } catch (ignored: Throwable) {
                }
                store.discard(h.uri)
            }
            throw t
        }
    }

    private class OpenedSinkHolder(val uri: Uri, val sink: PcmSink)

    /** Suggested file name for the cleaned copy. */
    fun cleanName(original: String): String = "$original (clean)"
}
