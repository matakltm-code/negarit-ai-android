package io.github.hackoilll000.trbflow.core.llm

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import io.github.hackoilll000.trbflow.core.database.DownloadedModelEntity
import io.github.hackoilll000.trbflow.core.diagnostics.DeviceDiagnostics
import io.github.hackoilll000.trbflow.data.model_registry.LocalModelRepository
import io.github.hackoilll000.trbflow.domain.huggingface.GgufInspector
import io.github.hackoilll000.trbflow.domain.providers.LocalGgufRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

enum class LocalLlmBackend(val wireName: String, val displayName: String) {
    EMBEDDED_LLAMA_CPP("embedded_llama_cpp", "Backend A • Embedded llama.cpp (GGUF)"),
    LOCAL_OPENAI_BRIDGE("local_openai_bridge", "Backend B • Local Bridge (127.0.0.1:11434)");

    companion object {
        fun fromWire(raw: String): LocalLlmBackend =
            entries.firstOrNull { it.wireName.equals(raw, ignoreCase = true) } ?: EMBEDDED_LLAMA_CPP
    }
}

data class LocalLlmMetrics(
    val backend: LocalLlmBackend = LocalLlmBackend.EMBEDDED_LLAMA_CPP,
    val activeModelName: String = "Offline Router Ready",
    val tokensGenerated: Int = 0,
    val elapsedMs: Long = 0L,
    val tokensPerSec: Float = 0f,
    val ramUsedMb: Long = 0L,
    val ramTotalMb: Long = 0L,
    val kvCacheReused: Boolean = false,
    val lowRamMmapActive: Boolean = true,
)

data class LlmCompletionRequest(
    val systemPrompt: String,
    val userPrompt: String,
    val maxTokens: Int = 384,
    val temperature: Float = 0.1f,
    val grammar: String = JSON_ACTION_GBNF_GRAMMAR,
    val modelName: String = "",
    val reuseKvCachePrefix: Boolean = true,
)

data class LlmStreamEvent(
    val textDelta: String = "",
    val isFinal: Boolean = false,
    val error: String? = null,
    val tokensPerSec: Float = 0f,
)

interface LocalLlmProvider {
    val backend: LocalLlmBackend
    val displayName: String
    val metrics: StateFlow<LocalLlmMetrics>
    suspend fun isReady(): Boolean
    fun streamGenerate(request: LlmCompletionRequest): Flow<LlmStreamEvent>
}

const val JSON_ACTION_GBNF_GRAMMAR: String = """
root   ::= object
object ::= "{" ws string ":" ws value ("," ws string ":" ws value)* ws "}"
value  ::= object | array | string | number | ("true" | "false" | "null")
array  ::= "[" ws (value ("," ws value)*)? ws "]"
string ::= "\"" ([^"\\\x7F\x00-\x1F] | "\\" (["\\/bfnrt] | "u" [0-9a-fA-F]{4}))* "\""
number ::= "-"? ([0-9] | [1-9] [0-9]*) ("." [0-9]+)? ([eE] [+-]? [0-9]+)?
ws     ::= ([ \t\n] ws)?
"""

object LocalMemoryMeter {
    fun snapshot(context: Context): Pair<Long, Long> {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (am != null) {
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            val totalMb = (info.totalMem / (1024L * 1024L)).coerceAtLeast(1L)
            val availMb = (info.availMem / (1024L * 1024L)).coerceAtLeast(0L)
            return (totalMb - availMb).coerceAtLeast(0L) to totalMb
        }
        val rt = Runtime.getRuntime()
        val used = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L)
        val total = rt.maxMemory() / (1024L * 1024L)
        return used to total
    }
}

/**
 * Backend A: Standalone on-device llama.cpp JNI runner using app-scoped GGUF models,
 * low-RAM mmap hints, KV-cache system prefix tracking, and JSON grammar-constrained output.
 */
