package com.detta.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.detta.app.asr.ModelRepository
import com.detta.app.data.HistoryStore
import com.detta.app.data.Prefs
import com.detta.app.service.DictationController
import com.detta.app.update.UpdateManager
import com.detta.app.util.CrashLog

class DettaApp : Application() {

    override fun onCreate() {
        super.onCreate()
        CrashLog.init(this)
        CrashLog.install()
        createChannels()
        Prefs.init(this)
        ModelRepository.init(this)
        HistoryStore.init(this)
        DictationController.init(this)
        UpdateManager.init(this)
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        fun low(id: String, name: String, description: String) =
            NotificationChannel(id, name, NotificationManager.IMPORTANCE_LOW).apply {
                this.description = description
                setShowBadge(false)
            }

        nm.createNotificationChannel(low(CHANNEL_RECORDING, "Registrazione", "Microfono attivo durante la dettatura"))
        nm.createNotificationChannel(low(CHANNEL_OVERLAY, "Bolla di dettatura", "Bolla flottante e registratore sopra le altre app"))
        nm.createNotificationChannel(low(CHANNEL_DOWNLOADS, "Download modelli", "Avanzamento del download dei modelli vocali"))
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Avvisi", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Modelli pronti o download non riusciti"
            },
        )
    }

    companion object {
        const val CHANNEL_RECORDING = "detta_recording"
        const val CHANNEL_OVERLAY = "detta_overlay"
        const val CHANNEL_DOWNLOADS = "detta_downloads"
        const val CHANNEL_ALERTS = "detta_alerts"
    }
}
