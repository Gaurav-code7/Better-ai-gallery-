package com.localmind.app.skills

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

/** A single offline note stored locally in SQLite. */
data class NoteEntry(
    val id: Long,
    val content: String,
    val createdAt: Long,
)

/**
 * Thread-safe, zero-dependency SQLite store for LocalMind's `/note` and
 * `/notes` offline skills.
 */
class NotesDb(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION,
) {

    private val lock = Any()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_NOTES (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_CONTENT TEXT NOT NULL,
                $COL_CREATED_AT INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 schema; future migrations go here cleanly.
    }

    fun addNote(text: String): Long {
        val clean = text.trim()
        if (clean.isEmpty()) return -1L
        return synchronized(lock) {
            val values = ContentValues().apply {
                put(COL_CONTENT, clean)
                put(COL_CREATED_AT, System.currentTimeMillis())
            }
            writableDatabase.insert(TABLE_NOTES, null, values)
        }
    }

    fun listNotes(limit: Int = 50): List<NoteEntry> {
        val safeLimit = limit.coerceIn(1, 500)
        return synchronized(lock) {
            buildList {
                readableDatabase.query(
                    TABLE_NOTES,
                    arrayOf(COL_ID, COL_CONTENT, COL_CREATED_AT),
                    null,
                    null,
                    null,
                    null,
                    "$COL_ID DESC",
                    safeLimit.toString(),
                ).use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(COL_ID)
                    val contentIdx = cursor.getColumnIndexOrThrow(COL_CONTENT)
                    val tsIdx = cursor.getColumnIndexOrThrow(COL_CREATED_AT)
                    while (cursor.moveToNext()) {
                        add(
                            NoteEntry(
                                id = cursor.getLong(idIdx),
                                content = cursor.getString(contentIdx),
                                createdAt = cursor.getLong(tsIdx),
                            ),
                        )
                    }
                }
            }
        }
    }

    fun deleteNote(id: Long): Boolean = synchronized(lock) {
        writableDatabase.delete(TABLE_NOTES, "$COL_ID = ?", arrayOf(id.toString())) > 0
    }

    fun clearAll() {
        synchronized(lock) {
            writableDatabase.delete(TABLE_NOTES, null, null)
        }
    }

    fun exportNotesJson(): JSONArray {
        val arr = JSONArray()
        for (note in listNotes(limit = 500).asReversed()) {
            arr.put(
                JSONObject()
                    .put(JSON_CONTENT, note.content)
                    .put(JSON_CREATED_AT, note.createdAt),
            )
        }
        return arr
    }

    fun importNotesJson(arr: JSONArray): Int = synchronized(lock) {
        val db = writableDatabase
        var count = 0
        db.beginTransaction()
        try {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val content = obj.optString(JSON_CONTENT, "").trim()
                if (content.isEmpty()) continue
                val createdAt = obj.optLong(JSON_CREATED_AT, System.currentTimeMillis())
                    .takeIf { it > 0L } ?: System.currentTimeMillis()
                val values = ContentValues().apply {
                    put(COL_CONTENT, content)
                    put(COL_CREATED_AT, createdAt)
                }
                if (db.insert(TABLE_NOTES, null, values) != -1L) {
                    count++
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        count
    }

    companion object {
        private const val DB_NAME = "localmind_notes.db"
        private const val DB_VERSION = 1
        private const val TABLE_NOTES = "notes"
        private const val COL_ID = "id"
        private const val COL_CONTENT = "content"
        private const val COL_CREATED_AT = "created_at"
        private const val JSON_CONTENT = "content"
        private const val JSON_CREATED_AT = "createdAt"
    }
}
