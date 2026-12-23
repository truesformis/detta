package com.detta.app.asr

import com.detta.app.util.formatMB
import java.util.Locale

data class ModelFile(val name: String, val sizeBytes: Long, val url: String, val sha256: String)

data class LanguageOption(val code: String, val label: String)

data class AsrModel(
    val id: String,
    val name: String,
    val vendor: String,
    val description: String,
    val speedLabel: String,
    val accuracyLabel: String,
    val recommended: Boolean,
    val kind: Kind,
    val sizeBytes: Long,
    val files: List<ModelFile>,
    val encoderFileName: String,
    val decoderFileName: String,
    val tokensFileName: String,
    val joinerFileName: String = "",
) {
    enum class Kind { PARAKEET, WHISPER }

    val sizeLabel: String get() = ModelCatalog.formatSize(sizeBytes)
}

/**
 * Catalogo dei modelli vocali per sherpa-onnx, con commit, dimensione e SHA-256
 * fissati per ogni file (il download li verifica).
 * Stessi modelli di Handy: Parakeet V3 (NVIDIA) e Whisper (OpenAI).
 */
object ModelCatalog {

    private fun hf(repo: String, revision: String, file: String) =
        "https://huggingface.co/csukuangfj/$repo/resolve/$revision/$file"

    private val PARAKEET_REV = "47ae16ffe8296c615b38407145d645adf5f9e8c0"
    private val WHISPER_TINY_REV = "65176e2deb88badc814a94058666cadccc29b61c"
    private val WHISPER_BASE_REV = "bb53ee204431c90d314c1cc08d28d23e5b7927cc"
    private val WHISPER_SMALL_REV = "8f3c18b358db4d1f2fc1eae49d75cd20989e4309"

    private val PARAKEET_REPO = "sherpa-onnx-nemo-parakeet-tdt-0.6b-v3-int8"

    private fun whisperFiles(
        prefix: String,
        repo: String,
        revision: String,
        encSize: Long,
        encSha: String,
        decSize: Long,
        decSha: String,
        tokensSize: Long,
        tokensSha: String,
    ): List<ModelFile> =
        listOf(
            ModelFile("$prefix-encoder.int8.onnx", encSize, hf(repo, revision, "$prefix-encoder.int8.onnx"), encSha),
            ModelFile("$prefix-decoder.int8.onnx", decSize, hf(repo, revision, "$prefix-decoder.int8.onnx"), decSha),
            ModelFile("$prefix-tokens.txt", tokensSize, hf(repo, revision, "$prefix-tokens.txt"), tokensSha),
        )

