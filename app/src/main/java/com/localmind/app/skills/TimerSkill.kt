package com.localmind.app.skills

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import java.util.Locale

/**
 * Offline skill to start a countdown timer via Android's Clock app
 * (`/timer 5m Tea`, `/timer 1m30s`, `/timer 2h`).
 */
class TimerSkill : Skill {

    override val id = "timer"
    override val displayName = "Timer"
    override val description = "Start a countdown timer in your Clock app"
    override val example = "/timer 5m Tea"
    override val connectivity = SkillConnectivity.OFFLINE
    override val keywords = listOf("set timer", "start timer", "countdown", "remind in")

    override suspend fun execute(context: Context, input: String): SkillResult {
        val text = input.trim()
        if (text.isEmpty()) {
            return SkillResult(false, displayName, USAGE)
        }

        val parsed = parseDurationAndLabel(text)
            ?: return SkillResult(false, displayName, "Could not parse timer duration.\n\n$USAGE")

        val (totalSeconds, label) = parsed
        if (totalSeconds <= 0 || totalSeconds > MAX_TIMER_SECONDS) {
            return SkillResult(
                ok = false,
                title = displayName,
                content = "Timer duration must be between 1 second and 24 hours.",
            )
        }

        val formatted = formatDuration(totalSeconds)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, totalSeconds)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            if (label.isNotEmpty()) {
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
            }
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val launched = runCatching {
            val resolver = context.packageManager
            if (intent.resolveActivity(resolver) == null) return@runCatching false
            context.startActivity(intent)
            true
        }.getOrDefault(false)

        val suffix = if (label.isNotEmpty()) " labeled \"$label\"" else ""
        return if (launched) {
            SkillResult(
                ok = true,
                title = displayName,
                content = "Opening Clock app to start a **$formatted** timer$suffix.",
            )
        } else {
            SkillResult(
                ok = false,
                title = displayName,
                content = "No Clock app could accept the **$formatted** timer$suffix " +
                    "(or the `SET_ALARM` permission is not granted). Please set it in your Clock app.",
            )
        }
    }

    private fun parseDurationAndLabel(input: String): Pair<Int, String>? {
        val leadMatch = DURATION_PREFIX_REGEX.find(input) ?: return null
        val durationPart = leadMatch.value
        val label = input.removePrefix(durationPart).trim()

        var seconds = 0L
        var matchedAny = false
        for (m in PART_REGEX.findAll(durationPart)) {
            val amount = m.groupValues[1].toLongOrNull() ?: return null
            val unit = m.groupValues[2].lowercase(Locale.US)
            val mult = when (unit) {
                "s", "sec", "secs", "second", "seconds" -> 1L
                "m", "min", "mins", "minute", "minutes" -> 60L
                "h", "hr", "hrs", "hour", "hours" -> 3600L
                else -> return null
            }
            if (amount > MAX_TIMER_SECONDS / mult) return null
            seconds += amount * mult
            matchedAny = true
            if (seconds > MAX_TIMER_SECONDS) return null
        }

        if (!matchedAny) return null
        return seconds.toInt() to label
    }

    private fun formatDuration(totalSeconds: Int): String {
        val h = totalSeconds / 3600
        val m = (totalSeconds % 3600) / 60
        val s = totalSeconds % 60
        return buildList {
            if (h > 0) add("${h}h")
            if (m > 0) add("${m}m")
            if (s > 0 || isEmpty()) add("${s}s")
        }.joinToString(" ")
    }

    companion object {
        private const val MAX_TIMER_SECONDS = 24 * 60 * 60
        private const val USAGE = "Usage: `/timer <duration> [label]`\n" +
            "Examples: `/timer 5m Tea`, `/timer 1m30s`, `/timer 2h Focus`"

        private val PART_REGEX = Regex(
            "(\\d+)\\s*(h|hr|hrs|hour|hours|m|min|mins|minute|minutes|s|sec|secs|second|seconds)",
            RegexOption.IGNORE_CASE,
        )
        private val DURATION_PREFIX_REGEX = Regex(
            "^(?:\\d+\\s*(?:h|hr|hrs|hour|hours|m|min|mins|minute|minutes|s|sec|secs|second|seconds)\\s*)+",
            RegexOption.IGNORE_CASE,
        )
    }
}
