package com.localmind.app.skills

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Fetches live weather from wttr.in. Requires an active internet connection.
 */
class WeatherSkill : Skill {

    override val id = "weather"
    override val displayName = "Weather"
    override val description = "Live weather via wttr.in"
    override val example = "/weather Delhi"
    override val connectivity = SkillConnectivity.ONLINE
    override val keywords = listOf("weather in", "weather for", "temperature in", "forecast for")

    override suspend fun execute(context: Context, input: String): SkillResult {
        val location = extractLocation(input)
        if (location.isBlank()) {
            return SkillResult(false, displayName, "Enter a city name, e.g. `/weather Delhi`.")
        }

        return withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(location, "UTF-8")
            val conn = (URL("https://wttr.in/$encoded?format=j1").openConnection() as HttpURLConnection)
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = 5000
                conn.readTimeout = 5000
                conn.setRequestProperty("User-Agent", "LocalMind-Android")

                val code = conn.responseCode
                if (code !in 200..299) {
                    return@withContext SkillResult(false, displayName, "Weather service returned HTTP $code.")
                }

                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val root = JSONObject(body)
                val current = root.getJSONArray("current_condition").getJSONObject(0)
                val tempC = current.optString("temp_C", "?")
                val feelsC = current.optString("FeelsLikeC", tempC)
                val humidity = current.optString("humidity", "?")
                val wind = current.optString("windspeedKmph", "?")
                val desc = current.optJSONArray("weatherDesc")
                    ?.optJSONObject(0)
                    ?.optString("value", "")
                    .orEmpty()

                val summary = buildString {
                    append("**Weather in $location**\n")
                    if (desc.isNotBlank()) append("- **Condition:** $desc\n")
                    append("- **Temp:** ${tempC}°C (feels like ${feelsC}°C)\n")
                    append("- **Humidity:** ${humidity}% · **Wind:** ${wind} km/h")
                }
                SkillResult(ok = true, title = displayName, content = summary)
            } finally {
                conn.disconnect()
            }
        }
    }

    private fun extractLocation(input: String): String {
        val trimmed = input.trim()
        val lower = trimmed.lowercase()
        for (kw in keywords) {
            val idx = lower.indexOf(kw)
            if (idx >= 0) return trimmed.substring(idx + kw.length).trim()
        }
        return trimmed.replaceFirst(Regex("(?i)^weather\\s*"), "").trim()
    }
}