package com.detta.app.asr

import android.content.Context
import com.detta.app.util.sha256Hex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.coroutines.coroutineContext

enum class DownloadStatus { DOWNLOADING, ERROR }

data class DownloadState(
    val modelId: String,
    val status: DownloadStatus,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val error: String? = null,
) {
    val progress: Float
        get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
}

/**
 * Cartella dei modelli e download diretto dei file ONNX da Hugging Face.
 * I file parziali (.part) restano su disco: un nuovo tentativo riprende da
 * dove si era fermato (HTTP Range). Ogni file viene accettato solo se
 * dimensione e SHA-256 corrispondono a quelli fissati nel catalogo.
 */
object ModelRepository {
    private const val BUFFER_SIZE = 256 * 1024

    private lateinit var rootDir: File
    private val _downloads = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadState>> = _downloads.asStateFlow()

    fun init(context: Context) {
        rootDir = File(context.applicationContext.filesDir, "models")
    }

    fun dirFor(modelId: String): File = File(rootDir, modelId)

    fun isInstalled(modelId: String): Boolean {
        val model = ModelCatalog.byId(modelId) ?: return false
        val dir = dirFor(modelId)
        return model.files.all { f ->
            val file = File(dir, f.name)
            file.isFile && file.length() == f.sizeBytes
        }
    }

    fun installedModels(): List<AsrModel> = ModelCatalog.models.filter { isInstalled(it.id) }

    fun installedBytes(): Long =
        ModelCatalog.models.filter { isInstalled(it.id) }.sumOf { m -> m.files.sumOf { it.sizeBytes } }

    fun delete(modelId: String) {
        try {
            dirFor(modelId).deleteRecursively()
        } catch (_: Exception) {
        }
        _downloads.update { it - modelId }
    }

    fun setProgress(modelId: String, downloaded: Long, total: Long) {
        _downloads.update { it + (modelId to DownloadState(modelId, DownloadStatus.DOWNLOADING, downloaded, total)) }
    }

    fun setError(modelId: String, message: String) {
        val total = ModelCatalog.byId(modelId)?.sizeBytes ?: 0L
        _downloads.update { it + (modelId to DownloadState(modelId, DownloadStatus.ERROR, 0L, total, message)) }
    }

    fun clearState(modelId: String) {
        _downloads.update { it - modelId }
    }

    suspend fun downloadModel(modelId: String, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val model = ModelCatalog.byId(modelId) ?: throw IOException("Modello sconosciuto")
        val dir = dirFor(modelId)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Impossibile creare la cartella del modello")

        val total = model.sizeBytes
        var downloaded = 0L
        for (f in model.files) {
            val target = File(dir, f.name)
            val part = File(dir, f.name + ".part")
            downloaded += when {
                target.isFile && target.length() == f.sizeBytes -> f.sizeBytes
                part.isFile && part.length() <= f.sizeBytes -> part.length()
                else -> 0L
            }
        }
        onProgress(downloaded, total)

        for (f in model.files) {
            coroutineContext.ensureActive()
            val target = File(dir, f.name)
            val part = File(dir, f.name + ".part")
            if (target.isFile && target.length() == f.sizeBytes) continue
            if (target.exists()) target.delete()

            var existing = if (part.isFile && part.length() <= f.sizeBytes) part.length() else 0L
            if (existing == f.sizeBytes && existing > 0) {
                // Download già completo: si accetta solo se l'hash corrisponde.
                if (part.sha256Hex() == f.sha256.lowercase(Locale.US)) {
                    if (!part.renameTo(target)) {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                    }
                    continue
                }
                part.delete()
                downloaded -= existing
                existing = 0L
            }

            if (!f.url.startsWith("https://huggingface.co/")) {
                throw IOException("Origine del modello non consentita (${f.name})")
            }
            val conn = (URL(f.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Detta-Android/0.1")
                if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
            }
            try {
                val code = conn.responseCode
                val append: Boolean
                when (code) {
                    HttpURLConnection.HTTP_PARTIAL -> append = true
                    HttpURLConnection.HTTP_OK -> {
                        append = false
                        if (existing > 0) {
                            downloaded -= existing
                            existing = 0
                            part.delete()
                        }
                    }
                    416 -> {
                        part.delete()
                        downloaded -= existing
                        throw IOException("Download non valido, riprova")
                    }
                    else -> throw IOException("Errore di rete (HTTP $code)")
                }
                conn.inputStream.use { input ->
                    FileOutputStream(part, append).use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read > 0) {
                                output.write(buffer, 0, read)
                                downloaded += read
                                onProgress(downloaded, total)
                            }
                        }
                        output.flush()
                    }
                }
            } finally {
                conn.disconnect()
            }

            if (!part.isFile || part.length() != f.sizeBytes) {
                throw IOException("Download incompleto (${f.name})")
            }
            if (part.sha256Hex() != f.sha256.lowercase(Locale.US)) {
                part.delete()
                throw IOException("File non valido (${f.name}): riprova il download")
            }
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
        }

        onProgress(total, total)
        if (!isInstalled(modelId)) throw IOException("Installazione non valida")
    }
}
