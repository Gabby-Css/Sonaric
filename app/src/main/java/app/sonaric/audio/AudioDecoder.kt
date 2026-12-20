package app.sonaric.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.IOException
import java.nio.ByteOrder

/** Decodes any audio file the phone can play into mono 16-bit PCM chunks. */
object AudioDecoder {
    class Info(val sampleRate: Int, val channels: Int, val durationUs: Long, val mime: String)

    fun probe(context: Context, uri: Uri): Info {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            val (_, fmt) = findAudioTrack(ex)
            return Info(
                sampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE),
                channels = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1,
                durationUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L,
                mime = fmt.getString(MediaFormat.KEY_MIME) ?: "",
            )
        } finally {
            ex.release()
        }
    }

    private fun findAudioTrack(ex: MediaExtractor): Pair<Int, MediaFormat> {
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i to f
        }
        throw IOException("No audio found in this file")
    }

    /**
     * Streams decoded mono PCM to [onChunk] (return false to stop early). [onRate] fires once, before the first
     * chunk, with the real output sample rate. [onProgress] gets 0..1 when the file length is known.
     */
    fun decode(
        context: Context,
        uri: Uri,
        isCancelled: () -> Boolean,
        onRate: (Int) -> Unit,
        onProgress: (Float) -> Unit,
        onChunk: (ShortArray, Int) -> Boolean,
    ) {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, uri, null)
            val (track, fmt) = findAudioTrack(ex)
            ex.selectTrack(track)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: throw IOException("Unknown audio format")
            val durationUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L

            val c = MediaCodec.createDecoderByType(mime)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()

            var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1
            var floatPcm = false
            var rateReported = false
            var inputDone = false
            var outputDone = false
            var stop = false
            val info = MediaCodec.BufferInfo()
            var scratch = ShortArray(16_384)

            while (!outputDone && !stop) {
                if (isCancelled()) throw InterruptedException("cancelled")
                if (!inputDone) {
                    val ii = c.dequeueInputBuffer(10_000L)
                    if (ii >= 0) {
                        val ib = c.getInputBuffer(ii) ?: throw IOException("Decoder gave no input buffer")
                        val size = ex.readSampleData(ib, 0)
                        if (size < 0) {
                            c.queueInputBuffer(ii, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, size, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 10_000L)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = c.outputFormat
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) of.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else channels
                    floatPcm = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                        of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                } else if (oi >= 0) {
                    val ob = c.getOutputBuffer(oi)
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        ob.order(ByteOrder.nativeOrder())
                        val ch = if (channels < 1) 1 else channels
                        val frames: Int
                        val shorts = if (floatPcm) null else ob.asShortBuffer()
                        val floats = if (floatPcm) ob.asFloatBuffer() else null
                        frames = (if (floatPcm) floats!!.remaining() else shorts!!.remaining()) / ch
                        if (!rateReported) {
                            rateReported = true
                            onRate(rate)
                        }
                        var done = 0
                        while (done < frames && !stop) {
                            val n = minOf(frames - done, scratch.size)
                            if (ch == 1) {
                                if (floatPcm) {
                                    for (i in 0 until n) scratch[i] = toShort(floats!!.get())
                                } else {
                                    shorts!!.get(scratch, 0, n)
                                }
                            } else {
                                for (i in 0 until n) {
                                    var sum = 0f
                                    for (k in 0 until ch) {
                                        sum += if (floatPcm) floats!!.get() else shorts!!.get() / 32768f
                                    }
                                    scratch[i] = toShort(sum / ch)
                                }
                            }
                            if (!onChunk(scratch, n)) stop = true
                            done += n
                        }
                        if (durationUs > 0) onProgress((info.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 1f))
                    }
                    c.releaseOutputBuffer(oi, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                }
            }
            if (!rateReported) onRate(rate)
        } finally {
            try {
                codec?.stop()
            } catch (ignored: Exception) {
            }
            codec?.release()
            ex.release()
        }
    }

    private fun toShort(f: Float): Short = (f * 32767f).toInt().coerceIn(-32768, 32767).toShort()
}
