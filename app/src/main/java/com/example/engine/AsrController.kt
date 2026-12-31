package com.example.engine

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.model.AppLanguage
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * Distinct speech-to-text backend identities so UI badges never mislabel System STT
 * or Demo Simulation as offline native TinyASR.
 */
enum class SttSource(val badgeLabel: String) {
    NATIVE_TINY_ASR("TinyASR • Local"),
    SYSTEM_STT("System STT"),
    SIMULATED("Simulated")
}

/**
 * Coordinates the 3 STT backends cleanly:
 * 1. Offline native `AsrEngine` (`TinyASR` / `sherpa-onnx`) when verified in `filesDir` and loaded.
 * 2. Android platform `SpeechRecognizer` (`System STT`) when in Live mode without native `.so` yet.
 * 3. `SimulatedTinyAsrEngine` strictly gated to Simulated Demo Mode.
 */
class AsrController(
    private val context: Context,
    private val nativeEngine: AsrEngine,
    private val pcmRecorder: PcmAudioRecorder
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var activeRecognizer: SpeechRecognizer? = null

    fun isSystemSttAvailable(): Boolean {
        return runCatching {
            SpeechRecognizer.isRecognitionAvailable(context.applicationContext)
        }.getOrDefault(false)
    }

    fun resolveSource(
        simulatedDemoMode: Boolean,
        isLanguageModelVerifiedReady: Boolean,
        allowSystemSttFallback: Boolean
    ): SttSource {
        return when {
            simulatedDemoMode -> SttSource.SIMULATED
            nativeEngine.isNativeLoaded && isLanguageModelVerifiedReady -> SttSource.NATIVE_TINY_ASR
            allowSystemSttFallback && isSystemSttAvailable() -> SttSource.SYSTEM_STT
            else -> SttSource.NATIVE_TINY_ASR
        }
    }

    fun transcribe(
        source: SttSource,
        language: AppLanguage,
        sampleIndex: Int,
        vadSensitivityDb: Int = -32
    ): Flow<AsrPartialResult> {
        return when (source) {
            SttSource.SIMULATED -> nativeEngine.transcribeStream(pcmFlow = null, sampleIndex = sampleIndex)
            SttSource.NATIVE_TINY_ASR -> {
                if (nativeEngine.isNativeLoaded) {
                    val livePcmFlow = pcmRecorder.pcmFrameFlow(
                        durationMs = 6_000L,
                        vadThresholdDb = vadSensitivityDb
                    )
                    nativeEngine.transcribeStream(pcmFlow = livePcmFlow, sampleIndex = sampleIndex)
                } else {
                    emptyFlow()
                }
            }
            SttSource.SYSTEM_STT -> startSystemSpeechRecognizer(language)
        }
    }

    private fun startSystemSpeechRecognizer(language: AppLanguage): Flow<AsrPartialResult> = callbackFlow {
        if (!isSystemSttAvailable()) {
            trySend(
                AsrPartialResult(
                    text = "",
                    isFinal = true,
                    confidence = 0f,
                    latencyMs = 0,
                    isSimulated = false,
                    source = SttSource.SYSTEM_STT,
                    errorMessage = "Android SpeechRecognizer is unavailable on this device."
                )
            )
            close()
            return@callbackFlow
        }

        val startedAt = System.currentTimeMillis()
        val langTag = when (language) {
            AppLanguage.AMHARIC -> "am-ET"
            AppLanguage.ENGLISH -> "en-US"
            AppLanguage.AFAAN_OROMO -> "om-ET"
            AppLanguage.TIGRIGNA -> "ti-ET"
        }

        mainHandler.post {
            destroyActiveRecognizerOnMain()
            val recognizer = runCatching {
                SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
            }.getOrNull()

            if (recognizer == null) {
                trySend(
                    AsrPartialResult(
                        text = "",
                        isFinal = true,
                        confidence = 0f,
                        latencyMs = 0,
                        isSimulated = false,
                        source = SttSource.SYSTEM_STT,
                        errorMessage = "Unable to create Android SpeechRecognizer."
                    )
                )
                close()
                return@post
            }

            activeRecognizer = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit

                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (text.isNotEmpty()) {
                        trySend(
                            AsrPartialResult(
                                text = text,
                                isFinal = false,
                                confidence = 0.78f,
                                latencyMs = (System.currentTimeMillis() - startedAt).toInt().coerceAtLeast(1),
                                isSimulated = false,
                                source = SttSource.SYSTEM_STT
                            )
                        )
                    }
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)
                    val text = matches?.firstOrNull()?.trim().orEmpty()
                    val conf = scores?.firstOrNull()?.takeIf { it in 0f..1f } ?: 0.9f
                    trySend(
                        AsrPartialResult(
                            text = text,
                            isFinal = true,
                            confidence = conf,
                            latencyMs = (System.currentTimeMillis() - startedAt).toInt().coerceAtLeast(1),
                            isSimulated = false,
                            source = SttSource.SYSTEM_STT,
                            errorMessage = if (text.isEmpty()) "No speech detected — please try again." else null
                        )
                    )
                    destroyActiveRecognizerOnMain()
                    close()
                }

                override fun onError(error: Int) {
                    val msg = when (error) {
                        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error"
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission required"
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "System STT requires network on this device"
                        SpeechRecognizer.ERROR_NO_MATCH -> "No speech recognized — try speaking clearly"
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Listening timed out — tap mic to retry"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer busy — try again"
                        else -> "System STT error (code $error)"
                    }
                    trySend(
                        AsrPartialResult(
                            text = "",
                            isFinal = true,
                            confidence = 0f,
                            latencyMs = (System.currentTimeMillis() - startedAt).toInt().coerceAtLeast(1),
                            isSimulated = false,
                            source = SttSource.SYSTEM_STT,
                            errorMessage = msg
                        )
                    )
                    destroyActiveRecognizerOnMain()
                    close()
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, langTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            }
            runCatching {
                recognizer.startListening(intent)
            }.onFailure { err ->
                trySend(
                    AsrPartialResult(
                        text = "",
                        isFinal = true,
                        confidence = 0f,
                        latencyMs = 0,
                        isSimulated = false,
                        source = SttSource.SYSTEM_STT,
                        errorMessage = err.message ?: "Could not start System STT"
                    )
                )
                destroyActiveRecognizerOnMain()
                close()
            }
        }

        awaitClose {
            mainHandler.post { destroyActiveRecognizerOnMain() }
        }
    }

    fun stop() {
        pcmRecorder.stop()
        mainHandler.post {
            runCatching { activeRecognizer?.stopListening() }
        }
    }

    fun cancel() {
        pcmRecorder.stop()
        mainHandler.post { destroyActiveRecognizerOnMain() }
    }

    fun release() {
        cancel()
        nativeEngine.release()
    }

    private fun destroyActiveRecognizerOnMain() {
        activeRecognizer?.let { rec ->
            runCatching { rec.cancel() }
            runCatching { rec.destroy() }
        }
        activeRecognizer = null
    }
}
