package app.sonaric.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Small SharedPreferences-backed settings store exposed as a StateFlow. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("sonaric_settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<Settings> = _settings.asStateFlow()

    @Synchronized
    fun update(block: (Settings) -> Settings) {
        val next = block(_settings.value)
        _settings.value = next
        save(next)
    }

    private fun load(): Settings {
        val d = Settings()
        val queue = sp.getString("music_queue", "").orEmpty()
            .split('\n')
            .filter { it.isNotBlank() }
        return Settings(
            quality = Quality.fromId(sp.getString("quality", d.quality.id)),
            profile = Profile.fromId(sp.getString("profile", d.profile.id)),
            noiseOn = sp.getBoolean("noise_on", d.noiseOn),
            noiseStrength = sp.getFloat("noise_strength", d.noiseStrength).coerceIn(0f, 1f),
            rumbleFilter = sp.getBoolean("rumble", d.rumbleFilter),
            leveler = sp.getBoolean("leveler", d.leveler),
            gainDb = sp.getFloat("gain_db", d.gainDb).coerceIn(-12f, 24f),
            deviceNoiseFilter = sp.getBoolean("device_ns", d.deviceNoiseFilter),
            echoCancel = sp.getBoolean("echo_cancel", d.echoCancel),
            inputDeviceId = sp.getInt("input_device", d.inputDeviceId),
            keepScreenOn = sp.getBoolean("keep_screen_on", d.keepScreenOn),
            haptics = sp.getBoolean("haptics", d.haptics),
            musicVolume = sp.getFloat("music_volume", d.musicVolume).coerceIn(0f, 1f),
            musicBoostDb = sp.getInt("music_boost", d.musicBoostDb).coerceIn(0, 12),
            musicLoop = sp.getBoolean("music_loop", d.musicLoop),
            musicAutoStart = sp.getBoolean("music_auto", d.musicAutoStart),
            musicQueue = queue,
        )
    }

    private fun save(s: Settings) {
        sp.edit()
            .putString("quality", s.quality.id)
            .putString("profile", s.profile.id)
            .putBoolean("noise_on", s.noiseOn)
            .putFloat("noise_strength", s.noiseStrength)
            .putBoolean("rumble", s.rumbleFilter)
            .putBoolean("leveler", s.leveler)
            .putFloat("gain_db", s.gainDb)
            .putBoolean("device_ns", s.deviceNoiseFilter)
            .putBoolean("echo_cancel", s.echoCancel)
            .putInt("input_device", s.inputDeviceId)
            .putBoolean("keep_screen_on", s.keepScreenOn)
            .putBoolean("haptics", s.haptics)
            .putFloat("music_volume", s.musicVolume)
            .putInt("music_boost", s.musicBoostDb)
            .putBoolean("music_loop", s.musicLoop)
            .putBoolean("music_auto", s.musicAutoStart)
            .putString("music_queue", s.musicQueue.joinToString("\n"))
            .apply()
    }
}
