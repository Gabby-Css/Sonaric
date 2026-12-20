package app.sonaric

import android.app.Application
import app.sonaric.audio.MusicController
import app.sonaric.audio.PlayerController
import app.sonaric.data.MetaStore
import app.sonaric.data.Prefs
import app.sonaric.data.RecordingStore

/** Process-wide singletons. Initialised in [SonaricApp.onCreate]. */
object AppGraph {
    private lateinit var app: Application

    fun init(application: Application) {
        app = application
    }

    val prefs: Prefs by lazy { Prefs(app) }
    val meta: MetaStore by lazy { MetaStore(app) }
    val store: RecordingStore by lazy { RecordingStore(app, meta) }
    val music: MusicController by lazy { MusicController(app, prefs) }
    val player: PlayerController by lazy { PlayerController(app, music) }
}
