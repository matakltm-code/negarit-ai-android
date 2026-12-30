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
import kotlinx.coroutines.flow.map

private val Context.negaritDataStore: DataStore<Preferences> by preferencesDataStore(name = "negarit_prefs")

class NegaritPreferencesRepository(private val context: Context) {

    private object Keys {
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val SELECTED_LANGUAGE = stringPreferencesKey("selected_language")
        val VAD_SENSITIVITY_DB = intPreferencesKey("vad_sensitivity_db")
        val VOICE_CONFIRMATION = booleanPreferencesKey("voice_confirmation")
        val ALWAYS_ASK = booleanPreferencesKey("always_ask")
        val BLOCK_BANKING = booleanPreferencesKey("block_banking_apps")
        val WIFI_ONLY_DOWNLOAD = booleanPreferencesKey("wifi_only_download")
        val ACCESSIBILITY_MODE = stringPreferencesKey("accessibility_mode")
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
            wifiOnlyDownload = prefs[Keys.WIFI_ONLY_DOWNLOAD] ?: true,
            accessibilityMode = runCatching { AccessibilityMode.valueOf(modeName) }
                .getOrDefault(AccessibilityMode.STANDARD_INTENTS)
        )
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

    suspend fun setWifiOnlyDownload(wifiOnly: Boolean) {
        context.negaritDataStore.edit { it[Keys.WIFI_ONLY_DOWNLOAD] = wifiOnly }
    }

    suspend fun setAccessibilityMode(mode: AccessibilityMode) {
        context.negaritDataStore.edit { it[Keys.ACCESSIBILITY_MODE] = mode.name }
    }
}
