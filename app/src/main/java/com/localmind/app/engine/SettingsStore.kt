package com.localmind.app.engine

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Offline 1-tap system prompt preset. */
data class PromptPreset(
    val id: String,
    val label: String,
    val prompt: String,
)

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
 * Persists [GenerationSettings] and optional app preferences in private
 * SharedPreferences. Heavy or optional features default to OFF (or adapt to
 * device capability where noted).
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

    var ttsVoiceId: String
        get() = prefs.getString(KEY_TTS_VOICE_ID, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_TTS_VOICE_ID, value.trim()).apply()

    var ttsMood: String
        get() = prefs.getString(KEY_TTS_MOOD, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_TTS_MOOD, value.trim()).apply()

    var ttsSpeed: Float
        get() = prefs.getFloat(KEY_TTS_SPEED, 1.0f).coerceIn(0.75f, 1.5f)
        set(value) = prefs.edit().putFloat(KEY_TTS_SPEED, value.coerceIn(0.75f, 1.5f)).apply()

    var ttsAutoRead: Boolean
        get() = prefs.getBoolean(KEY_TTS_AUTO_READ, false)
        set(value) = prefs.edit().putBoolean(KEY_TTS_AUTO_READ, value).apply()

    var enterToSend: Boolean
        get() = prefs.getBoolean(KEY_ENTER_TO_SEND, true)
        set(value) = prefs.edit().putBoolean(KEY_ENTER_TO_SEND, value).apply()

    var chatFontScale: Int
        get() = prefs.getInt(KEY_CHAT_FONT_SCALE, 100).coerceIn(85, 140)
        set(value) = prefs.edit().putInt(KEY_CHAT_FONT_SCALE, value.coerceIn(85, 140)).apply()

    var hapticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_HAPTICS_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_HAPTICS_ENABLED, value).apply()

    /**
     * Returns saved user preference if explicitly set; otherwise defaults OFF
     * on low-capability devices and ON on capable ones.
     */
    fun isSyntaxHighlightEnabled(context: Context): Boolean =
        if (prefs.contains(KEY_SYNTAX_HIGHLIGHT)) {
            prefs.getBoolean(KEY_SYNTAX_HIGHLIGHT, false)
        } else {
            DeviceCapabilityGuard.checkSyntaxHighlighting(context).capable
        }

    fun setSyntaxHighlightEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SYNTAX_HIGHLIGHT, enabled).apply()
    }

    var appLockEnabled: Boolean
        get() = prefs.getBoolean(KEY_APP_LOCK_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_APP_LOCK_ENABLED, value).apply()

    var favoriteModel: String
        get() = prefs.getString(KEY_FAVORITE_MODEL, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_FAVORITE_MODEL, value.trim()).apply()

    val recentModels: List<String>
        get() {
            val raw = prefs.getString(KEY_RECENT_MODELS, "[]").orEmpty()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optString(i).trim()
                        if (item.isNotEmpty()) add(item)
                    }
                }
            }.getOrDefault(emptyList())
        }

    /** Prepends [path] to recent models, deduplicated, keeping at most 8 entries. */
    fun addRecentModel(path: String) {
        val clean = path.trim()
        if (clean.isEmpty()) return
        val updated = buildList {
            add(clean)
            recentModels.filterTo(this) { it != clean }
        }.take(MAX_RECENT_MODELS)
        val arr = JSONArray()
        updated.forEach { arr.put(it) }
        prefs.edit().putString(KEY_RECENT_MODELS, arr.toString()).apply()
    }

    var draftText: String
        get() = prefs.getString(KEY_DRAFT_TEXT, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_DRAFT_TEXT, value).apply()

    /** Exports all persisted preferences as a safe JSON object. */
    fun exportAllSettings(): JSONObject {
        val g = load()
        val recentArr = JSONArray()
        recentModels.forEach { recentArr.put(it) }
        return JSONObject().apply {
            put(KEY_TEMP, g.temperature.toDouble())
            put(KEY_TOP_P, g.topP.toDouble())
            put(KEY_TOP_K, g.topK)
            put(KEY_REPEAT_PENALTY, g.repeatPenalty.toDouble())
            put(KEY_MAX_TOKENS, g.maxTokens)
            put(KEY_CONTEXT_SIZE, g.contextSize)
            put(KEY_SYSTEM_PROMPT, g.systemPrompt)
            put(KEY_CONTINUOUS_VOICE, g.continuousVoice)
            put(KEY_TTS_VOICE_ID, ttsVoiceId)
            put(KEY_TTS_MOOD, ttsMood)
            put(KEY_TTS_SPEED, ttsSpeed.toDouble())
            put(KEY_TTS_AUTO_READ, ttsAutoRead)
            put(KEY_ENTER_TO_SEND, enterToSend)
            put(KEY_CHAT_FONT_SCALE, chatFontScale)
            put(KEY_HAPTICS_ENABLED, hapticsEnabled)
            if (prefs.contains(KEY_SYNTAX_HIGHLIGHT)) {
                put(KEY_SYNTAX_HIGHLIGHT, prefs.getBoolean(KEY_SYNTAX_HIGHLIGHT, false))
            }
            put(KEY_APP_LOCK_ENABLED, appLockEnabled)
            put(KEY_FAVORITE_MODEL, favoriteModel)
            put(KEY_RECENT_MODELS, recentArr)
        }
    }

    /** Imports settings safely with range clamping and defaults; never throws. */
    fun importSettings(json: JSONObject) {
        runCatching {
            val current = load()
            val ctx = json.optInt(KEY_CONTEXT_SIZE, current.contextSize)
            val merged = GenerationSettings(
                temperature = json.optDouble(KEY_TEMP, current.temperature.toDouble())
                    .toFloat().let { if (it.isFinite()) it else current.temperature }
                    .coerceIn(0.0f, 1.5f),
                topP = json.optDouble(KEY_TOP_P, current.topP.toDouble())
                    .toFloat().let { if (it.isFinite()) it else current.topP }
                    .coerceIn(0.1f, 1.0f),
                topK = json.optInt(KEY_TOP_K, current.topK).coerceIn(1, 100),
                repeatPenalty = json.optDouble(KEY_REPEAT_PENALTY, current.repeatPenalty.toDouble())
                    .toFloat().let { if (it.isFinite()) it else current.repeatPenalty }
                    .coerceIn(1.0f, 1.5f),
                maxTokens = json.optInt(KEY_MAX_TOKENS, current.maxTokens).coerceIn(64, 4096),
                contextSize = if (ctx in VALID_CONTEXT_SIZES) ctx else current.contextSize,
                systemPrompt = json.optString(KEY_SYSTEM_PROMPT, current.systemPrompt).trim(),
                continuousVoice = json.optBoolean(KEY_CONTINUOUS_VOICE, current.continuousVoice),
            )
            save(merged)

            val editor = prefs.edit()
            if (json.has(KEY_TTS_VOICE_ID)) {
                editor.putString(KEY_TTS_VOICE_ID, json.optString(KEY_TTS_VOICE_ID, "").trim())
            }
            if (json.has(KEY_TTS_MOOD)) {
                editor.putString(KEY_TTS_MOOD, json.optString(KEY_TTS_MOOD, "").trim())
            }
            if (json.has(KEY_TTS_SPEED)) {
                val speed = json.optDouble(KEY_TTS_SPEED, 1.0).toFloat()
                    .let { if (it.isFinite()) it else 1.0f }
                    .coerceIn(0.75f, 1.5f)
                editor.putFloat(KEY_TTS_SPEED, speed)
            }
            if (json.has(KEY_TTS_AUTO_READ)) {
                editor.putBoolean(KEY_TTS_AUTO_READ, json.optBoolean(KEY_TTS_AUTO_READ, false))
            }
            if (json.has(KEY_ENTER_TO_SEND)) {
                editor.putBoolean(KEY_ENTER_TO_SEND, json.optBoolean(KEY_ENTER_TO_SEND, true))
            }
            if (json.has(KEY_CHAT_FONT_SCALE)) {
                editor.putInt(
                    KEY_CHAT_FONT_SCALE,
                    json.optInt(KEY_CHAT_FONT_SCALE, 100).coerceIn(85, 140),
                )
            }
            if (json.has(KEY_HAPTICS_ENABLED)) {
                editor.putBoolean(KEY_HAPTICS_ENABLED, json.optBoolean(KEY_HAPTICS_ENABLED, true))
            }
            if (json.has(KEY_SYNTAX_HIGHLIGHT)) {
                editor.putBoolean(
                    KEY_SYNTAX_HIGHLIGHT,
                    json.optBoolean(KEY_SYNTAX_HIGHLIGHT, false),
                )
            }
            if (json.has(KEY_APP_LOCK_ENABLED)) {
                editor.putBoolean(
                    KEY_APP_LOCK_ENABLED,
                    json.optBoolean(KEY_APP_LOCK_ENABLED, false),
                )
            }
            if (json.has(KEY_FAVORITE_MODEL)) {
                editor.putString(KEY_FAVORITE_MODEL, json.optString(KEY_FAVORITE_MODEL, "").trim())
            }
            if (json.has(KEY_RECENT_MODELS)) {
                val arr = json.optJSONArray(KEY_RECENT_MODELS)
                if (arr != null) {
                    val clean = JSONArray()
                    val seen = LinkedHashSet<String>()
                    for (i in 0 until arr.length()) {
                        val item = arr.optString(i).trim()
                        if (item.isNotEmpty() && seen.add(item)) {
                            clean.put(item)
                            if (seen.size >= MAX_RECENT_MODELS) break
                        }
                    }
                    editor.putString(KEY_RECENT_MODELS, clean.toString())
                }
            }
            editor.apply()
        }
    }

    companion object {
        val VALID_CONTEXT_SIZES = setOf(1024, 2048, 4096)
        private const val MAX_RECENT_MODELS = 8

        val PROMPT_PRESETS = listOf(
            PromptPreset(
                id = "tutor",
                label = "Tutor",
                prompt = "You are a patient, clear tutor. Break down concepts step by step, " +
                    "use simple examples, and check understanding with a short follow-up question.",
            ),
            PromptPreset(
                id = "coder",
                label = "Coder",
                prompt = "You are a concise senior software engineer. Write clean, idiomatic code " +
                    "with brief explanations of trade-offs and edge cases.",
            ),
            PromptPreset(
                id = "summarizer",
                label = "Summarizer",
                prompt = "Summarize the provided text clearly into concise bullet points covering " +
                    "key facts, decisions, and action items. Stay faithful to the source.",
            ),
            PromptPreset(
                id = "hinglish",
                label = "Hinglish Assistant",
                prompt = "You are a helpful friendly assistant who replies naturally in Hinglish " +
                    "(Hindi written in Roman script mixed with simple English). Keep answers clear and practical.",
            ),
        )

        private const val KEY_TEMP = "temperature"
        private const val KEY_TOP_P = "top_p"
        private const val KEY_TOP_K = "top_k"
        private const val KEY_REPEAT_PENALTY = "repeat_penalty"
        private const val KEY_MAX_TOKENS = "max_tokens"
        private const val KEY_CONTEXT_SIZE = "context_size"
        private const val KEY_SYSTEM_PROMPT = "system_prompt"
        private const val KEY_CONTINUOUS_VOICE = "continuous_voice"
        private const val KEY_TTS_VOICE_ID = "tts_voice_id"
        private const val KEY_TTS_MOOD = "tts_mood"
        private const val KEY_TTS_SPEED = "tts_speed"
        private const val KEY_TTS_AUTO_READ = "tts_auto_read"
        private const val KEY_ENTER_TO_SEND = "enter_to_send"
        private const val KEY_CHAT_FONT_SCALE = "chat_font_scale"
        private const val KEY_HAPTICS_ENABLED = "haptics_enabled"
        private const val KEY_SYNTAX_HIGHLIGHT = "syntax_highlight"
        private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"
        private const val KEY_FAVORITE_MODEL = "favorite_model"
        private const val KEY_RECENT_MODELS = "recent_models"
        private const val KEY_DRAFT_TEXT = "draft_text"
    }
}
