package com.localmind.app.skills

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Opens a web search in the device browser. Requires an active internet connection.
 */
class SearchSkill : Skill {

    override val id = "search"
    override val displayName = "Web Search"
    override val description = "Open a search query in your browser"
    override val example = "/search llama.cpp android"
    override val connectivity = SkillConnectivity.ONLINE
    override val keywords = listOf("search for", "google", "look up", "web search")

    override suspend fun execute(context: Context, input: String): SkillResult {
        val query = extractQuery(input)
        if (query.isBlank()) {
            return SkillResult(false, displayName, "Enter a search query, e.g. `/search llama.cpp`.")
        }

        val uri = Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) {
            return SkillResult(false, displayName, "No browser app found to open search results.")
        }

        context.startActivity(intent)
        return SkillResult(
            ok = true,
            title = displayName,
            content = "Opened web search for **$query**.",
        )
    }

    private fun extractQuery(input: String): String {
        var q = input.trim()
        for (kw in keywords) {
            q = q.replace(kw, "", ignoreCase = true)
        }
        return q.trim()
    }
}