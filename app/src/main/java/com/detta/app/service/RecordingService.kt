package com.detta.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import com.detta.app.DettaApp
import com.detta.app.MainActivity
import com.detta.app.R
import com.detta.app.util.CrashLog

/**
 * Servizio in primo piano di tipo "microfono": vive solo tra l'inizio e la
 * fine di una dettatura.
 *
 * Regola di Android: dopo startForegroundService() il servizio deve chiamare
 * startForeground() prima di fermarsi, altrimenti il sistema chiude l'app con
 * ForegroundServiceDidNotStartInTimeException. Per questo:
 *  - startForeground() è la prima cosa fatta in onStartCommand, sempre;
 *  - non si usa stopService() dall'esterno (fermerebbe il servizio prima che
 *    arrivi a onStartCommand): si chiede all'istanza di fermarsi e, se non è
 *    ancora partita, è onStartCommand stesso a fermarsi dopo startForeground().
 */
class RecordingService : Service() {

    companion object {
        private const val EXTRA_TOKEN = "token"
        private const val NOTIFICATION_ID = 11

        @Volatile
        private var instance: RecordingService? = null

        fun start(context: Context, token: Long) {
            val intent = Intent(context, RecordingService::class.java).putExtra(EXTRA_TOKEN, token)
            ContextCompat.startForegroundService(context, intent)
        }

        /**
         * Chiede di fermare il servizio per la registrazione [token], senza usare
         * stopService(): se il servizio non è ancora arrivato a onStartCommand si
         * fermerà da solo quando vedrà che la registrazione non è più attiva.
         */
        fun stop(context: Context, token: Long) {
            val svc = instance ?: return
            svc.handler.post { svc.finishIfActive(token) }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var activeToken = Long.MIN_VALUE

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Sempre per primo e senza condizioni: soddisfa il contratto di
        // startForegroundService() anche se questo start è già obsoleto.
        val foreground = startForegroundCompat()
        val token = intent?.getLongExtra(EXTRA_TOKEN, -1L) ?: -1L
        activeToken = token
        if (!foreground) {
            CrashLog.event("registrazione", "startForeground rifiutato (token=$token)")
        }
        // Se la registrazione è già stata fermata o annullata (o il microfono non
        // è partito) questo start è obsoleto. stopSelf(startId) non ferma il
        // servizio se nel frattempo è arrivato uno start più recente.
        if (!DictationController.beginCapture(token)) {
            activeToken = Long.MIN_VALUE
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun finishIfActive(token: Long) {
        if (activeToken != token) return
        activeToken = Long.MIN_VALUE
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Throwable) {
        }
        stopSelf()
    }

    private fun startForegroundCompat(): Boolean {
        var notification: Notification? = null
        try {
            ensureChannel()
            notification = buildNotification()
        } catch (t: Throwable) {
            CrashLog.recordHandled("RecordingService.notifica", t)
        }
        if (notification == null) {
            notification = try {
                buildFallbackNotification()
            } catch (_: Throwable) {
                null
            }
        }
        // Anche se la notifica non fosse costruibile, startForeground() va
        // chiamato: è l'unico modo per non far crashare l'app dopo
        // startForegroundService().
        return try {
            val n = notification ?: Notification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, n)
            }
            true
        } catch (t: Throwable) {
            CrashLog.recordHandled("RecordingService.startForeground", t)
            false
        }
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(DettaApp.CHANNEL_RECORDING) == null) {
            nm.createNotificationChannel(
                NotificationChannel(DettaApp.CHANNEL_RECORDING, "Registrazione", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Microfono attivo durante la dettatura"
                    setShowBadge(false)
                },
            )
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, DettaApp.CHANNEL_RECORDING)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Detta")
            .setContentText("Sto ascoltando…")
            .setOngoing(true)
            .setContentIntent(open)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    /** Notifica minima senza canale né PendingIntent: serve solo a chiamare startForeground(). */
    private fun buildFallbackNotification(): Notification =
        Notification.Builder(this)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Detta")
            .setContentText("Sto ascoltando…")
            .build()

    override fun onBind(intent: Intent?): IBinder? = null
}
