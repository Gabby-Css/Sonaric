package app.sonaric.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.ParcelFileDescriptor
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Destination for mono 16-bit PCM. */
interface PcmSink {
    val bytesWritten: Long
    fun write(pcm: ShortArray, count: Int)
    fun finish()
    fun abort()
}

/** Uncompressed 16-bit mono WAV. The header is patched with the final size on finish. */
class WavSink(pfd: ParcelFileDescriptor, private val sampleRate: Int) : PcmSink {
    private val out = ParcelFileDescriptor.AutoCloseOutputStream(pfd)
    private val channel = out.channel
    private val chunk: ByteBuffer = ByteBuffer.allocate(8192 * 2).order(ByteOrder.LITTLE_ENDIAN)
    private var data = 0L
    private var done = false

    override val bytesWritten: Long get() = data

    init {
        channel.write(header(0L))
    }

    override fun write(pcm: ShortArray, count: Int) {
        var off = 0
        while (off < count) {
            val n = minOf(count - off, chunk.capacity() / 2)
            chunk.clear()
            chunk.asShortBuffer().put(pcm, off, n)
            chunk.position(0)
            chunk.limit(n * 2)
            while (chunk.hasRemaining()) {
                channel.write(chunk)
            }
            off += n
            data += n * 2L
        }
    }

    override fun finish() {
        if (done) return
        done = true
        try {
            channel.position(0)
            channel.write(header(data))
        } finally {
            out.close()
        }
    }

    override fun abort() {
        if (done) return
        done = true
        try {
            out.close()
        } catch (ignored: IOException) {
        }
    }

    private fun header(dataBytes: Long): ByteBuffer {
        val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray(Charsets.US_ASCII))
        h.putInt((36L + dataBytes).toInt())
        h.put("WAVE".toByteArray(Charsets.US_ASCII))
        h.put("fmt ".toByteArray(Charsets.US_ASCII))
        h.putInt(16)
        h.putShort(1.toShort())
        h.putShort(1.toShort())
        h.putInt(sampleRate)
        h.putInt(sampleRate * 2)
        h.putShort(2.toShort())
        h.putShort(16.toShort())
        h.put("data".toByteArray(Charsets.US_ASCII))
        h.putInt(dataBytes.toInt())
        h.flip()
        return h
    }
}

/** AAC-LC in an .m4a (MPEG-4) container, mono. Falls back to lower bitrates if the device refuses one. */
class AacM4aSink(
    private val pfd: ParcelFileDescriptor,
    private val sampleRate: Int,
    bitrate: Int,
) : PcmSink {
    private val codec: MediaCodec
    private val muxer: MediaMuxer
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var muxerStarted = false
    private var samplesFed = 0L
    private var written = 0L
    private var done = false

    override val bytesWritten: Long get() = written

    init {
        var created: MediaCodec? = null
        var lastError: Exception? = null
        val ladder = (listOf(bitrate) + listOf(192_000, 128_000, 96_000, 64_000).filter { it < bitrate }).distinct()
        for (br in ladder) {
            try {
                created = createCodec(br)
                break
            } catch (e: Exception) {
                lastError = e
            }
        }
        codec = created ?: throw IOException("This phone has no usable AAC encoder", lastError)
        muxer = try {
            MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } catch (e: Exception) {
            codec.release()
            throw e
        }
    }

    private fun createCodec(bitrate: Int): MediaCodec {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 1)
        format.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        try {
            c.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            c.start()
        } catch (e: Exception) {
            c.release()
            throw e
        }
        return c
    }

    override fun write(pcm: ShortArray, count: Int) {
        var offset = 0
        var stalls = 0
        while (offset < count) {
            val idx = codec.dequeueInputBuffer(10_000L)
            if (idx < 0) {
                drain(false)
                if (++stalls > 500) throw IOException("AAC encoder stalled")
                continue
            }
            stalls = 0
            val buf = codec.getInputBuffer(idx) ?: throw IOException("AAC encoder gave no buffer")
            buf.clear()
            buf.order(ByteOrder.LITTLE_ENDIAN)
            val n = minOf(count - offset, buf.capacity() / 2)
            buf.asShortBuffer().put(pcm, offset, n)
            val ptsUs = samplesFed * 1_000_000L / sampleRate
            codec.queueInputBuffer(idx, 0, n * 2, ptsUs, 0)
            samplesFed += n
            offset += n
            drain(false)
        }
    }

    private fun drain(untilEos: Boolean) {
        var spins = 0
        while (true) {
            val idx = codec.dequeueOutputBuffer(info, if (untilEos) 10_000L else 0L)
            if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!untilEos || ++spins > 500) return
            } else if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxerStarted = true
                }
            } else if (idx >= 0) {
                val buf = codec.getOutputBuffer(idx)
                val isConfig = (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                if (buf != null && info.size > 0 && !isConfig && muxerStarted) {
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    muxer.writeSampleData(track, buf, info)
                    written += info.size
                }
                codec.releaseOutputBuffer(idx, false)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
            }
        }
    }

    override fun finish() {
        if (done) return
        done = true
        try {
            var idx = -1
            var tries = 0
            while (idx < 0 && tries++ < 500) {
                idx = codec.dequeueInputBuffer(10_000L)
                if (idx < 0) drain(false)
            }
            if (idx >= 0) {
                val ptsUs = samplesFed * 1_000_000L / sampleRate
                codec.queueInputBuffer(idx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                drain(true)
            }
        } finally {
            release(stopMuxer = true)
        }
    }

    override fun abort() {
        if (done) return
        done = true
        release(stopMuxer = false)
    }

    private fun release(stopMuxer: Boolean) {
        try {
            codec.stop()
        } catch (ignored: Exception) {
        }
        codec.release()
        try {
            if (stopMuxer && muxerStarted) muxer.stop()
        } catch (ignored: Exception) {
        }
        try {
            muxer.release()
        } catch (ignored: Exception) {
        }
        try {
            pfd.close()
        } catch (ignored: Exception) {
        }
    }
}
