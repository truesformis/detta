package com.detta.app.asr

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.File

/**
 * Motore vocale locale (sherpa-onnx):
 *  - Whisper / Parakeet per la trascrizione (greedy, batch);
 *  - Silero VAD per togliere i silenzi prima della trascrizione, come Handy.
 */
class SpeechEngine(private val context: Context) {

    private var recognizer: OfflineRecognizer? = null
    private var loadedKey: String? = null

    @Synchronized
    fun ensureLoaded(modelId: String, language: String): OfflineRecognizer {
        val model = ModelCatalog.byId(modelId) ?: throw IllegalStateException("Modello sconosciuto")
        if (!ModelRepository.isInstalled(modelId)) throw IllegalStateException("Il modello non è scaricato")

        // Parakeet rileva la lingua da solo: per lui la lingua non cambia la configurazione.
        val effectiveLanguage = if (model.kind == AsrModel.Kind.WHISPER) language else "auto"
        val key = "$modelId|$effectiveLanguage"
        recognizer?.let { if (loadedKey == key) return it }

        recognizer?.release()
        recognizer = null
        loadedKey = null

        val dir = ModelRepository.dirFor(modelId).absolutePath
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)

        val modelConfig = when (model.kind) {
            AsrModel.Kind.PARAKEET -> OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(
                    encoder = "$dir/${model.encoderFileName}",
                    decoder = "$dir/${model.decoderFileName}",
                    joiner = "$dir/${model.joinerFileName}",
                ),
                tokens = "$dir/${model.tokensFileName}",
                numThreads = threads,
                debug = false,
                provider = "cpu",
                modelType = "nemo_transducer",
            )

            AsrModel.Kind.WHISPER -> OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = "$dir/${model.encoderFileName}",
                    decoder = "$dir/${model.decoderFileName}",
                    language = if (effectiveLanguage == "auto") "" else effectiveLanguage,
                    task = "transcribe",
                ),
                tokens = "$dir/${model.tokensFileName}",
                numThreads = threads,
                debug = false,
                provider = "cpu",
                modelType = "whisper",
            )
        }

        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
            modelConfig = modelConfig,
            decodingMethod = "greedy_search",
        )

        val created = OfflineRecognizer(null, config)
        recognizer = created
        loadedKey = key
        return created
    }

    /** Restituisce il testo trascritto e la lingua rilevata dal modello (se disponibile). */
    @Synchronized
    fun transcribe(modelId: String, samples: FloatArray, language: String): Pair<String, String?> {
        val rec = ensureLoaded(modelId, language)
        val stream = rec.createStream()
        try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            rec.decode(stream)
            val result = rec.getResult(stream)
            return cleanText(result.text) to result.lang.takeIf { it.isNotBlank() }
        } finally {
            stream.release()
        }
    }

    @Synchronized
    fun unload() {
        recognizer?.release()
        recognizer = null
        loadedKey = null
    }

    /**
     * Filtro VAD (Silero): concatena solo i segmenti di parlato.
     * Restituisce null se non rileva parlato; se il VAD fallisce, restituisce
     * l'audio originale per non bloccare la trascrizione.
     */
    fun filterSpeech(samples: FloatArray): FloatArray? {
        if (samples.size < SAMPLE_RATE * 3 / 10) return null
        val vadFile = ensureVadFile() ?: return samples
        var vad: Vad? = null
        try {
            val config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadFile.absolutePath,
                    threshold = 0.5f,
                    minSilenceDuration = 0.25f,
                    minSpeechDuration = 0.25f,
                    windowSize = VAD_WINDOW,
                    maxSpeechDuration = 30f,
                ),
                sampleRate = SAMPLE_RATE,
                numThreads = 1,
                provider = "cpu",
                debug = false,
            )
            vad = Vad(null, config)
            var i = 0
            while (i < samples.size) {
                val n = minOf(VAD_WINDOW, samples.size - i)
                val chunk = if (n == VAD_WINDOW) {
                    samples.copyOfRange(i, i + VAD_WINDOW)
                } else {
                    FloatArray(VAD_WINDOW).also { System.arraycopy(samples, i, it, 0, n) }
                }
                vad.acceptWaveform(chunk)
                i += n
            }
            vad.flush()

            val segments = ArrayList<FloatArray>()
            var total = 0
            while (!vad.empty()) {
                val seg = vad.front()
                if (seg.samples.isNotEmpty()) {
                    segments.add(seg.samples)
                    total += seg.samples.size
                }
                vad.pop()
            }
            if (total < SAMPLE_RATE / 5) return null // meno di 0,2 s di parlato
            val out = FloatArray(total)
            var offset = 0
            for (seg in segments) {
                System.arraycopy(seg, 0, out, offset, seg.size)
                offset += seg.size
            }
            return out
        } catch (_: Throwable) {
            return samples
        } finally {
            try {
                vad?.release()
            } catch (_: Throwable) {
            }
        }
    }

    private fun ensureVadFile(): File? {
        return try {
            val file = File(context.filesDir, "vad/silero_vad.onnx")
            if (!file.isFile || file.length() < 10_000) {
                file.parentFile?.mkdirs()
                context.assets.open("vad/silero_vad.onnx").use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
            }
            file
        } catch (_: Throwable) {
            null
        }
    }

    private fun cleanText(raw: String): String {
        var text = raw.trim()
        text = text.replace(Regex("\\[(BLANK_AUDIO|SILENCE|MUSIC|INAUDIBLE|NOISE)]", RegexOption.IGNORE_CASE), "")
        text = text.replace(Regex("\\s+"), " ").trim()
        // Whisper a volte restituisce solo un'annotazione tra parentesi: non è testo dettato.
        if (text.startsWith("(") && text.endsWith(")") && text.length < 40) return ""
        if (text.startsWith("[") && text.endsWith("]") && text.length < 40) return ""
        return text
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        private const val VAD_WINDOW = 512
    }
}
