package com.localmind.app.engine

import android.content.Context
import com.localmind.app.skills.NotesDb
import org.json.JSONArray
import org.json.JSONObject

/** Summary returned after importing a local JSON backup. */
data class ImportSummary(
    val settingsRestored: Boolean,
    val notesImported: Int,
    val chatTurnsImported: Int,
)

/**
 * Local-only versioned JSON backup and restore for settings, offline notes,
 * and chat history. Never includes raw GGUF model files.
 */
object BackupManager {

    private const val BACKUP_VERSION = 1
    private const val KEY_VERSION = "version"
    private const val KEY_EXPORTED_AT = "exportedAt"
    private const val KEY_SETTINGS = "settings"
    private const val KEY_NOTES = "notes"
    private const val KEY_CHAT_HISTORY = "chatHistory"
    private const val KEY_ROLE = "role"
    private const val KEY_CONTENT = "content"
    private const val MAX_RESTORED_TURNS = 500

    fun exportJson(
        context: Context,
        settings: SettingsStore,
        notesDb: NotesDb,
        history: List<Turn>,
    ): String {
        val chatArr = JSONArray()
        for (turn in history) {
            if (turn.content.isBlank()) continue
            chatArr.put(
                JSONObject()
                    .put(KEY_ROLE, turn.role)
                    .put(KEY_CONTENT, turn.content),
            )
        }
        val root = JSONObject().apply {
            put(KEY_VERSION, BACKUP_VERSION)
            put(KEY_EXPORTED_AT, System.currentTimeMillis())
            put("app", context.packageName)
            put(KEY_SETTINGS, settings.exportAllSettings())
            put(KEY_NOTES, notesDb.exportNotesJson())
            put(KEY_CHAT_HISTORY, chatArr)
        }
        return root.toString(2)
    }

    /**
     * Restores settings and notes from [jsonText], returning both an
     * [ImportSummary] and the validated list of chat [Turn] entries so the
     * caller can decide whether to replace the live transcript.
     */
    fun importJson(
        jsonText: String,
        settings: SettingsStore,
        notesDb: NotesDb,
    ): Pair<ImportSummary, List<Turn>> = runCatching {
        val root = JSONObject(jsonText)
        val version = root.optInt(KEY_VERSION, -1)
        require(version in 1..BACKUP_VERSION) {
            "Unsupported backup version: $version"
        }

        var settingsRestored = false
        root.optJSONObject(KEY_SETTINGS)?.let { obj ->
            settings.importSettings(obj)
            settingsRestored = true
        }

        val notesImported = root.optJSONArray(KEY_NOTES)
            ?.let { notesDb.importNotesJson(it) }
            ?: 0

        val restoredTurns = buildList {
            val chatArr = root.optJSONArray(KEY_CHAT_HISTORY) ?: return@buildList
            val count = minOf(chatArr.length(), MAX_RESTORED_TURNS)
            for (i in 0 until count) {
                val obj = chatArr.optJSONObject(i) ?: continue
                val role = obj.optString(KEY_ROLE, "").trim().lowercase()
                val content = obj.optString(KEY_CONTENT, "")
                if (role in VALID_ROLES && content.isNotBlank()) {
                    add(Turn(role, content))
                }
            }
        }

        ImportSummary(
            settingsRestored = settingsRestored,
            notesImported = notesImported,
            chatTurnsImported = restoredTurns.size,
        ) to restoredTurns
    }.getOrDefault(
        ImportSummary(
            settingsRestored = false,
            notesImported = 0,
            chatTurnsImported = 0,
        ) to emptyList(),
    )

    private val VALID_ROLES = setOf("user", "assistant", "system")
}
