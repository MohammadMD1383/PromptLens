package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "promptlens_prefs"
)

data class AppPreferences(
    val defaultAgent: TargetAgent = TargetAgent.CLAUDE_CODE,
    val defaultLanguage: AsrLanguageMode = AsrLanguageMode.BILINGUAL,
    val autoStartRecording: Boolean = true,
    val normalizePersianHalfSpace: Boolean = true,
    val includeAudioInZip: Boolean = true,
    val useDynamicColor: Boolean = true,
    val defaultReporterName: String = "",
    val selectedModelId: String = "Reza2kn/Shenava-Rizeh-v1.6-sherpa-onnx"
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val DEFAULT_AGENT = stringPreferencesKey("default_agent")
        val DEFAULT_LANGUAGE = stringPreferencesKey("default_language")
        val AUTO_START_RECORDING = booleanPreferencesKey("auto_start_recording")
        val NORMALIZE_PERSIAN = booleanPreferencesKey("normalize_persian")
        val INCLUDE_AUDIO_IN_ZIP = booleanPreferencesKey("include_audio_in_zip")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val DEFAULT_REPORTER = stringPreferencesKey("default_reporter")
        val SELECTED_MODEL_ID = stringPreferencesKey("selected_model_id")
    }

    val preferencesFlow: Flow<AppPreferences> = context.settingsDataStore.data.map { prefs ->
        AppPreferences(
            defaultAgent = TargetAgent.fromRaw(prefs[Keys.DEFAULT_AGENT] ?: TargetAgent.CLAUDE_CODE.name),
            defaultLanguage = AsrLanguageMode.fromRaw(prefs[Keys.DEFAULT_LANGUAGE] ?: AsrLanguageMode.BILINGUAL.name),
            autoStartRecording = prefs[Keys.AUTO_START_RECORDING] ?: true,
            normalizePersianHalfSpace = prefs[Keys.NORMALIZE_PERSIAN] ?: true,
            includeAudioInZip = prefs[Keys.INCLUDE_AUDIO_IN_ZIP] ?: true,
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: true,
            defaultReporterName = prefs[Keys.DEFAULT_REPORTER] ?: "",
            selectedModelId = prefs[Keys.SELECTED_MODEL_ID] ?: "Reza2kn/Shenava-Rizeh-v1.6-sherpa-onnx"
        )
    }

    suspend fun setDefaultAgent(agent: TargetAgent) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_AGENT] = agent.name }
    }

    suspend fun setDefaultLanguage(language: AsrLanguageMode) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_LANGUAGE] = language.name }
    }

    suspend fun setAutoStartRecording(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_START_RECORDING] = enabled }
    }

    suspend fun setNormalizePersianHalfSpace(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.NORMALIZE_PERSIAN] = enabled }
    }

    suspend fun setIncludeAudioInZip(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.INCLUDE_AUDIO_IN_ZIP] = enabled }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setDefaultReporterName(name: String) {
        context.settingsDataStore.edit { it[Keys.DEFAULT_REPORTER] = name.trim() }
    }

    suspend fun setSelectedModelId(modelId: String) {
        context.settingsDataStore.edit { it[Keys.SELECTED_MODEL_ID] = modelId }
    }
}
