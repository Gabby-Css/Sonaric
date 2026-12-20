package app.sonaric

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager

class SonaricApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
        ensureChannel(this)
    }

    companion object {
        const val CHANNEL_RECORDING = "recording"

        fun ensureChannel(app: Application) {
            val nm = app.getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_RECORDING) == null) {
                val ch = NotificationChannel(
                    CHANNEL_RECORDING,
                    app.getString(R.string.channel_recording),
                    NotificationManager.IMPORTANCE_LOW,
                )
                ch.description = app.getString(R.string.channel_recording_desc)
                ch.setShowBadge(false)
                nm.createNotificationChannel(ch)
            }
        }
    }
}
