package com.detta.app.util

import android.content.Context
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Diagnostica locale (nessun dato esce dal telefono da solo):
 *  - salva l'ultima eccezione non gestita, mostrata al successivo avvio con un pulsante "Copia dettagli";
 *  - salva testo grezzo e testo pulito dell'ultima trascrizione, per capire perché una correzione
 *    non è stata applicata.
 * I file stanno nella cartella privata dell'app e si possono copiare da Impostazioni → Informazioni.
 */
object CrashLog {
    private lateinit var app: Context

    private val crashFile: File get() = File(app.filesDir, "last_crash.txt")
    private val seenFile: File get() = File(app.filesDir, "last_crash_seen")
    private val handledFile: File get() = File(app.filesDir, "last_handled_error.txt")
    private val transcriptionFile: File get() = File(app.filesDir, "last_transcription.txt")
    private val eventsFile: File get() = File(app.filesDir, "bubble_log.txt")

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Da chiamare in Application.onCreate: registra il trace prima di lasciare il crash al sistema. */
    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                saveCrash(thread, error)
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun saveCrash(thread: Thread, error: Throwable) {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ITALY).format(Date())
        val text = buildString {
            append("Detta ").append(versionName()).append(" · Android ").append(Build.VERSION.RELEASE)
            append(" · ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
            append("Ora: ").append(stamp).append(" · thread ").append(thread.name).append("\n\n")
            append(error.stackTraceToString())
            var cause = error.cause
            var depth = 0
            while (cause != null && depth < 5) {
                append("\n\nCausa: ").append(cause.stackTraceToString())
                cause = cause.cause
                depth++
            }
        }
        crashFile.writeText(text)
        try {
            seenFile.delete()
        } catch (_: Throwable) {
        }
    }

    /** Trace di un crash non ancora mostrato all'utente, oppure null. */
    fun pendingCrash(): String? = try {
        if (crashFile.isFile && !seenFile.exists()) crashFile.readText().takeIf { it.isNotBlank() } else null
    } catch (_: Throwable) {
        null
    }

    fun markSeen() {
        try {
            seenFile.writeText("1")
        } catch (_: Throwable) {
        }
    }

    fun readCrash(): String? = try {
        if (crashFile.isFile) crashFile.readText().takeIf { it.isNotBlank() } else null
    } catch (_: Throwable) {
        null
    }

    /** Crash + eventuale errore gestito nell'ultima dettatura. */
    fun readDiagnostics(): String? {
        val crash = readCrash()
        val handled = try {
            if (handledFile.isFile) handledFile.readText().takeIf { it.isNotBlank() } else null
        } catch (_: Throwable) {
            null
        }
        return when {
            crash != null && handled != null -> "$crash\n\n--- Errore gestito (non fatale) ---\n$handled"
            crash != null -> crash
            handled != null -> "Nessun crash registrato.\n\n--- Errore gestito (non fatale) ---\n$handled"
            else -> null
        }
    }

    fun clearCrash() {
        try {
            crashFile.delete()
            seenFile.delete()
            handledFile.delete()
            eventsFile.delete()
        } catch (_: Throwable) {
        }
    }

    /**
     * Registro leggero degli eventi della bolla e della dettatura (ultimi ~80 eventi).
     * Serve a capire dove si blocca la bolla se il problema si ripresenta.
     */
    @Synchronized
    fun event(tag: String, message: String) {
        if (!::app.isInitialized) return
        try {
            val stamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.ITALY).format(Date())
            val old = if (eventsFile.isFile) eventsFile.readText() else ""
            val all = old + "$stamp $tag: $message\n"
            val lines = all.lines()
            eventsFile.writeText(
                if (lines.size > 80) lines.takeLast(80).joinToString("\n") + "\n" else all,
            )
        } catch (_: Throwable) {
        }
    }

    fun readEvents(): String? = try {
        if (eventsFile.isFile) eventsFile.readText().trim().takeIf { it.isNotEmpty() } else null
    } catch (_: Throwable) {
        null
    }

    /** Errore intercettato e gestito (l'app non si è chiusa) durante l'inserimento o la bolla. */
    fun recordHandled(tag: String, error: Throwable) {
        if (!::app.isInitialized) return
        try {
            val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ITALY).format(Date())
            handledFile.writeText("$tag · $stamp\n${error.stackTraceToString()}\n")
        } catch (_: Throwable) {
        }
    }

    /** Salva il testo grezzo del modello e il testo dopo la pulizia (ultima trascrizione). */
    fun recordTranscription(raw: String, cleaned: String) {
        if (!::app.isInitialized) return
        try {
            transcriptionFile.writeText("GREZZO:\n$raw\n\nPULITO:\n$cleaned\n")
        } catch (_: Throwable) {
        }
    }

    fun readTranscription(): String? = try {
        if (transcriptionFile.isFile) transcriptionFile.readText().takeIf { it.isNotBlank() } else null
    } catch (_: Throwable) {
        null
    }

    fun clearTranscription() {
        try {
            transcriptionFile.delete()
        } catch (_: Throwable) {
        }
    }

    private fun versionName(): String = try {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "?"
    } catch (_: Throwable) {
        "?"
    }
}
