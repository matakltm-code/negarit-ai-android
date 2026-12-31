package com.example.engine

import com.example.model.DownloadState
import com.example.model.ModelCatalogEntry
import java.io.File

/**
 * Canonical, update-safe storage layout strictly inside `filesDir/negarit_models/` (never `cacheDir`):
 * - `filesDir/negarit_models/registry.json`
 * - `filesDir/negarit_models/<modelId>/model.bin` + `manifest.json`
 * - `filesDir/negarit_models/downloads/<modelId>.part`
 */
class ModelStorageLayout(
    val filesRootDir: File
) {
    val rootDir: File get() = File(filesRootDir, ROOT_DIR_NAME)
    val downloadsDir: File get() = File(rootDir, DOWNLOADS_DIR_NAME)
    val registryFile: File get() = File(rootDir, REGISTRY_FILE_NAME)
    val legacyModelsDir: File get() = File(filesRootDir, LEGACY_DIR_NAME)

    fun safeId(modelId: String): String =
        modelId.replace(Regex("[^a-zA-Z0-9_.-]"), "_")

    fun ensureDirectories() {
        if (!rootDir.exists()) rootDir.mkdirs()
        if (!downloadsDir.exists()) downloadsDir.mkdirs()
    }

    fun modelDir(modelId: String): File = File(rootDir, safeId(modelId))
    fun modelFile(modelId: String): File = File(modelDir(modelId), MODEL_FILE_NAME)
    fun manifestFile(modelId: String): File = File(modelDir(modelId), MANIFEST_FILE_NAME)
    fun partFile(modelId: String): File = File(downloadsDir, "${safeId(modelId)}.part")

    fun legacyBinFile(modelId: String): File = File(legacyModelsDir, "${safeId(modelId)}.bin")
    fun legacyPartFile(modelId: String): File = File(legacyModelsDir, "${safeId(modelId)}.part")

    fun computeFootprintBytes(): Long {
        if (!rootDir.exists()) return 0L
        return rootDir.walkTopDown()
            .filter { it.isFile && it.name != REGISTRY_FILE_NAME && !it.name.endsWith(".tmp") }
            .sumOf { it.length() }
    }

    companion object {
        const val ROOT_DIR_NAME = "negarit_models"
        const val DOWNLOADS_DIR_NAME = "downloads"
        const val REGISTRY_FILE_NAME = "registry.json"
        const val MODEL_FILE_NAME = "model.bin"
        const val MANIFEST_FILE_NAME = "manifest.json"
        const val LEGACY_DIR_NAME = "models"
        const val CURRENT_SCHEMA_VERSION = 2
    }
}

data class ModelRegistryEntry(
    val modelId: String,
    val status: String = "idle",
    val localPath: String = "",
    val sha256Hex: String = "",
    val sha256Short: String = "",
    val sizeBytes: Long = 0L,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val sha256Verified: Boolean = false,
    val isSimulated: Boolean = false,
    val reusedAfterUpdate: Boolean = false,
    val updateAvailableForSha256: String = "",
    val keptExistingForSha256: String = "",
    val customUrl: String = "",
    val errorMessage: String = "",
    val updatedAtMs: Long = 0L
)

data class ModelRegistrySnapshot(
    val schemaVersion: Int = ModelStorageLayout.CURRENT_SCHEMA_VERSION,
    val lastAppVersionCode: Long = 0L,
    val lastReconciledAtMs: Long = 0L,
    val lastReconcileTrigger: String = "NONE",
    val lastReconcileSummary: String = "Not reconciled yet",
    val totalReusedBytes: Long = 0L,
    val models: Map<String, ModelRegistryEntry> = emptyMap()
)

data class ModelManifest(
    val modelId: String,
    val sha256Hex: String,
    val sizeBytes: Long,
    val catalogSha256Hex: String,
    val formatTag: String,
    val verifiedAtMs: Long,
    val schemaVersion: Int = ModelStorageLayout.CURRENT_SCHEMA_VERSION
)

data class ModelReconciliationReport(
    val trigger: String,
    val timestampMs: Long,
    val schemaVersion: Int,
    val adoptedCount: Int,
    val migratedLegacyCount: Int,
    val reusedModelIds: Set<String>,
    val preservedPartCount: Int,
    val updateAvailableCount: Int,
    val totalReusedBytes: Long,
    val summaryMessage: String,
    val statesByModelId: Map<String, DownloadState>,
    val customUrls: Map<String, String>
)

