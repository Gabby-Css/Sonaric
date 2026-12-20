package app.sonaric.data

import android.content.Context

/** Per-recording extras that MediaStore cannot hold: exact length, waveform peaks, markers. */
class MetaStore(context: Context) {
    private val sp = context.getSharedPreferences("sonaric_meta", Context.MODE_PRIVATE)

    fun save(id: Long, durationMs: Long, peaks: IntArray, markersMs: List<Long>) {
        sp.edit()
            .putLong("d$id", durationMs)
            .putString("p$id", peaks.joinToString(","))
            .putString("m$id", markersMs.joinToString(","))
            .apply()
    }

    fun duration(id: Long): Long = sp.getLong("d$id", 0L)

    fun peaks(id: Long): IntArray =
        sp.getString("p$id", null).orEmpty()
            .split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .toIntArray()

    fun markers(id: Long): List<Long> =
        sp.getString("m$id", null).orEmpty()
            .split(',')
            .mapNotNull { it.trim().toLongOrNull() }

    fun setMarkers(id: Long, markersMs: List<Long>) {
        sp.edit().putString("m$id", markersMs.sorted().joinToString(",")).apply()
    }

    fun remove(id: Long) {
        sp.edit().remove("d$id").remove("p$id").remove("m$id").apply()
    }
}