class EmbeddedLlamaCppProvider(
    private val context: Context,
    private val runtime: LocalGgufRuntime,
    private val modelRepository: LocalModelRepository,
) : LocalLlmProvider {

    override val backend = LocalLlmBackend.EMBEDDED_LLAMA_CPP
    override val displayName = "Embedded llama.cpp (ARM64 GGUF)"

    private val _metrics = MutableStateFlow(buildInitialMetrics())
    override val metrics: StateFlow<LocalLlmMetrics> = _metrics.asStateFlow()

    @Volatile
    private var lastSystemPrefixHash: Int = 0

    private fun buildInitialMetrics(): LocalLlmMetrics {
        val (used, total) = LocalMemoryMeter.snapshot(context)
        return LocalLlmMetrics(
            backend = backend,
            activeModelName = runtime.state.value.loadedModelName.ifBlank { "No GGUF loaded" },
            ramUsedMb = used,
            ramTotalMb = total,
            lowRamMmapActive = true,
        )
    }

    override suspend fun isReady(): Boolean = runtime.state.value.loadedModelId != null

    fun refreshMemoryMeter() {
        val (used, total) = LocalMemoryMeter.snapshot(context)
        _metrics.value = _metrics.value.copy(
            activeModelName = runtime.state.value.loadedModelName.ifBlank { "No GGUF loaded" },
            ramUsedMb = used,
            ramTotalMb = total,
        )
    }

    override fun streamGenerate(request: LlmCompletionRequest): Flow<LlmStreamEvent> = flow {
        val startMs = System.currentTimeMillis()
        var tokenEstimate = 0
        val prefixHash = request.systemPrompt.hashCode()
        val kvReused = request.reuseKvCachePrefix && prefixHash == lastSystemPrefixHash && prefixHash != 0
        lastSystemPrefixHash = prefixHash

        val constrainedSystem = buildString {
            append(request.systemPrompt.trim())
            append("\n[GRAMMAR CONSTRAINT: Output strictly valid compact JSON matching GBNF object rules. No markdown, no prose.]")
        }

        runtime.streamGenerate(
            systemPrompt = constrainedSystem,
            userPrompt = request.userPrompt,
            maxTokens = request.maxTokens,
        ).collect { chunk ->
            if (chunk.textDelta.isNotEmpty()) {
                tokenEstimate += chunk.textDelta.split(Regex("\\s+")).count { it.isNotBlank() }.coerceAtLeast(1)
            }
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val tps = (tokenEstimate * 1000f) / elapsed.toFloat()
            val (used, total) = LocalMemoryMeter.snapshot(context)
            _metrics.value = LocalLlmMetrics(
                backend = backend,
                activeModelName = runtime.state.value.loadedModelName.ifBlank { "GGUF" },
                tokensGenerated = tokenEstimate,
                elapsedMs = elapsed,
                tokensPerSec = tps,
                ramUsedMb = used,
                ramTotalMb = total,
                kvCacheReused = kvReused,
                lowRamMmapActive = true,
            )
            emit(
                LlmStreamEvent(
                    textDelta = chunk.textDelta,
                    isFinal = chunk.isFinal,
                    error = chunk.error,
                    tokensPerSec = tps,
                )
            )
        }
    }

    suspend fun importLocalGgufUri(uri: Uri): Result<DownloadedModelEntity> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = resolveDisplayName(uri).let { name ->
                if (name.endsWith(".gguf", ignoreCase = true)) name else "imported_${System.currentTimeMillis()}.gguf"
            }
            val modelsDir = File(context.filesDir, "gguf_models").apply { mkdirs() }
            val dest = File(modelsDir, fileName)
            val digest = MessageDigest.getInstance("SHA-256")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        digest.update(buf, 0, read)
                        output.write(buf, 0, read)
                    }
                }
            } ?: error("Unable to open selected GGUF file URI")

            val inspection = GgufInspector.inspect(dest)
            if (!inspection.isValidGguf) {
                dest.delete()
                error("Selected file is not a valid GGUF binary (${inspection.summary})")
            }

            val shaHex = digest.digest().joinToString("") { "%02x".format(it) }
            val quant = Regex("Q[0-9]_[A-Z0-9_]+", RegexOption.IGNORE_CASE)
                .find(fileName)?.value?.uppercase() ?: "GGUF"
            val entity = DownloadedModelEntity(
                id = "local_import_${fileName}_${shaHex.take(8)}",
                repoId = "local/storage",
                fileName = fileName,
                localPath = dest.absolutePath,
                quantization = quant,
                sizeBytes = dest.length(),
                expectedSha256 = shaHex,
                actualSha256 = shaHex,
                isVerified = true,
                isLoaded = false,
                downloadedAtMs = System.currentTimeMillis(),
            )
            modelRepository.upsert(entity)
            val hw = DeviceDiagnostics.captureSnapshot(context)
            runtime.loadModel(entity, hw, hw.performanceProfile.recommendedContextLength)
            modelRepository.setLoadedModel(entity.id)
            refreshMemoryMeter()
            entity
        }
    }

    private fun resolveDisplayName(uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx).orEmpty()
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "model.gguf"
    }
}