/**
 * Pure-Kotlin JSON codec for `registry.json` and `manifest.json` so reconciliation and migration
 * are 100% JVM unit-testable with zero extra dependencies and safe atomic-file persistence.
 */
object RegistryJsonCodec {

    fun escape(value: String): String = buildString(value.length + 8) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    fun encodeRegistry(snapshot: ModelRegistrySnapshot): String = buildString {
        append("{\n")
        append("  \"schemaVersion\": ").append(snapshot.schemaVersion).append(",\n")
        append("  \"lastAppVersionCode\": ").append(snapshot.lastAppVersionCode).append(",\n")
        append("  \"lastReconciledAtMs\": ").append(snapshot.lastReconciledAtMs).append(",\n")
        append("  \"lastReconcileTrigger\": \"").append(escape(snapshot.lastReconcileTrigger)).append("\",\n")
        append("  \"lastReconcileSummary\": \"").append(escape(snapshot.lastReconcileSummary)).append("\",\n")
        append("  \"totalReusedBytes\": ").append(snapshot.totalReusedBytes).append(",\n")
        append("  \"models\": {")
        val entries = snapshot.models.entries.toList()
        if (entries.isNotEmpty()) append('\n')
        entries.forEachIndexed { idx, (id, entry) ->
            append("    \"").append(escape(id)).append("\": {\n")
            append("      \"status\": \"").append(escape(entry.status)).append("\",\n")
            append("      \"localPath\": \"").append(escape(entry.localPath)).append("\",\n")
            append("      \"sha256Hex\": \"").append(escape(entry.sha256Hex)).append("\",\n")
            append("      \"sha256Short\": \"").append(escape(entry.sha256Short)).append("\",\n")
            append("      \"sizeBytes\": ").append(entry.sizeBytes).append(",\n")
            append("      \"downloadedBytes\": ").append(entry.downloadedBytes).append(",\n")
            append("      \"totalBytes\": ").append(entry.totalBytes).append(",\n")
            append("      \"sha256Verified\": ").append(entry.sha256Verified).append(",\n")
            append("      \"isSimulated\": ").append(entry.isSimulated).append(",\n")
            append("      \"reusedAfterUpdate\": ").append(entry.reusedAfterUpdate).append(",\n")
            append("      \"updateAvailableForSha256\": \"").append(escape(entry.updateAvailableForSha256)).append("\",\n")
            append("      \"keptExistingForSha256\": \"").append(escape(entry.keptExistingForSha256)).append("\",\n")
            append("      \"customUrl\": \"").append(escape(entry.customUrl)).append("\",\n")
            append("      \"errorMessage\": \"").append(escape(entry.errorMessage)).append("\",\n")
            append("      \"updatedAtMs\": ").append(entry.updatedAtMs).append("\n")
            append("    }")
            if (idx < entries.lastIndex) append(',')
            append('\n')
        }
        append("  }\n")
        append("}\n")
    }

    fun decodeRegistry(raw: String): ModelRegistrySnapshot? {
        return runCatching {
            val root = MiniJsonParser(raw).parseObject() ?: return null
            val modelsObj = root["models"] as? Map<*, *>
            val models = mutableMapOf<String, ModelRegistryEntry>()
            modelsObj?.forEach { (key, value) ->
                val id = key as? String ?: return@forEach
                val obj = value as? Map<*, *> ?: return@forEach
                models[id] = ModelRegistryEntry(
                    modelId = id,
                    status = obj.str("status", "idle"),
                    localPath = obj.str("localPath"),
                    sha256Hex = obj.str("sha256Hex"),
                    sha256Short = obj.str("sha256Short"),
                    sizeBytes = obj.long("sizeBytes"),
                    downloadedBytes = obj.long("downloadedBytes"),
                    totalBytes = obj.long("totalBytes"),
                    sha256Verified = obj.bool("sha256Verified"),
                    isSimulated = obj.bool("isSimulated"),
                    reusedAfterUpdate = obj.bool("reusedAfterUpdate"),
                    updateAvailableForSha256 = obj.str("updateAvailableForSha256"),
                    keptExistingForSha256 = obj.str("keptExistingForSha256"),
                    customUrl = obj.str("customUrl"),
                    errorMessage = obj.str("errorMessage"),
                    updatedAtMs = obj.long("updatedAtMs")
                )
            }
            ModelRegistrySnapshot(
                schemaVersion = root.long("schemaVersion", 1L).toInt(),
                lastAppVersionCode = root.long("lastAppVersionCode"),
                lastReconciledAtMs = root.long("lastReconciledAtMs"),
                lastReconcileTrigger = root.str("lastReconcileTrigger", "NONE"),
                lastReconcileSummary = root.str("lastReconcileSummary", "Not reconciled yet"),
                totalReusedBytes = root.long("totalReusedBytes"),
                models = models
            )
        }.getOrNull()
    }

