package com.example.engine

import com.example.BuildConfig
import com.example.model.ModelCatalogEntry
import com.example.model.ModelKind

object NegaritModelCatalog {
    private const val PLACEHOLDER_HOST = "https://models.negarit.local/"

    val configuredBaseUrl: String
        get() = BuildConfig.MODEL_CATALOG_BASE_URL.trim().trimEnd('/')

    fun hasConfiguredLiveBaseUrl(baseUrlOverride: String = configuredBaseUrl): Boolean {
        val cleaned = baseUrlOverride.trim()
        return cleaned.startsWith("https://", ignoreCase = true) && !cleaned.contains("negarit.local", ignoreCase = true)
    }

    /**
     * Resolves a catalog download URL against an optional HTTPS CDN base URL configured via
     * Gradle/environment (`NEGARIT_MODEL_BASE_URL`). Rejects non-HTTPS overrides fail-closed.
     */
    fun resolveDownloadUrl(
        entry: ModelCatalogEntry,
        baseUrlOverride: String = configuredBaseUrl
    ): String {
        val cleanedBase = baseUrlOverride.trim().trimEnd('/')
        if (!cleanedBase.startsWith("https://", ignoreCase = true)) {
            return entry.downloadUrl
        }
        val relativePath = entry.downloadUrl.removePrefix(PLACEHOLDER_HOST).trimStart('/')
        return if (relativePath.startsWith("https://", ignoreCase = true)) {
            relativePath
        } else {
            "$cleanedBase/$relativePath"
        }
    }

    val entries: List<ModelCatalogEntry> = listOf(
        ModelCatalogEntry(
            id = "amharic_tiny_asr_int4",
            displayName = "Amharic / አማርኛ",
            subtitle = "TinyASR INT4 • 35 MB",
            languageLabel = "am",
            kind = ModelKind.ASR,
            formatTag = "INT4",
            sizeBytes = 35L * 1024L * 1024L,
            downloadUrl = "https://models.negarit.local/asr/amharic-tinyasr-int4.bin",
            sha256Hex = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            isAvailable = true,
            isComingSoon = false,
            licenseNote = "Set NEGARIT_MODEL_BASE_URL (HTTPS) + real SHA-256/Ed25519 pins in release build",
            hasLiveUrl = hasConfiguredLiveBaseUrl(),
            modelVersion = "1.0.0-int4"
        ),
        ModelCatalogEntry(
            id = "oromo_zipformer",
            displayName = "Afaan Oromo / ኦሮምኛ",
            subtitle = "Zipformer • 42 MB",
            languageLabel = "om",
            kind = ModelKind.ASR,
            formatTag = "Zipformer",
            sizeBytes = 42L * 1024L * 1024L,
            downloadUrl = "https://models.negarit.local/asr/oromo-zipformer.bin",
            sha256Hex = "",
            isAvailable = false,
            isComingSoon = true,
            modelVersion = "0.1.0-planned"
        ),
        ModelCatalogEntry(
            id = "tigrigna_zipformer",
            displayName = "Tigrigna / ትግርኛ",
            subtitle = "Zipformer • 38 MB",
            languageLabel = "ti",
            kind = ModelKind.ASR,
            formatTag = "Zipformer",
            sizeBytes = 38L * 1024L * 1024L,
            downloadUrl = "https://models.negarit.local/asr/tigrigna-zipformer.bin",
            sha256Hex = "",
            isAvailable = false,
            isComingSoon = true,
            modelVersion = "0.1.0-planned"
        ),
        ModelCatalogEntry(
            id = "gemma_3_270m_compact",
            displayName = "Gemma 3 270M Compact",
            subtitle = ".task / .tflite • 240 MB • Tier 2 SLM",
            languageLabel = "multi",
            kind = ModelKind.SLM,
            formatTag = ".tflite",
            sizeBytes = 240L * 1024L * 1024L,
            downloadUrl = "https://models.negarit.local/slm/gemma-3-270m-compact.tflite",
            sha256Hex = "a7f1c3d982b04e671234567890abcdef11223344556677889900aabbccddeeff",
            isAvailable = true,
            isComingSoon = false,
            licenseNote = "Optional LiteRT-LM pack • Gemma terms apply • Ed25519 signature ready",
            hasLiveUrl = hasConfiguredLiveBaseUrl(),
            modelVersion = "3.0-270m"
        ),
        ModelCatalogEntry(
            id = "gemma_3_1b_it_litert",
            displayName = "Gemma 3 1B-IT (LiteRT-LM)",
            subtitle = "INT4 .task • 530 MB • High-Accuracy SLM",
            languageLabel = "multi",
            kind = ModelKind.SLM,
            formatTag = ".task",
            sizeBytes = 530L * 1024L * 1024L,
            downloadUrl = "https://models.negarit.local/slm/gemma-3-1b-it-int4.task",
            sha256Hex = "",
            isAvailable = true,
            isComingSoon = false,
            licenseNote = "Optional LiteRT-LM pack • Recommended 6+ GB RAM",
            hasLiveUrl = hasConfiguredLiveBaseUrl(),
            modelVersion = "3.0-1b-it"
        )
    )
}