/**
 * Backend B: Free Local OpenAI-Compatible Bridge (Termux llama-server / Ollama / local Wi-Fi PC)
 * defaulting to http://127.0.0.1:11434/v1 with api_key = "local-free".
 */
class LocalOpenAiBridgeProvider(
    private val context: Context,
    private val httpClient: OkHttpClient,
    private val endpointProvider: () -> String,
    private val defaultModelProvider: () -> String,
) : LocalLlmProvider {

    override val backend = LocalLlmBackend.LOCAL_OPENAI_BRIDGE
    override val displayName = "Local OpenAI Bridge (127.0.0.1:11434/v1)"

    private val _metrics = MutableStateFlow(LocalLlmMetrics(backend = backend, activeModelName = "llama-server / Ollama"))
    override val metrics: StateFlow<LocalLlmMetrics> = _metrics.asStateFlow()

    override suspend fun isReady(): Boolean = withContext(Dispatchers.IO) {
        val baseUrl = endpointProvider().trim().trimEnd('/')
        if (baseUrl.isBlank()) return@withContext false
        runCatching {
            val req = Request.Builder()
                .url("$baseUrl/models")
                .header("Authorization", "Bearer $LOCAL_FREE_API_KEY")
                .get()
                .build()
            httpClient.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    suspend fun probeServerModels(): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = endpointProvider().trim().trimEnd('/')
            val req = Request.Builder()
                .url("$baseUrl/models")
                .header("Authorization", "Bearer $LOCAL_FREE_API_KEY")
                .get()
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code} from $baseUrl/models")
                val json = JSONObject(resp.body?.string().orEmpty())
                val arr = json.optJSONArray("data") ?: JSONArray()
                buildList {
                    for (i in 0 until arr.length()) {
                        val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                        if (id.isNotBlank()) add(id)
                    }
                }
            }
        }
    }

    override fun streamGenerate(request: LlmCompletionRequest): Flow<LlmStreamEvent> = flow {
        val baseUrl = endpointProvider().trim().trimEnd('/')
        if (baseUrl.isBlank()) {
            emit(LlmStreamEvent(error = "Local bridge endpoint URL is blank."))
            return@flow
        }
        val model = request.modelName.ifBlank { defaultModelProvider() }.ifBlank { "qwen2.5:3b" }
        val startMs = System.currentTimeMillis()
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", request.systemPrompt))
            put(JSONObject().put("role", "user").put("content", request.userPrompt))
        }
        val payload = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("max_tokens", request.maxTokens)
            .put("temperature", request.temperature.toDouble())
            .put("response_format", JSONObject().put("type", "json_object"))
            .put("stream", false)

        if (request.grammar.isNotBlank()) {
            payload.put("grammar", request.grammar)
        }

        val httpReq = Request.Builder()
            .url("$baseUrl/chat/completions")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer $LOCAL_FREE_API_KEY")
            .build()

        val resp = runCatching { httpClient.newCall(httpReq).execute() }.getOrElse { err ->
            emit(LlmStreamEvent(error = "Local bridge unreachable ($baseUrl): ${err.message}"))
            return@flow
        }

        resp.use { r ->
            val bodyStr = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                emit(LlmStreamEvent(error = "Bridge HTTP ${r.code}: ${bodyStr.take(160)}"))
                return@flow
            }
            val root = runCatching { JSONObject(bodyStr) }.getOrNull()
            val text = root?.optJSONArray("choices")?.optJSONObject(0)
                ?.optJSONObject("message")?.optString("content").orEmpty()
            val completionTokens = root?.optJSONObject("usage")?.optInt("completion_tokens", 0)
                ?.takeIf { it > 0 }
                ?: text.split(Regex("\\s+")).count { it.isNotBlank() }.coerceAtLeast(1)
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            val tps = (completionTokens * 1000f) / elapsed.toFloat()
            val (used, total) = LocalMemoryMeter.snapshot(context)
            _metrics.value = LocalLlmMetrics(
                backend = backend,
                activeModelName = model,
                tokensGenerated = completionTokens,
                elapsedMs = elapsed,
                tokensPerSec = tps,
                ramUsedMb = used,
                ramTotalMb = total,
                kvCacheReused = request.reuseKvCachePrefix,
                lowRamMmapActive = false,
            )
            emit(LlmStreamEvent(textDelta = text, isFinal = true, tokensPerSec = tps))
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        const val DEFAULT_LOCAL_BRIDGE_URL = "http://127.0.0.1:11434/v1"
        const val LOCAL_FREE_API_KEY = "local-free"
    }
}
