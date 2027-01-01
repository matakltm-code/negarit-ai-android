package io.github.hackoilll000.trbflow.domain.providers

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import io.github.hackoilll000.trbflow.core.database.DownloadedModelEntity
import io.github.hackoilll000.trbflow.core.diagnostics.DeviceHardwareSnapshot
import io.github.hackoilll000.trbflow.core.logging.SanitizedLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.nehuatl.llamacpp.LlamaHelper
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

data class LocalRuntimeState(
    val loadedModelId: String? = null,
    val loadedModelName: String = "",
    val statusMessage: String = "No local GGUF model loaded yet (built-in offline command router ready).",
    val isLoading: Boolean = false,
    val contextLength: Int = 2048,
    val nativeFallbackActive: Boolean = false,
    val lastDiagnostic: String = "",
)

internal interface LlamaNativeBridge {
    val events: Flow<LlamaHelper.LLMEvent>
    fun load(path: String, contextLength: Int, loaded: () -> Unit, failed: (String) -> Unit)
    fun predict(prompt: String)
    fun stopPrediction()
    fun abort()
    fun release()
}

private class RealLlamaNativeBridge(
    context: Context,
    scope: CoroutineScope,
    private val llmEvents: MutableSharedFlow<LlamaHelper.LLMEvent>,
) : LlamaNativeBridge {
    private val helper = LlamaHelper(context.applicationContext.contentResolver, scope, llmEvents)
    override val events: Flow<LlamaHelper.LLMEvent> = llmEvents

    override fun load(path: String, contextLength: Int, loaded: () -> Unit, failed: (String) -> Unit) {
        helper.load(path = path, contextLength = contextLength, loaded = { _ -> loaded() }, failed = failed)
    }

    override fun predict(prompt: String) {
        helper.predict(prompt = prompt)
    }

    override fun stopPrediction() {
        helper.stopPrediction()
    }

    override fun abort() {
        helper.abort()
    }

    override fun release() {
        helper.release()
    }
}

