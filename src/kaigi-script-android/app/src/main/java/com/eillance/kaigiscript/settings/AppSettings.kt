package com.eillance.kaigiscript.settings

import android.content.SharedPreferences
import com.eillance.kaigiscript.core.pipeline.DenoiserMode
import com.eillance.kaigiscript.data.models.AsrQuality
import com.eillance.kaigiscript.data.models.DenoiseChoice
import com.eillance.kaigiscript.data.models.ModelSelection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val sourceLanguage: String = "ja",
    val targetLanguage: String = "en",
    val autoTranslate: Boolean = false,
    val asrQuality: AsrQuality = AsrQuality.ACCURATE,
    val autoVolume: Boolean = true,
    val autoDenoise: Boolean = true,
    val manualDenoiseMode: DenoiserMode = DenoiserMode.OFF,
    val speakerIdEnabled: Boolean = true,
    val speakerModelId: String = ModelSelection.DEFAULT_SPEAKER_ID,
    val preferMultilingualTranslator: Boolean = false,
    val saveRawAudio: Boolean = false,
) {
    val effectiveDenoiseChoice: DenoiseChoice
        get() = if (autoDenoise) {
            DenoiseChoice.AUTO
        } else {
            when (manualDenoiseMode) {
                DenoiserMode.OFF -> DenoiseChoice.OFF
                DenoiserMode.GTCRN_VAD -> DenoiseChoice.GTCRN_VAD
                DenoiserMode.GTCRN_FULL -> DenoiseChoice.GTCRN_FULL
                DenoiserMode.DPDFNET -> DenoiseChoice.DPDFNET
            }
        }
}

class AppSettingsStore(private val prefs: SharedPreferences) {
    private val _settings = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        if (next == _settings.value) return
        write(next)
        _settings.value = next
    }

    private fun read(): AppSettings = AppSettings(
        sourceLanguage = prefs.getString(KEY_SOURCE_LANG, "ja") ?: "ja",
        targetLanguage = prefs.getString(KEY_TARGET_LANG, "en") ?: "en",
        autoTranslate = prefs.getBoolean(KEY_AUTO_TRANSLATE, false),
        asrQuality = enumOrDefault(prefs.getString(KEY_ASR_QUALITY, null), AsrQuality.ACCURATE),
        autoVolume = prefs.getBoolean(KEY_AUTO_VOLUME, true),
        autoDenoise = prefs.getBoolean(KEY_AUTO_DENOISE, true),
        manualDenoiseMode = enumOrDefault(prefs.getString(KEY_MANUAL_DENOISE, null), DenoiserMode.OFF),
        speakerIdEnabled = prefs.getBoolean(KEY_SPEAKER_ID, true),
        speakerModelId = prefs.getString(KEY_SPEAKER_MODEL, ModelSelection.DEFAULT_SPEAKER_ID)
            ?: ModelSelection.DEFAULT_SPEAKER_ID,
        preferMultilingualTranslator = prefs.getBoolean(KEY_PREFER_MULTILINGUAL, false),
        saveRawAudio = prefs.getBoolean(KEY_SAVE_WAV, false),
    )

    private fun write(s: AppSettings) {
        prefs.edit()
            .putString(KEY_SOURCE_LANG, s.sourceLanguage)
            .putString(KEY_TARGET_LANG, s.targetLanguage)
            .putBoolean(KEY_AUTO_TRANSLATE, s.autoTranslate)
            .putString(KEY_ASR_QUALITY, s.asrQuality.name)
            .putBoolean(KEY_AUTO_VOLUME, s.autoVolume)
            .putBoolean(KEY_AUTO_DENOISE, s.autoDenoise)
            .putString(KEY_MANUAL_DENOISE, s.manualDenoiseMode.name)
            .putBoolean(KEY_SPEAKER_ID, s.speakerIdEnabled)
            .putString(KEY_SPEAKER_MODEL, s.speakerModelId)
            .putBoolean(KEY_PREFER_MULTILINGUAL, s.preferMultilingualTranslator)
            .putBoolean(KEY_SAVE_WAV, s.saveRawAudio)
            .apply()
    }

    private inline fun <reified E : Enum<E>> enumOrDefault(raw: String?, fallback: E): E =
        raw?.let { runCatching { enumValueOf<E>(it) }.getOrNull() } ?: fallback

    companion object {
        private const val KEY_SOURCE_LANG = "source_language"
        private const val KEY_TARGET_LANG = "target_language"
        private const val KEY_AUTO_TRANSLATE = "auto_translate"
        private const val KEY_ASR_QUALITY = "asr_quality"
        private const val KEY_AUTO_VOLUME = "auto_volume"
        private const val KEY_AUTO_DENOISE = "auto_denoise"
        private const val KEY_MANUAL_DENOISE = "manual_denoise_mode"
        private const val KEY_SPEAKER_ID = "speaker_id_enabled"
        private const val KEY_SPEAKER_MODEL = "speaker_model_id"
        private const val KEY_PREFER_MULTILINGUAL = "prefer_multilingual_translator"
        private const val KEY_SAVE_WAV = "save_raw_audio"
    }
}
