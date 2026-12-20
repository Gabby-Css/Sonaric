package app.sonaric.data

import android.net.Uri

enum class Quality(
    val id: String,
    val label: String,
    val sampleRate: Int,
    val bitrate: Int,
    val tagline: String,
) {
    LOW("low", "Low", 22_050, 64_000, "Voice notes, tiny files"),
    MEDIUM("medium", "Medium", 44_100, 128_000, "Everyday, balanced"),
    HIGH("high", "High", 44_100, 192_000, "Clear voice and music"),
    VERY_HIGH("very_high", "Very high", 48_000, 256_000, "Studio-grade AAC"),
    ULTRA("ultra", "Ultra high", 48_000, 0, "Lossless WAV, 48 kHz, 16-bit");

    val lossless: Boolean get() = bitrate == 0
    val extension: String get() = if (lossless) "wav" else "m4a"
    val mime: String get() = if (lossless) "audio/x-wav" else "audio/mp4"
    val bytesPerSecond: Long get() = if (lossless) sampleRate * 2L else bitrate / 8L
    val detail: String
        get() = if (lossless) "WAV ${sampleRate / 1000} kHz" else "AAC ${bitrate / 1000} kbps"

    companion object {
        fun fromId(id: String?): Quality = values().firstOrNull { it.id == id } ?: HIGH
    }
}

enum class Profile(val id: String, val label: String, val blurb: String) {
    VOICE("voice", "Voice", "Talks, notes, interviews"),
    LECTURE("lecture", "Lecture", "Speaker is far away"),
    STUDIO("studio", "Studio", "Raw, nothing added"),
    MUSIC("music", "Music", "Jams and instruments");

    /** Raw profiles skip the phone's own voice processing. */
    val rawSource: Boolean get() = this == STUDIO || this == MUSIC

    companion object {
        fun fromId(id: String?): Profile = values().firstOrNull { it.id == id } ?: VOICE
    }
}

data class Settings(
    val quality: Quality = Quality.HIGH,
    val profile: Profile = Profile.VOICE,
    val noiseOn: Boolean = true,
    val noiseStrength: Float = 0.65f,
    val rumbleFilter: Boolean = true,
    val leveler: Boolean = true,
    val gainDb: Float = 0f,
    val deviceNoiseFilter: Boolean = false,
    val echoCancel: Boolean = false,
    val inputDeviceId: Int = 0,
    val keepScreenOn: Boolean = true,
    val haptics: Boolean = true,
    val musicVolume: Float = 0.7f,
    val musicBoostDb: Int = 0,
    val musicLoop: Boolean = true,
    val musicAutoStart: Boolean = true,
    val musicQueue: List<String> = emptyList(),
) {
    fun withProfile(p: Profile): Settings = when (p) {
        Profile.VOICE -> copy(
            profile = p, noiseOn = true, noiseStrength = 0.65f, rumbleFilter = true,
            leveler = true, gainDb = 0f, echoCancel = false,
        )
        Profile.LECTURE -> copy(
            profile = p, noiseOn = true, noiseStrength = 0.5f, rumbleFilter = true,
            leveler = true, gainDb = 6f, echoCancel = false,
        )
        Profile.STUDIO -> copy(
            profile = p, noiseOn = false, rumbleFilter = false,
            leveler = false, gainDb = 0f, echoCancel = false,
        )
        Profile.MUSIC -> copy(
            profile = p, noiseOn = false, rumbleFilter = false,
            leveler = false, gainDb = 0f, echoCancel = false,
        )
    }
}

data class Recording(
    val id: Long,
    val uri: Uri,
    val name: String,
    val fileName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val addedSec: Long,
    val mime: String,
) {
    val lossless: Boolean get() = mime.contains("wav", ignoreCase = true)

    /** kbit/s derived from file size and length. */
    val kbps: Int get() = if (durationMs > 0) ((sizeBytes * 8) / durationMs).toInt() else 0

    val qualityLabel: String
        get() = when {
            lossless -> "WAV lossless"
            kbps > 0 -> "AAC $kbps kbps"
            else -> "AAC"
        }
}
