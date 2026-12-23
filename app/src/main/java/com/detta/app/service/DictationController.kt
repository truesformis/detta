package com.detta.app.service

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.detta.app.asr.ModelCatalog
import com.detta.app.asr.ModelRepository
import com.detta.app.asr.SpeechEngine
import com.detta.app.asr.TextCleaner
import com.detta.app.audio.AudioRecorder
import com.detta.app.data.HistoryItem
import com.detta.app.data.HistoryStore
import com.detta.app.data.prefs
import com.detta.app.util.CrashLog
import com.detta.app.util.Permissions
import com.detta.app.util.copyToClipboard
import com.detta.app.util.toast
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface DictationState {
    data object Idle : DictationState
    data class Recording(val startedAtMs: Long, val token: Long) : DictationState
    data class Transcribing(val startedAtMs: Long, val token: Long) : DictationState
}

data class LastResult(
    val text: String,
    val modelName: String,
    val durationMs: Long,
    val result: InsertResult,
    val timestamp: Long,
)

/**
 * Cuore della dettatura: microfono -> (VAD) -> modello -> inserimento nel
 * campo attivo + cronologia. È un singleton di processo, condiviso da
 * Activity, bolla flottante, servizio di accessibilità e riquadro rapido.
 */
object DictationController {
    private const val MAX_RECORDING_MS = 180_000L
    private const val MIN_RECORDING_SAMPLES = AudioRecorder.SAMPLE_RATE * 15 / 100

    // Mani libere: dopo il parlato, circa 2 secondi di silenzio fermano la registrazione.
    private const val AUTO_STOP_LEVEL = 0.16f
    private const val AUTO_STOP_MIN_SPEECH_MS = 350L
    private const val AUTO_STOP_SILENCE_MS = 1800L
    private const val AUTO_STOP_CHUNK_MS = 50L

    private val _state = MutableStateFlow<DictationState>(DictationState.Idle)
    val state: StateFlow<DictationState> = _state.asStateFlow()

    private val _lastResult = MutableStateFlow<LastResult?>(null)
    val lastResult: StateFlow<LastResult?> = _lastResult.asStateFlow()

    private lateinit var app: Context
    private lateinit var recorder: AudioRecorder
    private lateinit var engine: SpeechEngine
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var tokenCounter = 0L
    @Volatile
    private var captureStarted = false
    private var maxDurationJob: Job? = null
    private var autoStopJob: Job? = null

