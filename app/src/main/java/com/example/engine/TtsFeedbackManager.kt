package com.example.engine

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.model.AppLanguage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class TtsAvailabilityStatus(val badgeLabel: String) {
    INITIALIZING("Initializing..."),
    READY("Ready"),
    MISSING_VOICE_PACK("No voice installed"),
    UNAVAILABLE("TTS unavailable"),
    DISABLED("Disabled")
}

/**
 * State-driven Android TextToSpeech manager with:
 * - Locale pack detection (`LANG_MISSING_DATA` / `LANG_NOT_SUPPORTED`)
 * - AudioFocus ducking and UtteranceProgressListener (`isSpeaking`)
 * - Graceful fallback messaging when an Ethiopian voice pack is absent
 */
class TtsFeedbackManager(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var focusRequest: AudioFocusRequest? = null

    @Volatile
    private var tts: TextToSpeech? = null

    @Volatile
    private var engineReady: Boolean = false

    @Volatile
    private var engineInitializing: Boolean = false

    @Volatile
    private var currentLanguage: AppLanguage = AppLanguage.AMHARIC

    @Volatile
    private var currentEnabled: Boolean = true

    private val _status = MutableStateFlow(TtsAvailabilityStatus.INITIALIZING)
    val status: StateFlow<TtsAvailabilityStatus> = _status.asStateFlow()

    private val _statusDetail = MutableStateFlow("Checking device TTS voice packs...")
    val statusDetail: StateFlow<String> = _statusDetail.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    init {
        initEngine()
    }

    @Synchronized
    private fun initEngine() {
        if (tts != null || engineInitializing) return
        engineInitializing = true
        _status.value = TtsAvailabilityStatus.INITIALIZING
        _statusDetail.value = "Checking device TTS voice packs..."
        runCatching {
            val instance = TextToSpeech(context.applicationContext) { initCode ->
                engineInitializing = false
                engineReady = initCode == TextToSpeech.SUCCESS
                if (engineReady) {
                    attachProgressListener()
                    applyLanguageAndStatus(currentLanguage, currentEnabled)
                } else {
                    _status.value = TtsAvailabilityStatus.UNAVAILABLE
                    _statusDetail.value = "Android TTS engine unavailable on this device"
                }
            }
            tts = instance
        }.onFailure {
            engineInitializing = false
            engineReady = false
            _status.value = TtsAvailabilityStatus.UNAVAILABLE
            _statusDetail.value = "Could not initialize Android TTS engine"
        }
    }

    /**
     * Re-initializes the Android TTS engine if it was previously released while idle.
     */
    fun ensureInitialized() {
        if (currentEnabled && tts == null && !engineInitializing) {
            initEngine()
        }
    }

    private fun attachProgressListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _isSpeaking.value = true
            }

            override fun onDone(utteranceId: String?) {
                _isSpeaking.value = false
                abandonAudioFocus()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                _isSpeaking.value = false
                abandonAudioFocus()
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                _isSpeaking.value = false
                abandonAudioFocus()
            }
        })
    }

    fun refreshState(language: AppLanguage, enabled: Boolean) {
        currentLanguage = language
        currentEnabled = enabled
        applyLanguageAndStatus(language, enabled)
    }

    private fun applyLanguageAndStatus(language: AppLanguage, enabled: Boolean) {
        if (!enabled) {
            tts?.stop()
            _isSpeaking.value = false
            abandonAudioFocus()
            _status.value = TtsAvailabilityStatus.DISABLED
            _statusDetail.value = "Disabled in Settings"
            return
        }
        val engine = tts
        if (engine == null) {
            initEngine()
            return
        }
        if (!engineReady) {
            _status.value = if (engineInitializing) {
                TtsAvailabilityStatus.INITIALIZING
            } else {
                TtsAvailabilityStatus.UNAVAILABLE
            }
            _statusDetail.value = if (engineInitializing) {
                "Initializing Android TTS engine..."
            } else {
                "TTS engine unavailable on this device"
            }
            return
        }

        val locale = localeFor(language)
        val result = runCatching { engine.isLanguageAvailable(locale) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)

        when (result) {
            TextToSpeech.LANG_AVAILABLE,
            TextToSpeech.LANG_COUNTRY_AVAILABLE,
            TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE -> {
                runCatching { engine.language = locale }
                _status.value = TtsAvailabilityStatus.READY
                _statusDetail.value = "Ready (${displayLanguageName(language)} voice installed)"
            }
            TextToSpeech.LANG_MISSING_DATA,
            TextToSpeech.LANG_NOT_SUPPORTED -> {
                _status.value = TtsAvailabilityStatus.MISSING_VOICE_PACK
                _statusDetail.value = "No ${displayLanguageName(language)} voice installed on device"
            }
            else -> {
                _status.value = TtsAvailabilityStatus.UNAVAILABLE
                _statusDetail.value = "TTS availability check returned code $result"
            }
        }
    }

    /**
     * Speaks feedback in the selected locale when installed; gracefully falls back to English
     * only when `englishFallback` is provided and an English voice is available.
     * Returns true if queued successfully, false if suppressed or voice unavailable.
     */
    fun speak(
        text: String,
        language: AppLanguage = currentLanguage,
        enabled: Boolean = currentEnabled,
        englishFallback: String? = null
    ): Boolean {
        refreshState(language, enabled)
        if (!enabled || !engineReady) return false
        val engine = tts ?: return false

        val primaryLocale = localeFor(language)
        val primaryAvail = runCatching { engine.isLanguageAvailable(primaryLocale) }
            .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)

        val (targetLocale, targetText) = when {
            primaryAvail >= TextToSpeech.LANG_AVAILABLE -> primaryLocale to text
            !englishFallback.isNullOrBlank() -> {
                val enAvail = runCatching { engine.isLanguageAvailable(Locale.US) }
                    .getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
                if (enAvail >= TextToSpeech.LANG_AVAILABLE) {
                    Locale.US to englishFallback
                } else {
                    return false
                }
            }
            else -> return false
        }

        if (targetText.isBlank()) return false
        return runCatching {
            engine.language = targetLocale
            requestAudioFocus()
            val code = engine.speak(
                targetText,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "negarit_tts_${System.currentTimeMillis()}"
            )
            code == TextToSpeech.SUCCESS
        }.getOrDefault(false)
    }

    fun stop() {
        runCatching { tts?.stop() }
        _isSpeaking.value = false
        abandonAudioFocus()
    }

    /**
     * Releases the underlying TextToSpeech binding when idle (e.g., app moved to background
     * or under memory pressure). Calling [refreshState] or [speak] lazily re-initializes it.
     */
    @Synchronized
    fun releaseIfIdle(): Boolean {
        if (_isSpeaking.value) return false
        val engine = tts ?: return false
        abandonAudioFocus()
        runCatching { engine.stop() }
        runCatching { engine.shutdown() }
        tts = null
        engineReady = false
        engineInitializing = false
        return true
    }

    @Synchronized
    fun shutdown() {
        stop()
        runCatching { tts?.shutdown() }
        tts = null
        engineReady = false
        engineInitializing = false
    }

    private fun requestAudioFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs)
                .build()
            focusRequest = req
            runCatching { manager.requestAudioFocus(req) }
        } else {
            @Suppress("DEPRECATION")
            runCatching {
                manager.requestAudioFocus(
                    null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
                )
            }
        }
    }

    private fun abandonAudioFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { req -> runCatching { manager.abandonAudioFocusRequest(req) } }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            runCatching { manager.abandonAudioFocus(null) }
        }
    }

    companion object {
        fun localeFor(language: AppLanguage): Locale = when (language) {
            AppLanguage.AMHARIC -> Locale.forLanguageTag("am-ET")
            AppLanguage.ENGLISH -> Locale.US
            AppLanguage.AFAAN_OROMO -> Locale.forLanguageTag("om-ET")
            AppLanguage.TIGRIGNA -> Locale.forLanguageTag("ti-ET")
        }

        fun displayLanguageName(language: AppLanguage): String = when (language) {
            AppLanguage.AMHARIC -> "Amharic"
            AppLanguage.ENGLISH -> "English"
            AppLanguage.AFAAN_OROMO -> "Afaan Oromo"
            AppLanguage.TIGRIGNA -> "Tigrigna"
        }

        fun openTtsSettings(context: Context): Boolean {
            return runCatching {
                val intent = Intent("com.android.settings.TTS_SETTINGS").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }
}
