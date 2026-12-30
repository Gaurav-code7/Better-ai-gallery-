package com.localmind.app.skills

/**
 * Routing mode for [SkillMediator].
 * - [AUTO]: runs matched skills automatically.
 * - [MANUAL]: only runs when the user explicitly prefixes `/skillId`.
 * - [PROMPT]: returns a confirmation request before running a matched skill.
 */
enum class MediatorMode { AUTO, MANUAL, PROMPT }

data class MediatorMatch(
    val skill: Skill,
    val input: String,
    val needsConfirmation: Boolean = false,
)

/**
 * Lightweight keyword/command router that maps user prompts to registered skills.
 */
class SkillMediator(private val skillManager: SkillManager) {

    var mode: MediatorMode = MediatorMode.AUTO

    /** Returns a matching skill for [input], or null when the prompt should go to the LLM. */
    fun match(input: String): MediatorMatch? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null

        // Explicit slash command works in every mode: "/calc 5 + 3" or "/weather Delhi"
        if (trimmed.startsWith("/")) {
            val parts = trimmed.removePrefix("/").split(Regex("\\s+"), limit = 2)
            val id = parts.firstOrNull()?.lowercase() ?: return null
            val arg = parts.getOrNull(1).orEmpty().trim()
            val skill = skillManager.getSkill(id) ?: return null
            return MediatorMatch(skill = skill, input = arg)
        }

        if (mode == MediatorMode.MANUAL) return null

        val lower = trimmed.lowercase()
        val matched = skillManager.allSkills().firstOrNull { skill ->
            skill.keywords.any { kw ->
                if (kw.contains(' ')) lower.contains(kw)
                else Regex("\\b${Regex.escape(kw)}\\b").containsMatchIn(lower)
            }
        } ?: return null

        return MediatorMatch(
            skill = matched,
            input = trimmed,
            needsConfirmation = (mode == MediatorMode.PROMPT),
        )
    }

    suspend fun execute(match: MediatorMatch, isOnline: Boolean): SkillResult =
        skillManager.execute(match.skill.id, match.input, isOnline)
}