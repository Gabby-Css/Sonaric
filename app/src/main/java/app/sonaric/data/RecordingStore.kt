package app.sonaric.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import app.sonaric.audio.AacM4aSink
import app.sonaric.audio.PcmSink
import app.sonaric.audio.WavSink
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A MediaStore item that is being written and a sink that writes to it. */
class OpenedSink(val uri: Uri, val sink: PcmSink)

/**
 * Recordings live in the shared "Recordings/Sonaric" folder (Music/Sonaric before Android 12) via MediaStore, so
 * they show up in file managers and other apps, and Sonaric needs no storage permission.
 */
class RecordingStore(private val context: Context, private val meta: MetaStore) {
    private val resolver = context.contentResolver
    private val collection: Uri = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val relativePath: String =
        if (Build.VERSION.SDK_INT >= 31) "Recordings/Sonaric" else "Music/Sonaric"

    fun defaultName(): String =
        "Rec " + SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.US).format(Date())

    /** Creates the pending file and the encoder/writer for it. Cleans up fully on failure. */
    @Throws(IOException::class)
    fun openSink(baseName: String, quality: Quality, sampleRate: Int): OpenedSink =
        openSink(baseName, quality.extension, quality.mime) { pfd ->
            if (quality.lossless) WavSink(pfd, sampleRate) else AacM4aSink(pfd, sampleRate, quality.bitrate)
        }

    /** Output for processed copies: same container rules but with an explicit bitrate. */
    @Throws(IOException::class)
    fun openCopySink(baseName: String, lossless: Boolean, sampleRate: Int, bitrate: Int): OpenedSink =
        openSink(baseName, if (lossless) "wav" else "m4a", if (lossless) "audio/x-wav" else "audio/mp4") { pfd ->
            if (lossless) WavSink(pfd, sampleRate) else AacM4aSink(pfd, sampleRate, bitrate)
        }

    private fun openSink(
        baseName: String,
        extension: String,
        mime: String,
        factory: (android.os.ParcelFileDescriptor) -> PcmSink,
    ): OpenedSink {
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "$baseName.$extension")
            put(MediaStore.Audio.Media.TITLE, baseName)
            put(MediaStore.Audio.Media.MIME_TYPE, mime)
            put(MediaStore.Audio.Media.RELATIVE_PATH, relativePath)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("Could not create the file")
        val pfd = try {
            resolver.openFileDescriptor(uri, "rw")
        } catch (e: Exception) {
            null
        }
        if (pfd == null) {
            resolver.delete(uri, null, null)
            throw IOException("Could not open the file for writing")
        }
        return try {
            OpenedSink(uri, factory(pfd))
        } catch (e: Exception) {
            try {
                pfd.close()
            } catch (ignored: Exception) {
            }
            resolver.delete(uri, null, null)
            throw if (e is IOException) e else IOException(e.message ?: "Could not start the encoder", e)
        }
    }

    fun publish(uri: Uri) {
        val values = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
        resolver.update(uri, values, null, null)
    }

    fun discard(uri: Uri) {
        try {
            resolver.delete(uri, null, null)
        } catch (ignored: Exception) {
        }
    }

    fun list(): List<Recording> {
        val out = ArrayList<Recording>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.MIME_TYPE,
        )
        val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
        val args = arrayOf("%Sonaric/")
        try {
            resolver.query(collection, projection, selection, args, "${MediaStore.Audio.Media.DATE_ADDED} DESC")
                ?.use { c ->
                    val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                    val iDur = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val iSize = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                    val iAdded = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                    val iMime = c.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                    while (c.moveToNext()) {
                        val id = c.getLong(iId)
                        val file = c.getString(iName) ?: "Recording"
                        var dur = if (c.isNull(iDur)) 0L else c.getLong(iDur)
                        if (dur <= 0L) dur = meta.duration(id)
                        out.add(
                            Recording(
                                id = id,
                                uri = ContentUris.withAppendedId(collection, id),
                                name = file.substringBeforeLast('.'),
                                fileName = file,
                                durationMs = dur,
                                sizeBytes = if (c.isNull(iSize)) 0L else c.getLong(iSize),
                                addedSec = c.getLong(iAdded),
                                mime = c.getString(iMime) ?: "audio/mp4",
                            ),
                        )
                    }
                }
        } catch (e: SecurityException) {
            return emptyList()
        }
        return out
    }

    fun rename(rec: Recording, newName: String): Boolean {
        val clean = newName.trim().replace(Regex("[\\\\/:*?\"<>|]"), "-").take(80)
        if (clean.isEmpty()) return false
        val ext = rec.fileName.substringAfterLast('.', "m4a")
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "$clean.$ext")
            put(MediaStore.Audio.Media.TITLE, clean)
        }
        return try {
            resolver.update(rec.uri, values, null, null) > 0
        } catch (e: Exception) {
            false
        }
    }

    fun delete(rec: Recording): Boolean {
        val ok = try {
            resolver.delete(rec.uri, null, null) > 0
        } catch (e: Exception) {
            false
        }
        if (ok) meta.remove(rec.id)
        return ok
    }

    fun freeBytes(): Long = try {
        StatFs(Environment.getExternalStorageDirectory().path).availableBytes
    } catch (e: Exception) {
        Long.MAX_VALUE
    }
}
