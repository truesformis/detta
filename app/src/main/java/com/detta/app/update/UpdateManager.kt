package com.detta.app.update

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.detta.app.BuildConfig
import com.detta.app.DettaApp
import com.detta.app.MainActivity
import com.detta.app.R
import com.detta.app.data.prefs
import com.detta.app.util.sha256Hex
import com.detta.app.util.toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Aggiornamenti diretti dall'app (solo variante GitHub): controlla l'ultima release,
 * scarica l'APK e apre la richiesta di installazione di Android (che chiede conferma
 * all'utente). Nessun aggiornamento viene installato senza il suo consenso.
 * La variante Play non usa questo codice: BuildConfig.UPDATER_ENABLED è false.
 */
object UpdateManager {

    const val OWNER = "truesformis"
    const val REPO = "detta"
    private const val FEED_URL = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    private const val APK_URL_PREFIX = "https://github.com/$OWNER/$REPO/releases/download/"
    private val SHA256_REGEX = Regex("^[0-9a-f]{64}$")
    private const val CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
    const val ACTION_INSTALL_RESULT = "com.detta.app.action.INSTALL_RESULT"
    private const val NOTIFICATION_ID = 6000

    data class UpdateInfo(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val sizeBytes: Long,
        val sha256: String,
    )

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val info: UpdateInfo) : State
        data class Downloading(val info: UpdateInfo, val downloadedBytes: Long) : State {
            val progress: Float
                get() = if (info.sizeBytes > 0) (downloadedBytes.toFloat() / info.sizeBytes).coerceIn(0f, 1f) else 0f
        }
        data class Downloaded(val info: UpdateInfo, val file: File) : State
        data class Error(val message: String) : State
    }

    private lateinit var app: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private var busy = false
    private var lastInfo: UpdateInfo? = null

    val enabled: Boolean get() = BuildConfig.UPDATER_ENABLED

    fun init(context: Context) {
        if (!BuildConfig.UPDATER_ENABLED) return
        app = context.applicationContext
    }

    fun currentVersion(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    } catch (_: Exception) {
        "0"
    }

    /** Controllo automatico all'avvio, al massimo ogni 6 ore. */
    fun checkIfDue() {
        if (!BuildConfig.UPDATER_ENABLED || !::app.isInitialized) return
        val p = app.prefs
        if (!p.autoUpdate) return
        if (busy) return
        when (_state.value) {
            is State.Downloading, is State.Downloaded, is State.Available -> return
            else -> Unit
        }
        if (System.currentTimeMillis() - p.lastUpdateCheck < CHECK_INTERVAL_MS) return
        checkNow()
    }

    /** Controllo manuale (dalle Impostazioni o dal riquadro di aggiornamento). */
    fun checkNow() {
        if (!BuildConfig.UPDATER_ENABLED || !::app.isInitialized || busy) return
        busy = true
        _state.value = State.Checking
        scope.launch {
            try {
                app.prefs.lastUpdateCheck = System.currentTimeMillis()
                val info = fetchLatest()
                if (info != null && isNewer(info.version, currentVersion(app))) {
                    lastInfo = info
                    _state.value = State.Available(info)
                    notifyAvailable(info)
                } else {
                    _state.value = State.UpToDate
                }
            } catch (t: Throwable) {
                _state.value = State.Error("Controllo non riuscito: ${t.message ?: "errore di rete"}")
            } finally {
                busy = false
            }
        }
    }

    fun canRetryDownload(): Boolean {
        if (!BuildConfig.UPDATER_ENABLED) return false
        val info = lastInfo ?: return false
        return isNewer(info.version, currentVersion(app))
    }

    /** Scarica l'APK della nuova versione (se non è già stato scaricato). */
    fun download() {
        if (!BuildConfig.UPDATER_ENABLED || !::app.isInitialized) return
        val info = (state.value as? State.Available)?.info ?: lastInfo ?: return
        if (busy) return
        busy = true
        _state.value = State.Downloading(info, 0)
        scope.launch {
            try {
                val dir = File(app.filesDir, "updates").apply { mkdirs() }
                val target = File(dir, "detta-${info.version}.apk")
                val expectedSha = info.sha256.lowercase(Locale.US)
                val alreadyOk = target.isFile && target.length() == info.sizeBytes &&
                    target.length() > 0 && target.sha256Hex() == expectedSha
                if (!alreadyOk) {
                    if (target.exists()) target.delete()
                    val part = File(dir, target.name + ".part")
                    if (part.exists()) part.delete()
                    if (!info.apkUrl.startsWith(APK_URL_PREFIX)) {
                        throw IOException("origine dell'aggiornamento non consentita")
                    }
                    val conn = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 20_000
                        readTimeout = 30_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "Detta-Android")
                        setRequestProperty("Accept", "application/octet-stream")
                    }
                    try {
                        val code = conn.responseCode
                        if (code != HttpURLConnection.HTTP_OK) throw IOException("il server ha risposto $code")
                        var done = 0L
                        var lastTick = 0L
                        conn.inputStream.use { input ->
                            FileOutputStream(part).use { out ->
                                val buffer = ByteArray(256 * 1024)
                                while (true) {
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    out.write(buffer, 0, n)
                                    done += n
                                    val now = System.currentTimeMillis()
                                    if (now - lastTick >= 250) {
                                        lastTick = now
                                        _state.value = State.Downloading(info, done)
                                    }
                                }
                                out.flush()
                            }
                        }
                        if (part.length() != info.sizeBytes) {
                            part.delete()
                            throw IOException("file incompleto")
                        }
                        if (part.sha256Hex() != expectedSha) {
                            part.delete()
                            throw IOException("il file scaricato non è valido")
                        }
                        if (!part.renameTo(target)) {
                            part.copyTo(target, overwrite = true)
                            part.delete()
                        }
                    } finally {
                        conn.disconnect()
                    }
                }
                _state.value = State.Downloaded(info, target)
            } catch (t: Throwable) {
                _state.value = State.Error("Download non riuscito: ${t.message ?: "errore di rete"}")
            } finally {
                busy = false
            }
        }
    }

    /**
     * Apre la richiesta di installazione di Android per l'APK scaricato.
     * Se manca il permesso "installa app sconosciute", apre la schermata di sistema per concederlo.
     */
    fun install(context: Context) {
        if (!BuildConfig.UPDATER_ENABLED) return
        val downloaded = state.value as? State.Downloaded ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            } catch (_: Throwable) {
            }
            context.toast("Consenti l'installazione di app sconosciute per Detta, poi tocca di nuovo «Installa».")
            return
        }
        try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setSize(downloaded.file.length())
            }
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                session.openWrite("detta.apk", 0, downloaded.file.length()).use { out ->
                    downloaded.file.inputStream().use { input -> input.copyTo(out) }
                    session.fsync(out)
                }
                val intent = Intent(context, UpdateInstallReceiver::class.java)
                    .setAction(ACTION_INSTALL_RESULT)
                    .setPackage(context.packageName)
                val pending = PendingIntent.getBroadcast(
                    context,
                    sessionId,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(pending.intentSender)
            }
        } catch (t: Throwable) {
            _state.value = State.Error("Installazione non riuscita: ${t.message ?: "errore sconosciuto"}")
        }
    }

    /** Chiamato dal receiver dopo l'esito della sessione di installazione. */
    fun onInstalled() {
        if (!::app.isInitialized) return
        _state.value = State.Idle
        app.prefs.lastUpdateCheck = 0L
    }

    fun onInstallFailed(message: String) {
        _state.value = State.Error(message)
    }

    /** Confronta due versioni tipo "0.2.0" (ignora la "v" iniziale e i suffissi). */
    internal fun isNewer(remote: String, current: String): Boolean {
        fun parts(v: String): List<Int> =
            v.trim().removePrefix("v").removePrefix("V").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val r = parts(remote)
        val c = parts(current)
        for (i in 0 until maxOf(r.size, c.size)) {
            val ri = r.getOrElse(i) { 0 }
            val ci = c.getOrElse(i) { 0 }
            if (ri != ci) return ri > ci
        }
        return false
    }

    private fun fetchLatest(): UpdateInfo? {
        if (!FEED_URL.startsWith("https://api.github.com/")) throw IOException("feed non consentito")
        val conn = (URL(FEED_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Detta-Android")
        }
        try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_FOUND) return null
            if (code != HttpURLConnection.HTTP_OK) throw IOException("GitHub ha risposto $code")
            val json = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(json)
            if (root.optBoolean("draft", false) || root.optBoolean("prerelease", false)) return null
            val tag = root.optString("tag_name").trim()
            val notes = root.optString("body").trim()
            val assets = root.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    if (!name.endsWith(".apk", ignoreCase = true)) continue
                    val url = a.optString("browser_download_url")
                    if (!url.startsWith(APK_URL_PREFIX)) {
                        throw IOException("origine dell'aggiornamento non consentita")
                    }
                    val digest = a.optString("digest").removePrefix("sha256:").lowercase(Locale.US)
                    if (!SHA256_REGEX.matches(digest)) {
                        throw IOException("l'aggiornamento non ha un digest SHA-256 valido")
                    }
                    val size = a.optLong("size")
                    if (size <= 0L) throw IOException("dimensione dell'aggiornamento non valida")
                    return UpdateInfo(
                        version = tag.removePrefix("v").removePrefix("V"),
                        notes = notes,
                        apkUrl = url,
                        sizeBytes = size,
                        sha256 = digest,
                    )
                }
            }
            return null
        } finally {
            conn.disconnect()
        }
    }

    private fun notifyAvailable(info: UpdateInfo) {
        val p = app.prefs
        if (p.notifiedUpdateVersion == info.version) return
        p.notifiedUpdateVersion = info.version
        try {
            val open = PendingIntent.getActivity(
                app,
                3,
                Intent(app, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = Notification.Builder(app, DettaApp.CHANNEL_ALERTS)
                .setSmallIcon(R.drawable.ic_download)
                .setContentTitle("Detta ${info.version} è disponibile")
                .setContentText("Tocca per scaricare e installare l'aggiornamento.")
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            app.getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        } catch (_: Throwable) {
        }
    }

}