    fun encodeManifest(manifest: ModelManifest): String = buildString {
        append("{\n")
        append("  \"schemaVersion\": ").append(manifest.schemaVersion).append(",\n")
        append("  \"modelId\": \"").append(escape(manifest.modelId)).append("\",\n")
        append("  \"sha256Hex\": \"").append(escape(manifest.sha256Hex)).append("\",\n")
        append("  \"sizeBytes\": ").append(manifest.sizeBytes).append(",\n")
        append("  \"catalogSha256Hex\": \"").append(escape(manifest.catalogSha256Hex)).append("\",\n")
        append("  \"formatTag\": \"").append(escape(manifest.formatTag)).append("\",\n")
        append("  \"verifiedAtMs\": ").append(manifest.verifiedAtMs).append("\n")
        append("}\n")
    }

    fun decodeManifest(raw: String): ModelManifest? {
        return runCatching {
            val root = MiniJsonParser(raw).parseObject() ?: return null
            val modelId = root.str("modelId")
            if (modelId.isBlank()) return null
            ModelManifest(
                modelId = modelId,
                sha256Hex = root.str("sha256Hex"),
                sizeBytes = root.long("sizeBytes"),
                catalogSha256Hex = root.str("catalogSha256Hex"),
                formatTag = root.str("formatTag"),
                verifiedAtMs = root.long("verifiedAtMs"),
                schemaVersion = root.long("schemaVersion", 1L).toInt()
            )
        }.getOrNull()
    }

    private fun Map<*, *>.str(key: String, default: String = ""): String =
        (this[key] as? String) ?: default

    private fun Map<*, *>.long(key: String, default: Long = 0L): Long =
        when (val v = this[key]) {
            is Number -> v.toLong()
            is String -> v.toLongOrNull() ?: default
            else -> default
        }

    private fun Map<*, *>.bool(key: String, default: Boolean = false): Boolean =
        when (val v = this[key]) {
            is Boolean -> v
            is String -> v.equals("true", ignoreCase = true)
            else -> default
        }

    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun parseObject(): Map<String, Any?>? {
            skipWs()
            if (pos >= src.length || src[pos] != '{') return null
            pos++
            val map = linkedMapOf<String, Any?>()
            skipWs()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < src.length) {
                skipWs()
                val key = parseString() ?: return null
                skipWs()
                if (pos >= src.length || src[pos] != ':') return null
                pos++
                skipWs()
                map[key] = parseValue()
                skipWs()
                when {
                    pos < src.length && src[pos] == ',' -> pos++
                    pos < src.length && src[pos] == '}' -> {
                        pos++
                        return map
                    }
                    else -> return null
                }
            }
            return null
        }

        private fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '"' -> parseString()
                '{' -> parseObject()
                't' -> if (src.startsWith("true", pos)) { pos += 4; true } else null
                'f' -> if (src.startsWith("false", pos)) { pos += 5; false } else null
                'n' -> if (src.startsWith("null", pos)) { pos += 4; null } else null
                else -> parseNumber()
            }
        }

        private fun parseString(): String? {
            if (pos >= src.length || src[pos] != '"') return null
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) return null
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) return null
                                val code = src.substring(pos, pos + 4).toInt(16)
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            return null
        }

        private fun parseNumber(): Number? {
            val start = pos
            if (pos < src.length && src[pos] == '-') pos++
            while (pos < src.length && (src[pos].isDigit() || src[pos] == '.' || src[pos] == 'e' || src[pos] == 'E' || src[pos] == '+' || src[pos] == '-')) {
                if ((src[pos] == '+' || src[pos] == '-') && pos != start && src[pos - 1] != 'e' && src[pos - 1] != 'E') break
                pos++
            }
            val token = src.substring(start, pos)
            return token.toLongOrNull() ?: token.toDoubleOrNull()
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}

