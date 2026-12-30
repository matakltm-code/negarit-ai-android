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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.log10
import kotlin.math.sqrt

data class AsrPartialResult(
    val text: String,
    val isFinal: Boolean,
    val confidence: Float,
    val latencyMs: Int
)

/**
 * Local offline Automatic Speech Recognition boundary.
 * Default implementation simulates streaming TinyASR transcripts for AI Studio preview / WebUSB testing.
 */
interface AsrEngine {
    val modelName: String
    val isNativeLoaded: Boolean
    fun transcribeStream(pcmFlow: Flow<ShortArray>?, sampleIndex: Int): Flow<AsrPartialResult>
    suspend fun runSelfTest(): AsrPartialResult
}

class SimulatedTinyAsrEngine : AsrEngine {
    override val modelName: String = "TinyASR INT4 (35 MB)"
    override val isNativeLoaded: Boolean = false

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
                    latencyMs = 28 + i * 6
                )
            )
            delay(360)
        }
        emit(
            AsrPartialResult(
                text = target,
                isFinal = true,
                confidence = 0.991f,
                latencyMs = 38
            )
        )
    }

    override suspend fun runSelfTest(): AsrPartialResult {
        delay(550)
        return AsrPartialResult(
            text = "ሰላም",
            isFinal = true,
            confidence = 0.991f,
            latencyMs = 38
        )
    }
}

/**
 * 16kHz mono 16-bit PCM capture wrapper with Voice Activity Detection (dB RMS metering).
 * Gracefully checks RECORD_AUDIO permission and falls back cleanly on headless/emulator mics.
 */
class AudioCaptureManager(private val context: Context) {

    private val sampleRate = 16_000
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioFormat = AudioFormat.ENCODING_PCM_16BIT

    private val _currentDb = MutableStateFlow(-60f)
    val currentDb: StateFlow<Float> = _currentDb.asStateFlow()

    @Volatile
    private var activeRecord: AudioRecord? = null

    fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun capturePcmBurst(durationMs: Long = 1_400L): ShortArray = withContext(Dispatchers.IO) {
        if (!hasMicPermission()) return@withContext ShortArray(0)
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
            .takeIf { it > 0 } ?: 3200
        val bufferSize = maxOf(minBuf, sampleRate / 2)
        val collected = ArrayList<Short>(sampleRate)

        val record = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRate,
                channelConfig,
                audioFormat,
                bufferSize
            )
        } catch (_: SecurityException) {
            return@withContext ShortArray(0)
        } catch (_: IllegalArgumentException) {
            return@withContext ShortArray(0)
        }

        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return@withContext ShortArray(0)
        }

        activeRecord = record
        val frame = ShortArray(minBuf / 2)
        val startedAt = System.currentTimeMillis()
        try {
            record.startRecording()
            while (coroutineContext.isActive && System.currentTimeMillis() - startedAt < durationMs) {
                val read = record.read(frame, 0, frame.size)
                if (read > 0) {
                    _currentDb.value = computeRmsDb(frame, read)
                    for (i in 0 until read) {
                        collected.add(frame[i])
                    }
                }
            }
        } catch (_: Exception) {
            // Emulator audio HAL may throw when mic is detached; caller gracefully uses ASR fallback.
        } finally {
            stopInternal(record)
            _currentDb.value = -60f
        }
        collected.toShortArray()
    }

    fun stop() {
        activeRecord?.let { stopInternal(it) }
    }

    private fun stopInternal(record: AudioRecord) {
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

    private fun computeRmsDb(samples: ShortArray, count: Int): Float {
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
