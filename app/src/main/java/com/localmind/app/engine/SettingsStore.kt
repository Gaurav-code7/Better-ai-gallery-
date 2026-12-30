package com.localmind.app.engine

import android.content.Context

/** User-configurable inference and voice settings persisted locally. */
data class GenerationSettings(
    val temperature: Float = 0.7f,
    val topP: Float = 0.95f,
    val topK: Int = 40,
    val repeatPenalty: Float = 1.1f,
    val maxTokens: Int = 1024,
    val contextSize: Int = 2048,
    val systemPrompt: String = "",
    val continuousVoice: Boolean = false,
)

/**
 * Persists [GenerationSettings] in private SharedPreferences.
 * All features that add RAM/CPU overhead (like continuous voice chat) default to OFF.
 */
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("localmind_settings", Context.MODE_PRIVATE)

    fun load(): GenerationSettings = GenerationSettings(
        temperature = prefs.getFloat(KEY_TEMP, 0.7f).coerceIn(0.0f, 1.5f),
        topP = prefs.getFloat(KEY_TOP_P, 0.95f).coerceIn(0.1f, 1.0f),
        topK = prefs.getInt(KEY_TOP_K, 40).coerceIn(1, 100),
        repeatPenalty = prefs.getFloat(KEY_REPEAT_PENALTY, 1.1f).coerceIn(1.0f, 1.5f),
        maxTokens = prefs.getInt(KEY_MAX_TOKENS, 1024).coerceIn(64, 4096),
        contextSize = prefs.getInt(KEY_CONTEXT_SIZE, 2048).let {
            if (it in VALID_CONTEXT_SIZES) it else 2048
        },
        systemPrompt = prefs.getString(KEY_SYSTEM_PROMPT, "").orEmpty(),
        continuousVoice = prefs.getBoolean(KEY_CONTINUOUS_VOICE, false),
    )

    fun save(settings: GenerationSettings) {
        prefs.edit()
            .putFloat(KEY_TEMP, settings.temperature.coerceIn(0.0f, 1.5f))
            .putFloat(KEY_TOP_P, settings.topP.coerceIn(0.1f, 1.0f))
            .putInt(KEY_TOP_K, settings.topK.coerceIn(1, 100))
            .putFloat(KEY_REPEAT_PENALTY, settings.repeatPenalty.coerceIn(1.0f, 1.5f))
            .putInt(KEY_MAX_TOKENS, settings.maxTokens.coerceIn(64, 4096))
            .putInt(KEY_CONTEXT_SIZE, if (settings.contextSize in VALID_CONTEXT_SIZES) settings.contextSize else 2048)
            .putString(KEY_SYSTEM_PROMPT, settings.systemPrompt.trim())
            .putBoolean(KEY_CONTINUOUS_VOICE, settings.continuousVoice)
            .apply()
    }

    companion object {
        val VALID_CONTEXT_SIZES = setOf(1024, 2048, 4096)

        private const val KEY_TEMP = "temperature"
        private const val KEY_TOP_P = "top_p"
        private const val KEY_TOP_K = "top_k"
        private const val KEY_REPEAT_PENALTY = "repeat_penalty"
        private const val KEY_MAX_TOKENS = "max_tokens"
        private const val KEY_CONTEXT_SIZE = "context_size"
        private const val KEY_SYSTEM_PROMPT = "system_prompt"
        private const val KEY_CONTINUOUS_VOICE = "continuous_voice"
    }
}
