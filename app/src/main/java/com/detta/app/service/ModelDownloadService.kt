package com.detta.app.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.detta.app.DettaApp
import com.detta.app.MainActivity
import com.detta.app.R
import com.detta.app.asr.AsrModel
import com.detta.app.asr.ModelCatalog
import com.detta.app.asr.ModelRepository
import com.detta.app.data.prefs
import com.detta.app.util.CrashLog
import com.detta.app.util.formatMB
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Scarica i file dei modelli in un servizio in primo piano (tipo dataSync):
 * il download continua anche se l'app viene chiusa. Alla fine il modello
 * selezionato viene caricato in anticipo.
 */
class ModelDownloadService : Service() {

    companion object {
        private const val NOTIFICATION_ID = 31
        private const val EXTRA_MODEL_ID = "model_id"
        private const val ACTION_START = "com.detta.app.action.DOWNLOAD_START"
        private const val ACTION_CANCEL = "com.detta.app.action.DOWNLOAD_CANCEL"

        fun start(context: Context, modelId: String) {
            val intent = Intent(context, ModelDownloadService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_MODEL_ID, modelId)
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context, modelId: String) {
            try {
                val intent = Intent(context, ModelDownloadService::class.java)
                    .setAction(ACTION_CANCEL)
                    .putExtra(EXTRA_MODEL_ID, modelId)
                context.startService(intent)
            } catch (_: Throwable) {
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val jobs = ConcurrentHashMap<String, Job>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val model = ModelCatalog.byId(intent.getStringExtra(EXTRA_MODEL_ID) ?: "")
                // startForeground() va sempre chiamato dopo startForegroundService(),
                // anche se non c'è nulla da scaricare: altrimenti Android chiude l'app.
                startForegroundCompat(model)
                if (model != null && !ModelRepository.isInstalled(model.id)) {
                    startDownload(model.id)
                } else if (jobs.isEmpty()) {
                    stopForegroundCompat()
                    stopSelf(startId)
                }
            }

            ACTION_CANCEL -> {
                val id = intent.getStringExtra(EXTRA_MODEL_ID)
                if (id != null) {
                    jobs.remove(id)?.cancel()
                    ModelRepository.clearState(id)
                    if (jobs.isEmpty()) {
                        stopForegroundCompat()
                        stopSelf()
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int) {
        cancelAll()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        cancelAll()
    }

    private fun cancelAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        stopForegroundCompat()
        stopSelf()
    }

    private fun startDownload(modelId: String) {
        if (jobs[modelId]?.isActive == true) return
        val model = ModelCatalog.byId(modelId) ?: return
        jobs[modelId] = scope.launch {
            var lastNotify = 0L
            ModelRepository.setProgress(modelId, 0, model.sizeBytes)
            try {
                ModelRepository.downloadModel(modelId) { done, total ->
                    ModelRepository.setProgress(modelId, done, total)
                    val now = System.currentTimeMillis()
                    if (now - lastNotify >= 500 || done >= total) {
                        lastNotify = now
                        notifyProgress(model, done, total)
                    }
                }
                val p = prefs
                if (!ModelRepository.isInstalled(p.selectedModel)) p.selectedModel = modelId
                ModelRepository.clearState(modelId)
                notifyFinished(model)
                DictationController.warmUp()
            } catch (_: CancellationException) {
                ModelRepository.clearState(modelId)
            } catch (t: Throwable) {
                val message = t.message ?: "Errore di rete"
                ModelRepository.setError(modelId, message)
                notifyFailed(model, message)
            } finally {
                jobs.remove(modelId)
                if (jobs.isEmpty()) {
                    stopForegroundCompat()
                    stopSelf()
                }
            }
        }
    }

    private fun startForegroundCompat(model: AsrModel?): Boolean {
        var notification: Notification? = null
        try {
            notification = if (model != null) {
                buildProgressNotification(model, 0, model.sizeBytes)
            } else {
                Notification.Builder(this, DettaApp.CHANNEL_DOWNLOADS)
                    .setSmallIcon(R.drawable.ic_download)
                    .setContentTitle("Detta")
                    .setContentText("Preparo il download…")
                    .setOngoing(true)
                    .build()
            }
        } catch (t: Throwable) {
            CrashLog.recordHandled("ModelDownloadService.notifica", t)
        }
        if (notification == null) {
            notification = try {
                Notification.Builder(this)
                    .setSmallIcon(R.drawable.ic_download)
                    .setContentTitle("Detta")
                    .setContentText("Scarico il modello…")
                    .build()
            } catch (_: Throwable) {
                null
            }
        }
        // startForeground() va chiamato comunque: è l'unico modo per non far
        // crashare l'app dopo startForegroundService().
        return try {
            val n = notification ?: Notification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, n)
            }
            true
        } catch (t: Throwable) {
            CrashLog.recordHandled("ModelDownloadService.startForeground", t)
            false
        }
    }

    private fun stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Throwable) {
        }
    }

    private fun buildProgressNotification(model: AsrModel, done: Long, total: Long): Notification {
        val percent = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
        val cancelIntent = PendingIntent.getService(
            this,
            100 + model.id.hashCode(),
            Intent(this, ModelDownloadService::class.java).setAction(ACTION_CANCEL).putExtra(EXTRA_MODEL_ID, model.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, DettaApp.CHANNEL_DOWNLOADS)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle("Scarico ${model.name}")
            .setContentText("${formatMB(done)} MB di ${formatMB(total)} MB · $percent%")
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent())
            .setCategory(Notification.CATEGORY_PROGRESS)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_close), "Annulla", cancelIntent).build())
            .build()
    }

    private fun notifyProgress(model: AsrModel, done: Long, total: Long) {
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildProgressNotification(model, done, total))
        } catch (_: Throwable) {
        }
    }

    private fun notifyFinished(model: AsrModel) {
        try {
            val notification = Notification.Builder(this, DettaApp.CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_check)
                .setContentTitle("${model.name} è pronto")
                .setContentText("Puoi iniziare a dettare, anche senza internet.")
                .setAutoCancel(true)
                .setContentIntent(openAppIntent())
                .build()
            getSystemService(NotificationManager::class.java).notify(4000 + model.id.hashCode(), notification)
        } catch (_: Throwable) {
        }
    }

    private fun notifyFailed(model: AsrModel, message: String) {
        try {
            val notification = Notification.Builder(this, DettaApp.CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_error)
                .setContentTitle("Download di ${model.name} non riuscito")
                .setContentText(message)
                .setAutoCancel(true)
                .setContentIntent(openAppIntent())
                .build()
            getSystemService(NotificationManager::class.java).notify(5000 + model.id.hashCode(), notification)
        } catch (_: Throwable) {
        }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        1,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    override fun onBind(intent: Intent?): IBinder? = null
}
