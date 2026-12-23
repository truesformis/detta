package com.detta.app.service

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.text.InputType
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.detta.app.util.CrashLog
import kotlinx.coroutines.flow.MutableStateFlow

enum class InsertResult { INSERTED, COPIED, NO_FIELD, NOT_ENABLED }

/**
 * Servizio di accessibilità. Ha due compiti:
 *  1. capire se c'è un campo di testo attivo (per mostrare la bolla solo lì);
 *  2. inserire il testo trascritto nel campo attivo, al cursore, tramite
 *     ACTION_PASTE (con ripristino degli appunti) o, se il campo rifiuta il
 *     collage, tramite ACTION_SET_TEXT.
 * Non invia dati. Nel ripiego ACTION_SET_TEXT legge il testo già presente nel
 * campo attivo (mai nei campi password) per riscriverlo con il testo dettato.
 */
class DictationAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: DictationAccessibilityService? = null
            private set

        /** true quando il campo attivo è un campo di testo modificabile. */
        val editableFocused = MutableStateFlow(false)

        /** Limiti sullo schermo del campo di testo attivo, se noto (per non coprirlo con la bolla). */
        val editableBounds = MutableStateFlow<Rect?>(null)

        /** Pacchetto dell'app in primo piano, se noto (per il filtro app della bolla). */
        val currentPackage = MutableStateFlow<String?>(null)

        /** true se il servizio è collegato al sistema: può rilevare i campi e inserire il testo. */
        val connected: Boolean get() = instance != null
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var workerThread: HandlerThread? = null
    private var worker: Handler? = null
    private val queryLock = Any()
    private var queryToken = 0L
    private var checkPending = false

    private val checkFocus = Runnable {
        checkPending = false
        refreshFocus()
    }

    /**
     * Secondo controllo, più tardi: durante i passaggi tra finestre (tastiera che si chiude,
     * animazioni, ritorno alla Home) la finestra attiva può cambiare dopo il primo controllo.
     */
    private val lateCheck = Runnable { refreshFocus() }

    /**
     * Interroga l'app in primo piano sul thread di lavoro: le chiamate di Accessibilità
     * possono restare in attesa fino a 5 secondi se l'altra app è occupata e sul thread
     * principale bloccherebbero la bolla, la pillola e i loro pulsanti.
     */
    private val queryFocus = Runnable {
        val token = synchronized(queryLock) { queryToken }
        val result = queryEditableFocus()
        // Se nel frattempo è stato chiesto un controllo più recente, questo risultato è vecchio.
        if (result != null && synchronized(queryLock) { queryToken == token }) {
            if (result.pkg != null && currentPackage.value != result.pkg) {
                currentPackage.value = result.pkg
            }
            if (editableFocused.value != result.editable) {
                editableFocused.value = result.editable
                CrashLog.event("campo", if (result.editable) "campo di testo attivo" else "nessun campo")
            }
            editableBounds.value = if (result.editable) result.bounds else null
        }
    }

    private var previousClip: ClipData? = null
    private var lastInsertedText: String? = null
    private var clipToken = 0

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        CrashLog.event("accessibilità", "servizio collegato")
        if (worker == null) {
            val thread = HandlerThread("DettaFocus")
            thread.start()
            workerThread = thread
            worker = Handler(thread.looper)
        }
        refreshFocus()
        mainHandler.removeCallbacks(lateCheck)
        mainHandler.postDelayed(lateCheck, 500)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        if (instance === this) {
            instance = null
            CrashLog.event("accessibilità", "servizio scollegato")
        }
        editableFocused.value = false
        editableBounds.value = null
        currentPackage.value = null
        checkPending = false
        mainHandler.removeCallbacksAndMessages(null)
        synchronized(queryLock) { queryToken++ }
        worker?.removeCallbacksAndMessages(null)
        worker = null
        workerThread?.quitSafely()
        workerThread = null
    }

    override fun onInterrupt() = Unit

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString()
        // Gli eventi della nostra bolla e della nostra pillola (timer, testo che cambia) non
        // dicono nulla sul campo attivo: ignorarli evita un ciclo continuo di controlli
        // mentre si registra o si trascrive.
        if (pkg != null && pkg == packageName) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            -> scheduleFocusCheck()
        }
    }

    /**
     * Controlla il campo attivo dopo un breve ritardo. Se gli eventi arrivano di continuo
     * (contenuti che cambiano, animazioni) il controllo non viene rimandato all'infinito:
     * parte comunque entro ~130 ms. [lateCheck] ricontrolla a 600 ms per le transizioni lente.
     */
    private fun scheduleFocusCheck() {
        if (!checkPending) {
            checkPending = true
            mainHandler.postDelayed(checkFocus, 120)
        }
        mainHandler.removeCallbacks(lateCheck)
        mainHandler.postDelayed(lateCheck, 600)
    }

    /** Chiede un controllo del campo; la risposta arriva in modo asincrono dal thread di lavoro. */
    private fun refreshFocus() {
        val w = worker ?: return
        synchronized(queryLock) { queryToken++ }
        w.removeCallbacks(queryFocus)
        w.post(queryFocus)
    }

    private data class FocusResult(val editable: Boolean, val bounds: Rect, val pkg: String?)

    /** null = non è stato possibile saperlo (errore o timeout): si tiene il valore precedente. */
    private fun queryEditableFocus(): FocusResult? {
        return try {
            val root = rootInActiveWindow ?: return null
            val pkg = try {
                root.packageName?.toString()
            } catch (_: Throwable) {
                null
            }
            val node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return FocusResult(false, Rect(), pkg)
            try {
                val editable = isEditableField(node)
                val bounds = Rect()
                if (editable) {
                    try {
                        node.getBoundsInScreen(bounds)
                    } catch (_: Throwable) {
                        bounds.setEmpty()
                    }
                }
                FocusResult(editable, bounds, pkg)
            } finally {
                try {
                    node.recycle()
                } catch (_: Throwable) {
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun isEditableField(node: AccessibilityNodeInfo): Boolean {
        if (!node.isVisibleToUser) return false
        if (node.isEditable) return true
        val cls = node.className?.toString() ?: ""
        if (cls.contains("EditText") || cls.contains("AutoCompleteTextView")) return true
        val inputType = node.inputType
        if (inputType != 0) {
            return when (inputType and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT,
                InputType.TYPE_CLASS_NUMBER,
                InputType.TYPE_CLASS_PHONE,
                InputType.TYPE_CLASS_DATETIME,
                -> true
                else -> false
            }
        }
        return false
    }

    /**
     * Inserisce [text] nel campo attivo, al cursore.
     * - INSERTED: testo inserito nel campo;
     * - COPIED: testo copiato negli appunti (inserimento automatico non riuscito);
     * - NO_FIELD: nessun campo di testo attivo, testo copiato negli appunti.
     */
    fun insertText(text: String): InsertResult {
        return try {
            insertTextInternal(text)
        } catch (t: Throwable) {
            // Un errore dell'inserimento non deve chiudere l'app: si ripiega sugli appunti.
            CrashLog.recordHandled("insertText", t)
            copyText(text)
            InsertResult.COPIED
        }
    }

    private fun insertTextInternal(text: String): InsertResult {
        val node = findEditableFocus()
        if (node == null) {
            copyText(text)
            return InsertResult.NO_FIELD
        }
        try {
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        } catch (_: Exception) {
        }

        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val prev = try {
            clipboard.primaryClip
        } catch (_: Exception) {
            null
        }
        val copied = try {
            clipboard.setPrimaryClip(ClipData.newPlainText("Detta", text))
            true
        } catch (_: Exception) {
            false
        }

        if (copied) {
            val pasted = try {
                node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
            } catch (_: Exception) {
                false
            }
            if (pasted) {
                scheduleClipboardRestore(prev, text)
                return InsertResult.INSERTED
            }
        }

        // Ripiego: ACTION_SET_TEXT al cursore (campi che rifiutano il collage).
        if (!node.isPassword) {
            val existing = try {
                node.text?.toString() ?: ""
            } catch (_: Exception) {
                ""
            }
            val start = try {
                node.textSelectionStart
            } catch (_: Exception) {
                -1
            }
            val end = try {
                node.textSelectionEnd
            } catch (_: Exception) {
                -1
            }
            val newText = if (start in 0..existing.length && end in start..existing.length) {
                existing.substring(0, start) + text + existing.substring(end)
            } else {
                existing + text
            }
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
            }
            val ok = try {
                node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            } catch (_: Exception) {
                false
            }
            if (ok) {
                if (copied) scheduleClipboardRestore(prev, text)
                return InsertResult.INSERTED
            }
        }

        if (copied) return InsertResult.COPIED
        copyText(text)
        return InsertResult.COPIED
    }

    private fun findEditableFocus(): AccessibilityNodeInfo? {
        return try {
            val root = rootInActiveWindow ?: return null
            val node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return null
            if (isEditableField(node)) node else null
        } catch (_: Throwable) {
            null
        }
    }

    private fun copyText(text: String) {
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Detta", text))
        } catch (_: Throwable) {
        }
    }

    /** Ripristina gli appunti di prima dopo 2,5 s, solo se contengono ancora il nostro testo. */
    private fun scheduleClipboardRestore(previous: ClipData?, inserted: String) {
        val token = ++clipToken
        previousClip = previous
        lastInsertedText = inserted
        mainHandler.postDelayed({
            if (token != clipToken) return@postDelayed
            try {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val current = clipboard.primaryClip
                val currentText = if (current != null && current.itemCount > 0) current.getItemAt(0).text?.toString() else null
                if (currentText == inserted) {
                    val prev = previousClip
                    if (prev != null && prev.itemCount > 0) {
                        clipboard.setPrimaryClip(prev)
                    } else {
                        clipboard.clearPrimaryClip()
                    }
                }
            } catch (_: Exception) {
            }
            previousClip = null
            lastInsertedText = null
        }, 2500)
    }
}
