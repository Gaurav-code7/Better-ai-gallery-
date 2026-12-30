package com.localmind.app.skills

import android.content.Context

/** Whether a skill can run fully on-device or requires an active internet connection. */
enum class SkillConnectivity {
    OFFLINE,
    ONLINE,
}

/** Structured outcome returned by every skill execution. */
data class SkillResult(
    val ok: Boolean,
    val title: String,
    val content: String,
    val offlineBlocked: Boolean = false,
)

/**
 * Contract for a built-in LocalMind skill.
 *
 * Offline skills always run locally. Online skills are automatically disabled
 * in the UI and blocked by [SkillManager] when no validated internet connection
 * is available.
 */
interface Skill {
    val id: String
    val displayName: String
    val description: String
    val example: String
    val connectivity: SkillConnectivity
    val keywords: List<String>

    suspend fun execute(context: Context, input: String): SkillResult
}