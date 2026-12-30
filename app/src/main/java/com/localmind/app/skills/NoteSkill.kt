package com.localmind.app.skills

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Offline skill to save or delete private local notes (`/note <text>`,
 * `/note delete <id>`).
 */
class NoteSkill(
    private val notesDb: NotesDb,
) : Skill {

    override val id = "note"
    override val displayName = "Quick Note"
    override val description = "Save a private offline note locally"
    override val example = "/note Buy milk tomorrow"
    override val connectivity = SkillConnectivity.OFFLINE
    override val keywords = listOf("save note", "take note", "add note", "remember this")

    override suspend fun execute(context: Context, input: String): SkillResult {
        val text = input.trim()
        if (text.isEmpty()) {
            return SkillResult(
                ok = false,
                title = displayName,
                content = "Usage: `/note <text>` to save, or `/note delete <id>` to remove a note.",
            )
        }

        val deleteMatch = DELETE_REGEX.matchEntire(text)
        if (deleteMatch != null) {
            val id = deleteMatch.groupValues[1].toLongOrNull()
                ?: return SkillResult(false, displayName, "Please provide a valid numeric note ID.")
            val removed = notesDb.deleteNote(id)
            return if (removed) {
                SkillResult(true, displayName, "Deleted note `#$id`.")
            } else {
                SkillResult(false, displayName, "Note `#$id` was not found.")
            }
        }

        val newId = notesDb.addNote(text)
        return if (newId > 0L) {
            SkillResult(true, displayName, "Saved private note `#$newId`: $text")
        } else {
            SkillResult(false, displayName, "Could not save note. Please try again.")
        }
    }

    companion object {
        private val DELETE_REGEX = Regex("^(?:delete|del|rm)\\s+#?(\\d+)$", RegexOption.IGNORE_CASE)
    }
}

/**
 * Offline skill to list or clear locally saved notes (`/notes`, `/notes clear`).
 */
class NotesListSkill(
    private val notesDb: NotesDb,
) : Skill {

    override val id = "notes"
    override val displayName = "Saved Notes"
    override val description = "List or clear your private offline notes"
    override val example = "/notes"
    override val connectivity = SkillConnectivity.OFFLINE
    override val keywords = listOf("my notes", "list notes", "show notes", "saved notes")

    override suspend fun execute(context: Context, input: String): SkillResult {
        val arg = input.trim()
        if (arg.equals("clear", ignoreCase = true)) {
            notesDb.clearAll()
            return SkillResult(true, displayName, "All offline notes have been cleared.")
        }

        val notes = notesDb.listNotes(limit = 50)
        if (notes.isEmpty()) {
            return SkillResult(
                ok = true,
                title = displayName,
                content = "No offline notes saved yet. Add one with `/note <text>`.",
            )
        }

        val fmt = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())
        val body = buildString {
            append("**Saved Offline Notes (${notes.size})**\n")
            for (note in notes) {
                val ts = fmt.format(Date(note.createdAt))
                append("- `#${note.id}` ($ts) — ${note.content}\n")
            }
            append("\nDelete one with `/note delete <id>` or clear all with `/notes clear`.")
        }
        return SkillResult(true, displayName, body)
    }
}
