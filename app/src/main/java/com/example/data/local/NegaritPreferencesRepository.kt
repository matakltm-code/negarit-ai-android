package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AccessibilityMode
import com.example.model.AppLanguage
import com.example.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

data class PersistedModelRecord(
    val status: String,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val localPath: String = "",
    val sha256Verified: Boolean = false,
    val sha256Short: String = "",
    val isSimulated: Boolean = false,
    val errorMessage: String = "",
    val customUrl: String = ""
)

private val Context.negaritDataStore: DataStore<Preferences> by preferencesDataStore(name = "negarit_prefs")

class NegaritPreferencesRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val SELECTED_LANGUAGE = stringPreferencesKey("selected_language")
        val VAD_SENSITIVITY_DB = intPreferencesKey("vad_sensitivity_db")
        val VOICE_CONFIRMATION = booleanPreferencesKey("voice_confirmation")
        val ALWAYS_ASK = booleanPreferencesKey("always_ask")
        val BLOCK_BANKING = booleanPreferencesKey("block_banking_apps")
        val DIRECT_CALL_ENABLED = booleanPreferencesKey("direct_call_enabled")
        val WIFI_ONLY_DOWNLOAD = booleanPreferencesKey("wifi_only_download")
        val ACCESSIBILITY_MODE = stringPreferencesKey("accessibility_mode")
        val SIMULATED_DEMO_MODELS = booleanPreferencesKey("simulated_demo_models")
        val MODEL_RECORDS_JSON = stringPreferencesKey("model_records_v1")
    }

    val preferencesFlow: Flow<UserPreferences> = context.negaritDataStore.data.map { prefs ->
        val langCode = prefs[Keys.SELECTED_LANGUAGE] ?: AppLanguage.AMHARIC.code
        val modeName = prefs[Keys.ACCESSIBILITY_MODE] ?: AccessibilityMode.STANDARD_INTENTS.name
        UserPreferences(
            onboardingComplete = prefs[Keys.ONBOARDING_COMPLETE] ?: false,
            selectedLanguage = AppLanguage.entries.find { it.code == langCode } ?: AppLanguage.AMHARIC,
            vadSensitivityDb = (prefs[Keys.VAD_SENSITIVITY_DB] ?: -32).coerceIn(-50, -10),
            voiceConfirmationEnabled = prefs[Keys.VOICE_CONFIRMATION] ?: true,
            alwaysAskEnabled = prefs[Keys.ALWAYS_ASK] ?: true,
            blockBankingAppsEnabled = prefs[Keys.BLOCK_BANKING] ?: true,
            directCallEnabled = prefs[Keys.DIRECT_CALL_ENABLED] ?: false,
            wifiOnlyDownload = prefs[Keys.WIFI_ONLY_DOWNLOAD] ?: true,
            accessibilityMode = runCatching { AccessibilityMode.valueOf(modeName) }
                .getOrDefault(AccessibilityMode.STANDARD_INTENTS)
        )
    }

    suspend fun getSimulatedDemoModels(): Boolean {
        return context.negaritDataStore.data.first()[Keys.SIMULATED_DEMO_MODELS] ?: true
    }

    suspend fun setSimulatedDemoModels(enabled: Boolean) {
        context.negaritDataStore.edit { it[Keys.SIMULATED_DEMO_MODELS] = enabled }
    }

    suspend fun loadModelRecords(): Map<String, PersistedModelRecord> {
        val raw = context.negaritDataStore.data.first()[Keys.MODEL_RECORDS_JSON] ?: return emptyMap()
        return runCatching {
            val root = JSONObject(raw)
            val result = mutableMapOf<String, PersistedModelRecord>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val obj = root.optJSONObject(id) ?: continue
                result[id] = PersistedModelRecord(
                    status = obj.optString("status", "idle"),
                    downloadedBytes = obj.optLong("downloadedBytes", 0L),
                    totalBytes = obj.optLong("totalBytes", 0L),
                    localPath = obj.optString("localPath", ""),
                    sha256Verified = obj.optBoolean("sha256Verified", false),
                    sha256Short = obj.optString("sha256Short", ""),
                    isSimulated = obj.optBoolean("isSimulated", false),
                    errorMessage = obj.optString("errorMessage", ""),
                    customUrl = obj.optString("customUrl", "")
                )
            }
            result
        }.getOrDefault(emptyMap())
    }

    suspend fun saveModelRecord(modelId: String, record: PersistedModelRecord) {
        context.negaritDataStore.edit { prefs ->
            val root = runCatching { JSONObject(prefs[Keys.MODEL_RECORDS_JSON] ?: "{}") }
                .getOrDefault(JSONObject())
            val obj = JSONObject().apply {
                put("status", record.status)
                put("downloadedBytes", record.downloadedBytes)
                put("totalBytes", record.totalBytes)
                put("localPath", record.localPath)
                put("sha256Verified", record.sha256Verified)
                put("sha256Short", record.sha256Short)
                put("isSimulated", record.isSimulated)
                put("errorMessage", record.errorMessage)
                put("customUrl", record.customUrl)
            }
            root.put(modelId, obj)
            prefs[Keys.MODEL_RECORDS_JSON] = root.toString()
        }
    }

    suspend fun removeModelRecord(modelId: String, preserveCustomUrl: String = "") {
        context.negaritDataStore.edit { prefs ->
            val root = runCatching { JSONObject(prefs[Keys.MODEL_RECORDS_JSON] ?: "{}") }
                .getOrDefault(JSONObject())
            if (preserveCustomUrl.isNotBlank()) {
                val obj = JSONObject().apply {
                    put("status", "idle")
                    put("customUrl", preserveCustomUrl)
                }
                root.put(modelId, obj)
            } else {
                root.remove(modelId)
            }
            prefs[Keys.MODEL_RECORDS_JSON] = root.toString()
        }
    }

    suspend fun setOnboardingComplete(complete: Boolean) {
        context.negaritDataStore.edit { it[Keys.ONBOARDING_COMPLETE] = complete }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.negaritDataStore.edit { it[Keys.SELECTED_LANGUAGE] = language.code }
    }

    suspend fun setVadSensitivityDb(db: Int) {
        context.negaritDataStore.edit { it[Keys.VAD_SENSITIVITY_DB] = db.coerceIn(-50, -10) }
    }

    suspend fun setVoiceConfirmationEnabled(enabled: Boolean) {
        context.negaritDataStore.edit { it[Keys.VOICE_CONFIRMATION] = enabled }
    }

    suspend fun setAlwaysAskEnabled(enabled: Boolean) {
        context.negaritDataStore.edit { it[Keys.ALWAYS_ASK] = enabled }
    }

    suspend fun setBlockBankingAppsEnabled(enabled: Boolean) {
        context.negaritDataStore.edit { it[Keys.BLOCK_BANKING] = enabled }
    }

    suspend fun setDirectCallEnabled(enabled: Boolean) {
        context.negaritDataStore.edit { it[Keys.DIRECT_CALL_ENABLED] = enabled }
    }

    suspend fun setWifiOnlyDownload(wifiOnly: Boolean) {
        context.negaritDataStore.edit { it[Keys.WIFI_ONLY_DOWNLOAD] = wifiOnly }
    }

    suspend fun setAccessibilityMode(mode: AccessibilityMode) {
        context.negaritDataStore.edit { it[Keys.ACCESSIBILITY_MODE] = mode.name }
    }
}
