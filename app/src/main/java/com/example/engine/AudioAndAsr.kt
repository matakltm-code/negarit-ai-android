package com.example.engine

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.log10
import kotlin.math.sqrt

data class AsrPartialResult(
    val text: String,
    val isFinal: Boolean,
    val confidence: Float,
    val latencyMs: Int,
    val isSimulated: Boolean = true,
    val source: SttSource = if (isSimulated) SttSource.SIMULATED else SttSource.NATIVE_TINY_ASR,
    val errorMessage: String? = null
)

/**
 * SpeechEngine contract for Android Studio handoff (`sherpa-onnx` / `tinyasr` 16 KB-aligned `.so` bindings).
 */
interface SpeechEngine {
    val modelName: String
    val isNativeLoaded: Boolean
    val loadedModelPath: String?
    fun transcribeStream(pcmFlow: Flow<ShortArray>?, sampleIndex: Int): Flow<AsrPartialResult>
    suspend fun runSelfTest(): AsrPartialResult
    fun release() {}
}

/**
 * Backwards-compatible alias for existing callers.
 */
interface AsrEngine : SpeechEngine

class SimulatedTinyAsrEngine : AsrEngine {
    override val modelName: String = "TinyASR INT4 (Simulated)"
    override val isNativeLoaded: Boolean = false
    override val loadedModelPath: String? = null

    private val demoPhrases = listOf(
        "ለአበበ ደውል",
        "መልዕክት ለኤልሳ ላክ፡ ሰላም ነው",
        "ማንቂያ ሰዓት 12፡30 አድርግ",
        "ፍላሽ አብራ",
        "ቴሌብር ክፈት",
        "ማስታወሻ ያዝ፡ ስብሰባ አለኝ"
    )

    override fun transcribeStream(pcmFlow: Flow<ShortArray>?, sampleIndex: Int): Flow<AsrPartialResult> = flow {
        val target = demoPhrases[sampleIndex % demoPhrases.size]
        val words = target.split(" ")
        val partialBuilder = StringBuilder()
        for (i in words.indices) {
            if (partialBuilder.isNotEmpty()) partialBuilder.append(" ")
            partialBuilder.append(words[i])
            emit(
                AsrPartialResult(
                    text = "${partialBuilder}...",
                    isFinal = false,
                    confidence = 0.72f + (i * 0.08f).coerceAtMost(0.24f),
                    latencyMs = 28 + i * 6,
                    isSimulated = true
                )
            )
            delay(320)
        }
        emit(
            AsrPartialResult(
                text = target,
                isFinal = true,
                confidence = 0.991f,
                latencyMs = 38,
                isSimulated = true
            )
        )
    }

    override suspend fun runSelfTest(): AsrPartialResult {
        delay(450)
        return AsrPartialResult(
            text = "ሰላም",
            isFinal = true,
            confidence = 0.991f,
            latencyMs = 38,
            isSimulated = true
        )
    }
}

/**
 * Simple RMS-dB energy gate with a short hangover window so trailing Amharic syllables
 * are not clipped right after speech drops below [thresholdDb].
 */
class VadEnergyGate(
    private val thresholdDb: Int,
    private val hangoverMs: Long = 300L
) {
    private var lastVoiceTimestampMs: Long = Long.MIN_VALUE

    fun shouldPass(rmsDb: Float, timestampMs: Long): Boolean {
        if (rmsDb >= thresholdDb.toFloat()) {
            lastVoiceTimestampMs = timestampMs
            return true
        }
        return lastVoiceTimestampMs != Long.MIN_VALUE &&
            (timestampMs - lastVoiceTimestampMs) in 0L..hangoverMs
    }

    fun reset() {
        lastVoiceTimestampMs = Long.MIN_VALUE
    }
}

/**
 * Bounded ring buffer for 16 kHz mono 16-bit PCM frames to guarantee O(1) memory footprint.
 */
class PcmRingBuffer(private val capacitySamples: Int = 16_000 * 5) {
    private val buffer = ShortArray(capacitySamples)
    private var writeIndex = 0
    private var filled = 0

    @Synchronized
    fun write(samples: ShortArray, count: Int) {
        val n = count.coerceIn(0, samples.size)
        for (i in 0 until n) {
            buffer[writeIndex] = samples[i]
            writeIndex = (writeIndex + 1) % capacitySamples
            if (filled < capacitySamples) filled++
        }
    }

    @Synchronized
    fun snapshot(): ShortArray {
        val out = ShortArray(filled)
        val start = if (filled < capacitySamples) 0 else writeIndex
        for (i in 0 until filled) {
            out[i] = buffer[(start + i) % capacitySamples]
        }
        return out
    }

    @Synchronized
    fun clear() {
        writeIndex = 0
        filled = 0
    }
}

/**
 * Production 16kHz mono 16-bit PCM AudioRecord controller with:
 * - Bounded 5-second ring buffer
 * - Mutex-guarded start / stop / release lifecycle
 * - Live RMS dB metering, VAD energy gating (`vadSensitivityDb`), and `Flow<ShortArray>` frame emission
 * - Clean fallback when microphone permission or hardware HAL is absent
 */