    val models: List<AsrModel> = listOf(
        AsrModel(
            id = "parakeet-v3",
            name = "Parakeet V3",
            vendor = "NVIDIA · 25 lingue europee",
            description = "Il consigliato: veloce e preciso con l'italiano e le altre lingue europee. Rileva la lingua da solo.",
            speedLabel = "Veloce",
            accuracyLabel = "Precisione alta",
            recommended = true,
            kind = AsrModel.Kind.PARAKEET,
            sizeBytes = 671_607_391L,
            files = listOf(
                ModelFile("encoder.int8.onnx", 653_312_901L, hf(PARAKEET_REPO, PARAKEET_REV, "encoder.int8.onnx"), "269c3819b33395c9a85b68afa6378d76cb52ccb2f38cb9e657285c23e0a1ebe8"),
                ModelFile("decoder.int8.onnx", 11_845_274L, hf(PARAKEET_REPO, PARAKEET_REV, "decoder.int8.onnx"), "0222a86147299d4dee90edf95b6d13827edb42ad8b7c9cf0b2582f030937c0b5"),
                ModelFile("joiner.int8.onnx", 6_355_277L, hf(PARAKEET_REPO, PARAKEET_REV, "joiner.int8.onnx"), "cbd02f3696e9944970111fb439d9c3fd365a80374565f13f2b9c7007d253fc98"),
                ModelFile("tokens.txt", 93_939L, hf(PARAKEET_REPO, PARAKEET_REV, "tokens.txt"), "d58544679ea4bc6ac563d1f545eb7d474bd6cfa467f0a6e2c1dc1c7d37e3c35d"),
            ),
            encoderFileName = "encoder.int8.onnx",
            decoderFileName = "decoder.int8.onnx",
            joinerFileName = "joiner.int8.onnx",
            tokensFileName = "tokens.txt",
        ),
        AsrModel(
            id = "whisper-base",
            name = "Whisper Base",
            vendor = "OpenAI · 99+ lingue",
            description = "Buon equilibrio tra velocità e precisione. Multilingue, con lingua automatica o a scelta.",
            speedLabel = "Media",
            accuracyLabel = "Precisione buona",
            recommended = false,
            kind = AsrModel.Kind.WHISPER,
            sizeBytes = 160_609_290L,
            files = whisperFiles(
                "base", "sherpa-onnx-whisper-base", WHISPER_BASE_REV,
                29_120_534L, "0b8fb1304b6109976038efff5ace81720e00386f3ff6b54ee8c75291ca0a1e11",
                130_672_026L, "9759d217388a01b3a4c7c15533201067b48ae819c4daafc8624e64b9409dc02d",
                816_730L, "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126",
            ),
            encoderFileName = "base-encoder.int8.onnx",
            decoderFileName = "base-decoder.int8.onnx",
            tokensFileName = "base-tokens.txt",
        ),
        AsrModel(
            id = "whisper-tiny",
            name = "Whisper Tiny",
            vendor = "OpenAI · 99+ lingue",
            description = "Il più leggero: pochi secondi di download e trascrizione rapida. Ideale per iniziare o per telefoni meno potenti.",
            speedLabel = "Veloce",
            accuracyLabel = "Precisione discreta",
            recommended = false,
            kind = AsrModel.Kind.WHISPER,
            sizeBytes = 103_609_903L,
            files = whisperFiles(
                "tiny", "sherpa-onnx-whisper-tiny", WHISPER_TINY_REV,
                12_937_772L, "d24fb083ae3b1041fc24e97971d60e280c9342201fbb67b0ab428a8b4a51a434",
                89_855_401L, "d2fece8dd42771f1df975c6c0445770d0c292bf7547c2cae04a6c0cc57540925",
                816_730L, "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126",
            ),
            encoderFileName = "tiny-encoder.int8.onnx",
            decoderFileName = "tiny-decoder.int8.onnx",
            tokensFileName = "tiny-tokens.txt",
        ),
        AsrModel(
            id = "whisper-small",
            name = "Whisper Small",
            vendor = "OpenAI · 99+ lingue",
            description = "Il Whisper più preciso della selezione. Occupa più spazio ed è più lento su telefoni meno recenti.",
            speedLabel = "Lenta",
            accuracyLabel = "Precisione ottima",
            recommended = false,
            kind = AsrModel.Kind.WHISPER,
            sizeBytes = 375_485_327L,
            files = whisperFiles(
                "small", "sherpa-onnx-whisper-small", WHISPER_SMALL_REV,
                112_442_483L, "4cbe7b22fa9026b843b60a68640c747de05bafb1a11b57edc0e66c232d9f33a9",
                262_226_114L, "acad50b5c782696e91b55914cc5ab4f756f1532f76e22aa6fc615f39fb69a8ee",
                816_730L, "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126",
            ),
            encoderFileName = "small-encoder.int8.onnx",
            decoderFileName = "small-decoder.int8.onnx",
            tokensFileName = "small-tokens.txt",
        ),
    )

    val languages: List<LanguageOption> = listOf(
        LanguageOption("auto", "Rileva automaticamente"),
        LanguageOption("it", "Italiano"),
        LanguageOption("en", "Inglese"),
        LanguageOption("es", "Spagnolo"),
        LanguageOption("fr", "Francese"),
        LanguageOption("de", "Tedesco"),
        LanguageOption("pt", "Portoghese"),
        LanguageOption("nl", "Olandese"),
        LanguageOption("pl", "Polacco"),
        LanguageOption("ru", "Russo"),
        LanguageOption("uk", "Ucraino"),
        LanguageOption("ro", "Rumeno"),
        LanguageOption("el", "Greco"),
        LanguageOption("sv", "Svedese"),
        LanguageOption("cs", "Ceco"),
        LanguageOption("da", "Danese"),
        LanguageOption("fi", "Finlandese"),
        LanguageOption("hu", "Ungherese"),
        LanguageOption("bg", "Bulgaro"),
        LanguageOption("hr", "Croato"),
        LanguageOption("sk", "Slovacco"),
        LanguageOption("sl", "Sloveno"),
        LanguageOption("lt", "Lituano"),
        LanguageOption("lv", "Lettone"),
        LanguageOption("et", "Estone"),
        LanguageOption("mt", "Maltese"),
        LanguageOption("tr", "Turco"),
        LanguageOption("ar", "Arabo"),
        LanguageOption("hi", "Hindi"),
        LanguageOption("zh", "Cinese"),
        LanguageOption("ja", "Giapponese"),
        LanguageOption("ko", "Coreano"),
        LanguageOption("id", "Indonesiano"),
        LanguageOption("vi", "Vietnamita"),
        LanguageOption("th", "Thailandese"),
        LanguageOption("ca", "Catalano"),
        LanguageOption("he", "Ebraico"),
    )

    fun byId(id: String): AsrModel? = models.firstOrNull { it.id == id }

    fun languageLabel(code: String): String = languages.firstOrNull { it.code == code }?.label ?: code

    fun formatSize(bytes: Long): String =
        if (bytes >= 1_000_000_000L) String.format(Locale.ITALY, "%.1f GB", bytes / 1_000_000_000.0)
        else "${formatMB(bytes)} MB"
}