class LocalGgufRuntime internal constructor(
    private val context: Context,
    private val bridgeFactory: (CoroutineScope, MutableSharedFlow<LlamaHelper.LLMEvent>) -> LlamaNativeBridge,
) {
    constructor(context: Context) : this(
        context = context,
        bridgeFactory = { scope, events -> RealLlamaNativeBridge(context, scope, events) },
    )

    private val _state = MutableStateFlow(LocalRuntimeState())
    val state: StateFlow<LocalRuntimeState> = _state.asStateFlow()

    private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val llmEvents = MutableSharedFlow<LlamaHelper.LLMEvent>(extraBufferCapacity = 256)

    @Volatile
    private var initError: String? = null

    private val helperOrNull: LlamaNativeBridge? by lazy {
        try {
            bridgeFactory(runtimeScope, llmEvents)
        } catch (t: Throwable) {
            val diag = "${t.javaClass.simpleName}: ${t.message ?: "Native llama JNI unavailable on this ABI"}"
            initError = diag
            SanitizedLogger.e("LocalGGUF", "Native llama runtime init failed safely ($diag)", t)
            _state.value = LocalRuntimeState(
                statusMessage = "Native GGUF engine unavailable ($diag). Built-in offline command router active.",
                nativeFallbackActive = true,
                lastDiagnostic = diag,
            )
            null
        }
    }

    private val mutex = Mutex()

    @Volatile
    private var modelLoaded = false

    suspend fun loadModel(
        entity: DownloadedModelEntity,
        hardware: DeviceHardwareSnapshot,
        requestedCtx: Int,
    ): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val helper = helperOrNull
            if (helper == null) {
                val diag = initError ?: "Native llama runtime unsupported on this CPU ABI (${hardware.abi})."
                _state.value = LocalRuntimeState(
                    statusMessage = "Fallback mode active ($diag). Built-in offline command router ready.",
                    nativeFallbackActive = true,
                    lastDiagnostic = diag,
                )
                return@withLock Result.failure(IllegalStateException(diag))
            }

            val file = File(entity.localPath)
            if (!file.exists() || !file.canRead() || file.length() <= 0L || !hasGgufMagic(file)) {
                val msg = "Missing, unreadable, or invalid GGUF file: ${entity.fileName}"
                _state.value = _state.value.copy(
                    isLoading = false,
                    statusMessage = msg,
                    lastDiagnostic = msg,
                )
                return@withLock Result.failure(IllegalStateException(msg))
            }

            val profile = hardware.performanceProfile
            val fileSizeMb = (file.length() / (1024L * 1024L)).coerceAtLeast(1L)
            val liveAvailRamMb = queryLiveAvailableRamMb(hardware.availableRamMb)

            if (hardware.is32BitOnly || profile.is32BitOnly) {
                if (fileSizeMb > profile.recommendedMaxModelMb) {
                    val msg = "32-bit safety block: ${entity.fileName} ($fileSizeMb MB) exceeds ${profile.recommendedMaxModelMb} MB armeabi-v7a limit. Built-in offline router remains active."
                    _state.value = LocalRuntimeState(
                        statusMessage = msg,
                        nativeFallbackActive = true,
                        lastDiagnostic = msg,
                    )
                    return@withLock Result.failure(IllegalStateException(msg))
                }
                val requiredMb = (fileSizeMb * 1.25).toLong() + 180L
                if (liveAvailRamMb > 0L && liveAvailRamMb < requiredMb) {
                    val msg = "Low RAM on 32-bit device (${liveAvailRamMb} MB free < ${requiredMb} MB needed for ${entity.fileName}). Close background apps or use the built-in offline router."
                    _state.value = LocalRuntimeState(
                        statusMessage = msg,
                        nativeFallbackActive = true,
                        lastDiagnostic = msg,
                    )
                    return@withLock Result.failure(IllegalStateException(msg))
                }
            } else if (liveAvailRamMb in 1L..220L) {
                val msg = "Critically low free RAM (${liveAvailRamMb} MB). Skipping native GGUF mmap to avoid OS kill; offline router active."
                _state.value = LocalRuntimeState(
                    statusMessage = msg,
                    nativeFallbackActive = true,
                    lastDiagnostic = msg,
                )
                return@withLock Result.failure(IllegalStateException(msg))
            }

            val maxCtx = if (profile.is32BitOnly) {
                profile.recommendedContextLength.coerceIn(512, 1024)
            } else {
                profile.recommendedContextLength.coerceAtLeast(512)
            }
            val safeCtx = requestedCtx.coerceIn(512, maxCtx)
            val modeTag = buildString {
                append(profile.tier.displayName)
                if (profile.is32BitOnly) append(" • 32-bit")
                if (profile.isMediaTekChipset) append(" • MediaTek CPU-safe n_gpu_layers=${profile.recommendedGpuLayers}")
            }

            _state.value = _state.value.copy(
                isLoading = true,
                statusMessage = "Loading ${entity.fileName} ($modeTag, ctx=$safeCtx, threads=${profile.recommendedThreads})…",
            )

            try {
                helper.release()
            } catch (_: Throwable) {
            }
            modelLoaded = false

            // LlamaHelper.load parses path via ContentResolver (requires file:// URI scheme for local files)
            val modelUri = buildModelUriString(file)
            val loadErr: String? = withTimeoutOrNull(45_000L) {
                suspendCoroutine { cont ->
                    val resumed = AtomicBoolean(false)
                    try {
                        helper.load(
                            path = modelUri,
                            contextLength = safeCtx,
                            loaded = {
                                if (resumed.compareAndSet(false, true)) {
                                    cont.resume(null)
                                }
                            },
                            failed = { errMsg ->
                                if (resumed.compareAndSet(false, true)) {
                                    cont.resume(errMsg.ifBlank { "GGUF initialization failed" })
                                }
                            },
                        )
                    } catch (t: Throwable) {
                        val diag = "${t.javaClass.simpleName}: ${t.message ?: "Native GGUF load error"}"
                        SanitizedLogger.e("LocalGGUF", "Caught Throwable during LlamaHelper.load ($diag)", t)
                        if (resumed.compareAndSet(false, true)) {
                            cont.resume(diag)
                        }
                    }
                }
            } ?: run {
                try {
                    helper.abort()
                } catch (_: Throwable) {
                }
                "Timed out while loading ${entity.fileName}"
            }

            if (loadErr != null) {
                _state.value = LocalRuntimeState(
                    statusMessage = "GGUF load skipped ($loadErr). Built-in offline router remains active.",
                    isLoading = false,
                    nativeFallbackActive = true,
                    lastDiagnostic = loadErr,
                )
                return@withLock Result.failure(IllegalStateException(loadErr))
            }

            modelLoaded = true
            val msg = "Loaded ${entity.fileName} (ctx=$safeCtx, batch=${profile.recommendedBatchSize}, threads=${profile.recommendedThreads}, gpu=${profile.recommendedGpuLayers})"
            _state.value = LocalRuntimeState(
                loadedModelId = entity.id,
                loadedModelName = entity.fileName,
                statusMessage = msg,
                isLoading = false,
                contextLength = safeCtx,
                nativeFallbackActive = false,
                lastDiagnostic = modeTag,
            )
            SanitizedLogger.i("LocalGGUF", msg)
            Result.success(msg)
        }
    }

    fun unload() {
        try {
            helperOrNull?.release()
        } catch (t: Throwable) {
            SanitizedLogger.e("LocalGGUF", "Ignored error during GGUF unload", t)
        }
        modelLoaded = false
        _state.value = LocalRuntimeState()
    }

    fun streamGenerate(systemPrompt: String, userPrompt: String, maxTokens: Int = 384): Flow<AgentChunk> = channelFlow {
        val helper = helperOrNull
        if (helper == null || !modelLoaded || _state.value.loadedModelId == null) {
            val diag = initError ?: "No local GGUF model loaded yet."
            send(AgentChunk(error = diag))
            return@channelFlow
        }
        mutex.withLock {
            val sb = StringBuilder()
            val collectorJob = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    helper.events.collect { ev ->
                        when (ev) {
                            is LlamaHelper.LLMEvent.Ongoing -> {
                                sb.append(ev.word)
                                trySend(AgentChunk(textDelta = ev.word))
                                if (sb.length >= maxTokens * 6) {
                                    try {
                                        helper.stopPrediction()
                                    } catch (_: Throwable) {
                                    }
                                }
                            }
                            is LlamaHelper.LLMEvent.Done -> {
                                trySend(AgentChunk(isFinal = true))
                                close()
                                cancel(CancellationException("GGUF generation completed"))
                            }
                            is LlamaHelper.LLMEvent.Error -> {
                                trySend(AgentChunk(error = ev.message))
                                close()
                                cancel(CancellationException("GGUF generation errored"))
                            }
                            else -> Unit
                        }
                    }
                } catch (_: CancellationException) {
                    // Normal immediate termination upon Done/Error
                } catch (t: Throwable) {
                    val diag = "${t.javaClass.simpleName}: ${t.message ?: "Stream error"}"
                    SanitizedLogger.e("LocalGGUF", "Native stream collector failed ($diag)", t)
                    trySend(AgentChunk(error = diag))
                    close()
                }
            }

            try {
                val fullPrompt = "<|im_start|>system\n$systemPrompt<|im_end|>\n<|im_start|>user\n$userPrompt<|im_end|>\n<|im_start|>assistant\n"
                try {
                    helper.predict(prompt = fullPrompt)
                } catch (t: Throwable) {
                    val diag = "${t.javaClass.simpleName}: ${t.message ?: "Local native inference failed"}"
                    SanitizedLogger.e("LocalGGUF", "Caught Throwable during predict ($diag)", t)
                    modelLoaded = false
                    _state.value = LocalRuntimeState(
                        statusMessage = "Native GGUF fell back ($diag). Offline command router active.",
                        nativeFallbackActive = true,
                        lastDiagnostic = diag,
                    )
                    trySend(AgentChunk(error = diag))
                    collectorJob.cancel()
                    close()
                    return@withLock
                }

                val finished = withTimeoutOrNull(45_000L) {
                    collectorJob.join()
                    true
                } ?: false
                if (!finished) {
                    try {
                        helper.stopPrediction()
                    } catch (_: Throwable) {
                    }
                    collectorJob.cancel()
                    trySend(AgentChunk(isFinal = true))
                    close()
                }
            } finally {
                collectorJob.cancel()
            }
        }
    }.flowOn(Dispatchers.IO)

    private fun queryLiveAvailableRamMb(fallbackMb: Long): Long {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val memInfo = ActivityManager.MemoryInfo()
                am.getMemoryInfo(memInfo)
                (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(0L)
            } else {
                fallbackMb
            }
        } catch (_: Throwable) {
            fallbackMb
        }
    }

    companion object {
        fun buildModelUriString(file: File): String = Uri.fromFile(file).toString()

        fun hasGgufMagic(file: File): Boolean = runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val buf = ByteArray(4)
                raf.readFully(buf)
                String(buf, Charsets.US_ASCII) == "GGUF"
            }
        }.getOrDefault(false)
    }
}