class PcmAudioRecorder(
    private val context: Context,
    private val sampleRate: Int = 16_000,
    maxBufferedSeconds: Int = 5
) {
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT
    private val mutex = Mutex()
    private val ringBuffer = PcmRingBuffer(sampleRate * maxBufferedSeconds)

    private val _currentDb = MutableStateFlow(-60f)
    val currentDb: StateFlow<Float> = _currentDb.asStateFlow()

    private val _isLiveAudio = MutableStateFlow(false)
    val isLiveAudio: StateFlow<Boolean> = _isLiveAudio.asStateFlow()

    private val _isVadOpen = MutableStateFlow(false)
    val isVadOpen: StateFlow<Boolean> = _isVadOpen.asStateFlow()

    @Volatile
    private var activeRecord: AudioRecord? = null

    @Volatile
    private var stopRequested = false

    fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Streams live 50 ms PCM frames (`ShortArray` copies) gated by [vadThresholdDb].
     * Always updates [currentDb] and [isVadOpen] so the Voice Hub orb reacts smoothly in real time.
     */
    fun pcmFrameFlow(
        durationMs: Long = 6_000L,
        vadThresholdDb: Int = -32
    ): Flow<ShortArray> = flow {
        if (!hasMicPermission()) {
            _isLiveAudio.value = false
            _isVadOpen.value = false
            return@flow
        }

        val record = createAndLockRecord() ?: return@flow
        val frameSize = (sampleRate / 20).coerceAtLeast(320) // 50ms chunks
        val frame = ShortArray(frameSize)
        val vadGate = VadEnergyGate(thresholdDb = vadThresholdDb)
        val startedAt = System.currentTimeMillis()
        try {
            record.startRecording()
            _isLiveAudio.value = true
            while (coroutineContext.isActive && !stopRequested && System.currentTimeMillis() - startedAt < durationMs) {
                val read = record.read(frame, 0, frame.size)
                if (read > 0) {
                    val now = System.currentTimeMillis()
                    val db = computeRmsDb(frame, read)
                    _currentDb.value = db
                    ringBuffer.write(frame, read)
                    val open = vadGate.shouldPass(db, now)
                    _isVadOpen.value = open
                    if (open) {
                        emit(frame.copyOf(read))
                    }
                }
            }
        } catch (_: Exception) {
            // Detached/headless mic HAL: flow terminates cleanly.
        } finally {
            mutex.withLock {
                if (activeRecord === record) {
                    releaseLocked()
                }
                _isLiveAudio.value = false
                _isVadOpen.value = false
                _currentDb.value = -60f
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun capturePcmBurst(durationMs: Long = 1_400L): ShortArray = withContext(Dispatchers.IO) {
        if (!hasMicPermission()) {
            _isLiveAudio.value = false
            _isVadOpen.value = false
            return@withContext ShortArray(0)
        }

        val record = createAndLockRecord() ?: return@withContext ShortArray(0)
        val frameSize = (sampleRate / 20).coerceAtLeast(320) // 50ms chunks
        val frame = ShortArray(frameSize)
        val startedAt = System.currentTimeMillis()
        try {
            record.startRecording()
            _isLiveAudio.value = true
            while (coroutineContext.isActive && !stopRequested && System.currentTimeMillis() - startedAt < durationMs) {
                val read = record.read(frame, 0, frame.size)
                if (read > 0) {
                    ringBuffer.write(frame, read)
                    _currentDb.value = computeRmsDb(frame, read)
                }
            }
        } catch (_: Exception) {
            // Detached/headless mic HAL: caller receives empty array and labels capture as Simulated.
        } finally {
            mutex.withLock {
                if (activeRecord === record) {
                    releaseLocked()
                }
                _isLiveAudio.value = false
                _isVadOpen.value = false
                _currentDb.value = -60f
            }
        }
        ringBuffer.snapshot()
    }

    private suspend fun createAndLockRecord(): AudioRecord? = mutex.withLock {
        stopRequested = false
        releaseLocked()
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
            .takeIf { it > 0 } ?: 3200
        val bufferSize = maxOf(minBuf * 2, sampleRate / 2)
        val created = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                channelConfig,
                audioFormat,
                bufferSize
            )
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        if (created == null || created.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { created?.release() }
            _isLiveAudio.value = false
            _isVadOpen.value = false
            return@withLock null
        }
        ringBuffer.clear()
        activeRecord = created
        created
    }

    suspend fun stopAsync() {
        stopRequested = true
        mutex.withLock {
            releaseLocked()
            _isLiveAudio.value = false
            _isVadOpen.value = false
            _currentDb.value = -60f
        }
    }

    fun stop() {
        stopRequested = true
        activeRecord?.let { record ->
            runCatching {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            }
            runCatching { record.release() }
            if (activeRecord === record) {
                activeRecord = null
            }
        }
        _isLiveAudio.value = false
        _isVadOpen.value = false
        _currentDb.value = -60f
    }

    fun release() {
        stop()
        ringBuffer.clear()
    }

    private fun releaseLocked() {
        val record = activeRecord ?: return
        runCatching {
            if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                record.stop()
            }
        }
        runCatching { record.release() }
        activeRecord = null
    }

    companion object {
        fun computeRmsDb(samples: ShortArray, count: Int = samples.size): Float {
            if (count <= 0) return -60f
            var sum = 0.0
            for (i in 0 until count) {
                val v = samples[i] / 32768.0
                sum += v * v
            }
            val rms = sqrt(sum / count).coerceAtLeast(1e-6)
            return (20.0 * log10(rms)).toFloat().coerceIn(-60f, 0f)
        }
    }
}

/** Backwards-compatible alias for earlier references. */
typealias AudioCaptureManager = PcmAudioRecorder