    val isReady: Boolean get() = ::app.isInitialized
    val levels: StateFlow<FloatArray> get() = recorder.levels

    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        recorder = AudioRecorder(app)
        engine = SpeechEngine(app)
    }

    fun startRecording(): Boolean {
        if (!::app.isInitialized) return false
        if (_state.value !is DictationState.Idle) return false
        val p = app.prefs
        if (!Permissions.hasMic(app)) {
            app.toast("Consenti l'accesso al microfono per dettare.")
            return false
        }
        val model = ModelCatalog.byId(p.selectedModel)
        if (model == null || !ModelRepository.isInstalled(model.id)) {
            app.toast("Scarica prima un modello nella scheda Modelli.")
            return false
        }

        val token = ++tokenCounter
        captureStarted = false
        autoStopJob?.cancel()
        autoStopJob = null
        _state.value = DictationState.Recording(System.currentTimeMillis(), token)
        vibrate(18)

        // Il servizio in primo piano apre il microfono; se il sistema lo vieta,
        // si prova comunque ad aprire il microfono direttamente.
        try {
            RecordingService.start(app, token)
        } catch (t: Throwable) {
            CrashLog.event("registrazione", "servizio non avviato: ${t.javaClass.simpleName}")
            beginCapture(token)
        }

        maxDurationJob?.cancel()
        maxDurationJob = scope.launch {
            delay(MAX_RECORDING_MS)
            val current = _state.value
            if (current is DictationState.Recording && current.token == token) stopAndTranscribe()
        }
        return true
    }

    /**
     * Chiamato da RecordingService dopo startForeground(), oppure come riserva.
     * Restituisce true se la cattura per [token] è attiva (o già avviata).
     */
    fun beginCapture(token: Long): Boolean {
        val current = _state.value as? DictationState.Recording ?: return false
        if (current.token != token) return false
        if (captureStarted) return true
        captureStarted = true
        if (!recorder.start()) {
            captureStarted = false
            maxDurationJob?.cancel()
            _state.value = DictationState.Idle
            RecordingService.stop(app, token)
            app.toast("Impossibile avviare il microfono.")
            return false
        }
        startAutoStopMonitor(token)
        return true
    }

    /**
     * Mani libere: osserva i livelli del microfono (aggiornati ogni 50 ms) e, se dopo
     * almeno un po' di parlato c'è silenzio per ~2 s, ferma e trascrive da sola.
     * Se l'utente non parla mai, non ferma nulla: resta in ascolto fino al tocco o al limite massimo.
     */
    private fun startAutoStopMonitor(token: Long) {
        autoStopJob?.cancel()
        autoStopJob = null
        if (!app.prefs.autoStopEnabled) return
        autoStopJob = scope.launch {
            var speechMs = 0L
            var lastVoicedAt = 0L
            var lastSampleAt = 0L
            recorder.levels.collect { levels ->
                val current = _state.value
                if (current !is DictationState.Recording || current.token != token) return@collect
                if (!captureStarted) return@collect
                val now = System.currentTimeMillis()
                val dt = if (lastSampleAt == 0L) AUTO_STOP_CHUNK_MS else (now - lastSampleAt).coerceIn(0L, 250L)
                lastSampleAt = now
                val level = levels.lastOrNull() ?: 0f
                if (level >= AUTO_STOP_LEVEL) {
                    speechMs += dt
                    lastVoicedAt = now
                } else if (speechMs >= AUTO_STOP_MIN_SPEECH_MS && lastVoicedAt > 0L &&
                    now - lastVoicedAt >= AUTO_STOP_SILENCE_MS
                ) {
                    CrashLog.event("dettatura", "fermata automatica: silenzio dopo il parlato")
                    stopAndTranscribe()
                }
            }
        }
    }

    fun stopAndTranscribe() {
        val st = _state.value as? DictationState.Recording ?: return
        maxDurationJob?.cancel()
        autoStopJob?.cancel()
        autoStopJob = null
        RecordingService.stop(app, st.token)
        val samples = recorder.stop()
        captureStarted = false

        if (samples == null || samples.size < MIN_RECORDING_SAMPLES) {
            _state.value = DictationState.Idle
            if (samples != null) app.toast("Registrazione troppo breve.")
            return
        }

        val durationMs = samples.size.toLong() * 1000L / AudioRecorder.SAMPLE_RATE
        _state.value = DictationState.Transcribing(st.startedAtMs, st.token)

        val p = app.prefs
        val modelId = p.selectedModel
        val language = p.language
        val useVad = p.vadEnabled
        val useCleanup = p.cleanupEnabled
        val voicePunctuation = p.voicePunctuation
        val dictionary = p.dictionary
        val appendSpace = p.appendSpace
        val token = st.token

        scope.launch {
            val outcome = withContext(Dispatchers.Default) {
                runTranscription(modelId, samples, language, useVad, useCleanup, voicePunctuation, dictionary)
            }
            // Se nel frattempo l'utente ha annullato (o iniziato un'altra sessione), scarta il risultato.
            val current = _state.value
            if (current !is DictationState.Transcribing || current.token != token) return@launch
            when (outcome) {
                is Outcome.Failure -> {
                    _state.value = DictationState.Idle
                    app.toast(outcome.message)
                }
                is Outcome.Success -> {
                    _state.value = DictationState.Idle
                    try {
                        finishTranscription(outcome.text, outcome.language, modelId, durationMs, appendSpace)
                    } catch (t: Throwable) {
                        // L'inserimento non deve mai chiudere l'app: in caso estremo si copia negli appunti.
                        CrashLog.recordHandled("finishTranscription", t)
                        try {
                            app.copyToClipboard("Detta", outcome.text)
                        } catch (_: Throwable) {
                        }
                        app.toast("Testo copiato negli appunti.")
                    }
                }
            }
        }
    }

    fun cancel() {
        when (val st = _state.value) {
            is DictationState.Recording -> {
                maxDurationJob?.cancel()
                autoStopJob?.cancel()
                autoStopJob = null
                RecordingService.stop(app, st.token)
                recorder.cancel()
                captureStarted = false
                _state.value = DictationState.Idle
            }
            is DictationState.Transcribing -> {
                // La decodifica nativa non è interrompibile: il risultato verrà scartato.
                _state.value = DictationState.Idle
            }
            DictationState.Idle -> Unit
        }
    }

    fun toggle() {
        when (_state.value) {
            DictationState.Idle -> startRecording()
            is DictationState.Recording -> stopAndTranscribe()
            is DictationState.Transcribing -> Unit
        }
    }

    /** Carica il modello in anticipo, in background (come fa Handy con il modello selezionato). */
    fun warmUp() {
        if (!::app.isInitialized) return
        val p = app.prefs
        val modelId = p.selectedModel
        val language = p.language
        if (!ModelRepository.isInstalled(modelId)) return
        scope.launch(Dispatchers.Default) {
            try {
                engine.ensureLoaded(modelId, language)
            } catch (_: Throwable) {
            }
        }
    }

    /** Scarica il modello dalla memoria (dopo averlo eliminato o cambiato). */
    fun unloadModel() {
        if (!::app.isInitialized) return
        scope.launch(Dispatchers.Default) {
            try {
                engine.unload()
            } catch (_: Throwable) {
            }
        }
    }

    private sealed interface Outcome {
        data class Success(val text: String, val language: String?) : Outcome
        data class Failure(val message: String) : Outcome
    }

    private fun runTranscription(
        modelId: String,
        samples: FloatArray,
        language: String,
        useVad: Boolean,
        useCleanup: Boolean,
        voicePunctuation: Boolean,
        dictionary: List<String>,
    ): Outcome {
        return try {
            val model = ModelCatalog.byId(modelId)
            if (model == null || !ModelRepository.isInstalled(modelId)) {
                return Outcome.Failure("Il modello selezionato non è disponibile. Scaricalo nella scheda Modelli.")
            }
            val audio = if (useVad) engine.filterSpeech(samples) else samples
            if (audio == null) return Outcome.Failure("Nessun parlato rilevato.")
            val (raw, detectedLanguage) = engine.transcribe(modelId, audio, language)
            val text = when {
                useCleanup -> TextCleaner.clean(raw, punctuation = voicePunctuation, dictionary = dictionary)
                voicePunctuation -> TextCleaner.punctuate(raw, dictionary)
                else -> raw.trim()
            }
            CrashLog.recordTranscription(raw, text)
            if (text.isBlank()) Outcome.Failure("Nessun parlato rilevato.") else Outcome.Success(text, detectedLanguage)
        } catch (t: Throwable) {
            Outcome.Failure("Trascrizione non riuscita: ${t.message ?: "errore sconosciuto"}")
        }
    }

    private fun finishTranscription(
        plain: String,
        detectedLanguage: String?,
        modelId: String,
        durationMs: Long,
        appendSpace: Boolean,
    ) {
        val modelName = ModelCatalog.byId(modelId)?.name ?: modelId
        val toInsert = if (appendSpace) "$plain " else plain

        val service = DictationAccessibilityService.instance
        val result: InsertResult = if (service != null) {
            service.insertText(toInsert)
        } else {
            app.copyToClipboard("Detta", toInsert)
            InsertResult.NOT_ENABLED
        }

        val now = System.currentTimeMillis()
        HistoryStore.add(
            HistoryItem(
                id = 0,
                text = plain,
                timestamp = now,
                modelName = modelName,
                durationMs = durationMs,
                language = detectedLanguage,
            ),
        )
        _lastResult.value = LastResult(plain, modelName, durationMs, result, now)

        when (result) {
            InsertResult.INSERTED -> vibrate(12)
            InsertResult.COPIED, InsertResult.NO_FIELD ->
                app.toast("Testo copiato negli appunti. Tocca un campo di testo e incollalo.")
            InsertResult.NOT_ENABLED ->
                app.toast("Testo copiato negli appunti. Attiva il servizio Accessibilità per inserirlo da solo.")
        }
    }

    private fun vibrate(ms: Long) {
        if (!::app.isInitialized || !app.prefs.hapticFeedback) return
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                app.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            }
            if (vibrator.hasVibrator()) {
                vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        } catch (_: Exception) {
        }
    }
}