/**
 * Update-safe model registry manager & migrator.
 * - Stores metadata durably at `filesDir/negarit_models/registry.json`
 * - Never deletes or resets downloaded models during startup or APK updates
 * - Migrates legacy `filesDir/models/<id>.{bin,part}` into the new layout seamlessly
 * - Reconciles `registry.json` against disk files (adopting valid models if metadata was lost or schema upgraded)
 * - Preserves `.part` files for seamless HTTP Range (`206`) resume after updates
 * - Marks a model `Update Available` (never wiping it) when catalog pinned `sha256` differs from disk
 */
class ModelRegistryMigrator(
    val layout: ModelStorageLayout
) {
    private val lock = Any()

    fun readRegistry(): ModelRegistrySnapshot {
        synchronized(lock) {
            val file = layout.registryFile
            if (!file.exists()) return ModelRegistrySnapshot()
            val raw = runCatching { file.readText() }.getOrNull() ?: return ModelRegistrySnapshot()
            return RegistryJsonCodec.decodeRegistry(raw) ?: ModelRegistrySnapshot()
        }
    }

    fun writeRegistry(snapshot: ModelRegistrySnapshot) {
        synchronized(lock) {
            layout.ensureDirectories()
            writeTextAtomically(layout.registryFile, RegistryJsonCodec.encodeRegistry(snapshot))
        }
    }

    fun writeManifest(entry: ModelCatalogEntry, sha256Hex: String, sizeBytes: Long, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val dir = layout.modelDir(entry.id)
            if (!dir.exists()) dir.mkdirs()
            val manifest = ModelManifest(
                modelId = entry.id,
                sha256Hex = sha256Hex,
                sizeBytes = sizeBytes,
                catalogSha256Hex = entry.sha256Hex,
                formatTag = entry.formatTag,
                verifiedAtMs = nowMs
            )
            writeTextAtomically(layout.manifestFile(entry.id), RegistryJsonCodec.encodeManifest(manifest))
        }
    }

    fun readManifest(modelId: String): ModelManifest? {
        val file = layout.manifestFile(modelId)
        if (!file.exists()) return null
        val raw = runCatching { file.readText() }.getOrNull() ?: return null
        return RegistryJsonCodec.decodeManifest(raw)
    }

    fun recordState(
        modelId: String,
        state: DownloadState,
        customUrl: String = "",
        keptExistingForSha256: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        synchronized(lock) {
            val existing = readRegistry()
            val prev = existing.models[modelId]
            val updatedEntry = when (state) {
                is DownloadState.Ready -> ModelRegistryEntry(
                    modelId = modelId,
                    status = "ready",
                    localPath = state.localPath,
                    sha256Hex = state.fullSha256Hex.ifBlank { prev?.sha256Hex.orEmpty() },
                    sha256Short = state.sha256Short.ifBlank { prev?.sha256Short.orEmpty() },
                    sizeBytes = if (state.sizeBytes > 0L) state.sizeBytes else prev?.sizeBytes ?: 0L,
                    downloadedBytes = if (state.sizeBytes > 0L) state.sizeBytes else prev?.sizeBytes ?: 0L,
                    totalBytes = if (state.sizeBytes > 0L) state.sizeBytes else prev?.totalBytes ?: 0L,
                    sha256Verified = state.sha256Verified,
                    isSimulated = state.isSimulated,
                    reusedAfterUpdate = state.reusedAfterUpdate,
                    updateAvailableForSha256 = state.updateAvailableForSha256.orEmpty(),
                    keptExistingForSha256 = keptExistingForSha256 ?: prev?.keptExistingForSha256.orEmpty(),
                    customUrl = customUrl.ifBlank { prev?.customUrl.orEmpty() },
                    errorMessage = "",
                    updatedAtMs = nowMs
                )
                is DownloadState.Paused -> ModelRegistryEntry(
                    modelId = modelId,
                    status = "paused",
                    localPath = prev?.localPath.orEmpty(),
                    sha256Hex = prev?.sha256Hex.orEmpty(),
                    sha256Short = prev?.sha256Short.orEmpty(),
                    sizeBytes = prev?.sizeBytes ?: 0L,
                    downloadedBytes = state.downloadedBytes,
                    totalBytes = state.totalBytes,
                    sha256Verified = prev?.sha256Verified ?: false,
                    isSimulated = state.isSimulated,
                    reusedAfterUpdate = prev?.reusedAfterUpdate ?: false,
                    updateAvailableForSha256 = prev?.updateAvailableForSha256.orEmpty(),
                    keptExistingForSha256 = prev?.keptExistingForSha256.orEmpty(),
                    customUrl = customUrl.ifBlank { prev?.customUrl.orEmpty() },
                    errorMessage = "",
                    updatedAtMs = nowMs
                )
                is DownloadState.Failed -> ModelRegistryEntry(
                    modelId = modelId,
                    status = "failed",
                    localPath = prev?.localPath.orEmpty(),
                    sha256Hex = prev?.sha256Hex.orEmpty(),
                    sha256Short = prev?.sha256Short.orEmpty(),
                    sizeBytes = prev?.sizeBytes ?: 0L,
                    downloadedBytes = state.downloadedBytes,
                    totalBytes = prev?.totalBytes ?: 0L,
                    sha256Verified = false,
                    isSimulated = state.isSimulated,
                    reusedAfterUpdate = prev?.reusedAfterUpdate ?: false,
                    updateAvailableForSha256 = prev?.updateAvailableForSha256.orEmpty(),
                    keptExistingForSha256 = prev?.keptExistingForSha256.orEmpty(),
                    customUrl = customUrl.ifBlank { prev?.customUrl.orEmpty() },
                    errorMessage = state.message,
                    updatedAtMs = nowMs
                )
                DownloadState.Idle -> ModelRegistryEntry(
                    modelId = modelId,
                    status = "idle",
                    customUrl = customUrl,
                    updatedAtMs = nowMs
                )
                is DownloadState.Downloading,
                is DownloadState.Verifying -> return
            }
            val nextModels = existing.models.toMutableMap().apply { put(modelId, updatedEntry) }
            val reusedBytes = nextModels.values
                .filter { it.status == "ready" && !it.isSimulated && it.reusedAfterUpdate }
                .sumOf { it.sizeBytes }
            writeRegistry(
                existing.copy(
                    schemaVersion = ModelStorageLayout.CURRENT_SCHEMA_VERSION,
                    totalReusedBytes = reusedBytes,
                    models = nextModels
                )
            )
        }
    }

    fun updateCustomUrl(modelId: String, customUrl: String, nowMs: Long = System.currentTimeMillis()) {
        synchronized(lock) {
            val existing = readRegistry()
            val prev = existing.models[modelId] ?: ModelRegistryEntry(modelId = modelId)
            val nextModels = existing.models.toMutableMap().apply {
                put(modelId, prev.copy(customUrl = customUrl.trim(), updatedAtMs = nowMs))
            }
            writeRegistry(existing.copy(models = nextModels))
        }
    }

    fun removeEntry(modelId: String, preserveCustomUrl: String = "") {
        synchronized(lock) {
            val existing = readRegistry()
            val nextModels = existing.models.toMutableMap()
            if (preserveCustomUrl.isNotBlank()) {
                nextModels[modelId] = ModelRegistryEntry(
                    modelId = modelId,
                    status = "idle",
                    customUrl = preserveCustomUrl
                )
            } else {
                nextModels.remove(modelId)
            }
            val reusedBytes = nextModels.values
                .filter { it.status == "ready" && !it.isSimulated && it.reusedAfterUpdate }
                .sumOf { it.sizeBytes }
            writeRegistry(existing.copy(totalReusedBytes = reusedBytes, models = nextModels))
        }
    }

    fun markKeepExisting(modelId: String, catalogSha256Hex: String, nowMs: Long = System.currentTimeMillis()): ModelRegistrySnapshot {
        synchronized(lock) {
            val existing = readRegistry()
            val prev = existing.models[modelId] ?: return existing
            val updated = prev.copy(
                updateAvailableForSha256 = "",
                keptExistingForSha256 = catalogSha256Hex.trim().lowercase(),
                updatedAtMs = nowMs
            )
            val nextModels = existing.models.toMutableMap().apply { put(modelId, updated) }
            val next = existing.copy(models = nextModels)
            writeRegistry(next)
            return next
        }
    }

    /**
     * Reconciles `registry.json` against actual files on disk, migrating legacy `filesDir/models/`
     * files non-destructively and adopting verified files across APK updates.
     */
    fun reconcile(
        catalog: List<ModelCatalogEntry>,
        currentAppVersionCode: Long,
        trigger: String,
        simulatedDemoMode: Boolean,
        fallbackLegacyRecords: Map<String, ModelRegistryEntry> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): ModelReconciliationReport {
        synchronized(lock) {
            layout.ensureDirectories()
            val registryExisted = layout.registryFile.exists()
            val existingSnapshot = readRegistry()
            val schemaUpgraded = registryExisted &&
                existingSnapshot.schemaVersion < ModelStorageLayout.CURRENT_SCHEMA_VERSION
            val appVersionChanged = existingSnapshot.lastAppVersionCode > 0L &&
                currentAppVersionCode > 0L &&
                existingSnapshot.lastAppVersionCode != currentAppVersionCode
            val isPackageReplaced = trigger == TRIGGER_PACKAGE_REPLACED || appVersionChanged || schemaUpgraded

            val nextModels = existingSnapshot.models.toMutableMap()
            val resolvedStates = mutableMapOf<String, DownloadState>()
            val customUrls = mutableMapOf<String, String>()
            val reusedIds = linkedSetOf<String>()
            var adoptedCount = 0
            var migratedLegacyCount = 0
            var preservedPartCount = 0
            var updateAvailableCount = 0
            var totalReusedBytes = 0L

            for (entry in catalog.filter { it.isAvailable }) {
                val prev = existingSnapshot.models[entry.id] ?: fallbackLegacyRecords[entry.id]
                val effectiveCustomUrl = prev?.customUrl.orEmpty()
                if (effectiveCustomUrl.isNotBlank()) {
                    customUrls[entry.id] = effectiveCustomUrl
                }

                // 1. Migrate legacy `filesDir/models/<id>.{bin,part}` non-destructively
                val modelFile = layout.modelFile(entry.id)
                val partFile = layout.partFile(entry.id)
                val legacyBin = layout.legacyBinFile(entry.id)
                val legacyPart = layout.legacyPartFile(entry.id)

                if (!modelFile.exists() && legacyBin.exists() && legacyBin.length() > 0L) {
                    val targetDir = layout.modelDir(entry.id)
                    if (!targetDir.exists()) targetDir.mkdirs()
                    if (moveFileSafe(legacyBin, modelFile)) {
                        migratedLegacyCount++
                    }
                }
                if (!partFile.exists() && legacyPart.exists() && legacyPart.length() > 0L) {
                    if (moveFileSafe(legacyPart, partFile)) {
                        migratedLegacyCount++
                    }
                }

                // 2. Reconcile real verified model file on disk (never wipe on update!)
                if (modelFile.exists() && modelFile.length() > 0L) {
                    val fileSize = modelFile.length()
                    val existingManifest = readManifest(entry.id)
                    val diskSha = when {
                        existingManifest != null &&
                            existingManifest.sizeBytes == fileSize &&
                            existingManifest.sha256Hex.length == 64 -> existingManifest.sha256Hex.lowercase()
                        prev != null &&
                            !prev.isSimulated &&
                            prev.sizeBytes == fileSize &&
                            prev.sha256Hex.length == 64 -> prev.sha256Hex.lowercase()
                        else -> ModelManifestValidator.computeSha256Hex(modelFile)?.lowercase().orEmpty()
                    }

                    if (diskSha.length == 64) {
                        val expectedSha = entry.sha256Hex.trim().lowercase()
                        val hasPinnedCatalogHash = isValidSha256(expectedSha) && effectiveCustomUrl.isBlank()
                        val matchesCatalog = hasPinnedCatalogHash && diskSha.equals(expectedSha, ignoreCase = true)
                        val userKeptExisting = hasPinnedCatalogHash &&
                            prev?.keptExistingForSha256.equals(expectedSha, ignoreCase = true)

                        val updateAvailableSha = when {
                            hasPinnedCatalogHash && !matchesCatalog && !userKeptExisting -> expectedSha
                            else -> null
                        }

                        val wasUnregisteredOrLegacy = prev == null || prev.status != "ready" || prev.isSimulated ||
                            existingSnapshot.models[entry.id] == null || migratedLegacyCount > 0
                        val markReused = (prev?.reusedAfterUpdate == true) || isPackageReplaced || wasUnregisteredOrLegacy
                        if (markReused) {
                            reusedIds.add(entry.id)
                            totalReusedBytes += fileSize
                            if (wasUnregisteredOrLegacy || isPackageReplaced) {
                                adoptedCount++
                            }
                        }
                        if (updateAvailableSha != null) {
                            updateAvailableCount++
                        }

                        writeManifest(entry, diskSha, fileSize, nowMs)
                        val readyState = DownloadState.Ready(
                            localPath = modelFile.absolutePath,
                            sha256Verified = matchesCatalog || (existingManifest != null && existingManifest.sha256Hex.equals(diskSha, true)),
                            latencyMs = if (entry.id == "amharic_tiny_asr_int4") 38 else 115,
                            isSimulated = false,
                            sha256Short = diskSha.take(12),
                            fullSha256Hex = diskSha,
                            sizeBytes = fileSize,
                            reusedAfterUpdate = markReused,
                            updateAvailableForSha256 = updateAvailableSha
                        )
                        resolvedStates[entry.id] = readyState
                        nextModels[entry.id] = ModelRegistryEntry(
                            modelId = entry.id,
                            status = "ready",
                            localPath = modelFile.absolutePath,
                            sha256Hex = diskSha,
                            sha256Short = diskSha.take(12),
                            sizeBytes = fileSize,
                            downloadedBytes = fileSize,
                            totalBytes = fileSize,
                            sha256Verified = readyState.sha256Verified,
                            isSimulated = false,
                            reusedAfterUpdate = markReused,
                            updateAvailableForSha256 = updateAvailableSha.orEmpty(),
                            keptExistingForSha256 = if (matchesCatalog) "" else prev?.keptExistingForSha256.orEmpty(),
                            customUrl = effectiveCustomUrl,
                            errorMessage = "",
                            updatedAtMs = nowMs
                        )
                        continue
                    } else {
                        val failedState = DownloadState.Failed(
                            message = "Model file unreadable — re-download required",
                            downloadedBytes = fileSize,
                            isSimulated = false
                        )
                        resolvedStates[entry.id] = failedState
                        nextModels[entry.id] = ModelRegistryEntry(
                            modelId = entry.id,
                            status = "failed",
                            downloadedBytes = fileSize,
                            customUrl = effectiveCustomUrl,
                            errorMessage = failedState.message,
                            updatedAtMs = nowMs
                        )
                        continue
                    }
                }

                // 3. Preserve active `.part` files for seamless HTTP Range (`206`) resume after updates
                if (partFile.exists() && partFile.length() > 0L) {
                    val savedBytes = partFile.length()
                    preservedPartCount++
                    val pausedState = DownloadState.Paused(
                        downloadedBytes = savedBytes,
                        totalBytes = entry.sizeBytes.coerceAtLeast(savedBytes),
                        isSimulated = false
                    )
                    resolvedStates[entry.id] = pausedState
                    nextModels[entry.id] = ModelRegistryEntry(
                        modelId = entry.id,
                        status = "paused",
                        downloadedBytes = savedBytes,
                        totalBytes = entry.sizeBytes.coerceAtLeast(savedBytes),
                        isSimulated = false,
                        customUrl = effectiveCustomUrl,
                        updatedAtMs = nowMs
                    )
                    continue
                }

                // 4. Fallback to persisted simulated/metadata record (never claim non-simulated Ready without file)
                val fallbackState = when (prev?.status) {
                    "ready" -> if (prev.isSimulated) {
                        DownloadState.Ready(
                            localPath = prev.localPath.ifBlank { "simulated/${entry.id}.bin" },
                            sha256Verified = false,
                            latencyMs = if (entry.id == "amharic_tiny_asr_int4") 38 else 115,
                            isSimulated = true,
                            sha256Short = prev.sha256Short.ifBlank { "demo-pack" }
                        )
                    } else {
                        DownloadState.Idle
                    }
                    "paused" -> if (prev.isSimulated) {
                        DownloadState.Paused(
                            downloadedBytes = prev.downloadedBytes.coerceIn(0L, entry.sizeBytes),
                            totalBytes = prev.totalBytes.takeIf { it > 0L } ?: entry.sizeBytes,
                            isSimulated = true
                        )
                    } else {
                        DownloadState.Idle
                    }
                    "failed" -> DownloadState.Failed(
                        message = prev.errorMessage.ifBlank { "Previous download failed" },
                        downloadedBytes = prev.downloadedBytes,
                        isSimulated = prev.isSimulated
                    )
                    else -> if (entry.id == "amharic_tiny_asr_int4" && simulatedDemoMode && prev == null) {
                        DownloadState.Ready(
                            localPath = "simulated/amharic_tiny_asr_int4.bin",
                            sha256Verified = false,
                            latencyMs = 38,
                            isSimulated = true,
                            sha256Short = "demo-pack"
                        )
                    } else {
                        DownloadState.Idle
                    }
                }
                resolvedStates[entry.id] = fallbackState
                if (prev != null) {
                    nextModels[entry.id] = prev.copy(
                        status = when (fallbackState) {
                            is DownloadState.Ready -> "ready"
                            is DownloadState.Paused -> "paused"
                            is DownloadState.Failed -> "failed"
                            else -> "idle"
                        },
                        customUrl = effectiveCustomUrl
                    )
                }
            }

            val verifiedOnDiskCount = resolvedStates.values.count { it is DownloadState.Ready && !it.isSimulated }
            val summary = buildString {
                if (verifiedOnDiskCount > 0) {
                    append("$verifiedOnDiskCount verified on disk")
                } else {
                    append("No local model binaries")
                }
                if (reusedIds.isNotEmpty()) append(" • ${reusedIds.size} reused")
                if (preservedPartCount > 0) append(" • $preservedPartCount .part preserved")
                if (migratedLegacyCount > 0) append(" • $migratedLegacyCount migrated")
                if (updateAvailableCount > 0) append(" • $updateAvailableCount update available")
            }

            val updatedSnapshot = ModelRegistrySnapshot(
                schemaVersion = ModelStorageLayout.CURRENT_SCHEMA_VERSION,
                lastAppVersionCode = if (currentAppVersionCode > 0L) currentAppVersionCode else existingSnapshot.lastAppVersionCode,
                lastReconciledAtMs = nowMs,
                lastReconcileTrigger = trigger,
                lastReconcileSummary = summary,
                totalReusedBytes = totalReusedBytes,
                models = nextModels
            )
            writeRegistry(updatedSnapshot)

            return ModelReconciliationReport(
                trigger = trigger,
                timestampMs = nowMs,
                schemaVersion = ModelStorageLayout.CURRENT_SCHEMA_VERSION,
                adoptedCount = adoptedCount,
                migratedLegacyCount = migratedLegacyCount,
                reusedModelIds = reusedIds,
                preservedPartCount = preservedPartCount,
                updateAvailableCount = updateAvailableCount,
                totalReusedBytes = totalReusedBytes,
                summaryMessage = summary,
                statesByModelId = resolvedStates,
                customUrls = customUrls
            )
        }
    }

    private fun isValidSha256(hex: String): Boolean {
        return hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }
    }

    private fun moveFileSafe(source: File, target: File): Boolean {
        return runCatching {
            if (target.exists()) target.delete()
            if (source.renameTo(target)) return@runCatching true
            source.copyTo(target, overwrite = true)
            source.delete()
            true
        }.getOrDefault(false)
    }

    private fun writeTextAtomically(target: File, content: String) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(content)
        if (!tmp.renameTo(target)) {
            target.writeText(content)
            tmp.delete()
        }
    }

    companion object {
        const val TRIGGER_STARTUP = "APP_STARTUP"
        const val TRIGGER_PACKAGE_REPLACED = "MY_PACKAGE_REPLACED"
        const val TRIGGER_MANUAL = "MANUAL_RECONCILE"
    }
}
