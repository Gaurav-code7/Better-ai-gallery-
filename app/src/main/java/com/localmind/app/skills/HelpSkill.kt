package com.localmind.app.skills

import android.content.Context

/**
 * Lists all registered skills dynamically with their offline/online badge.
 */
class HelpSkill(
    private val skillsProvider: () -> List<Skill> = { emptyList() },
) : Skill {

    override val id = "help"
    override val displayName = "Skills Help"
    override val description = "List available offline and online skills"
    override val example = "/help"
    override val connectivity = SkillConnectivity.OFFLINE
    override val keywords = listOf("list skills", "show skills", "help skills")

    override suspend fun execute(context: Context, input: String): SkillResult {
        val list = skillsProvider()
        val text = buildString {
            append("**Available Skills**\n")
            for (skill in list) {
                val badge = if (skill.connectivity == SkillConnectivity.OFFLINE) "OFFLINE" else "ONLINE"
                append("- `/${skill.id}` (**$badge**) — ${skill.description} (e.g. `${skill.example}`)\n")
            }
        }.trimEnd()
        return SkillResult(ok = true, title = displayName, content = text)
    }
}