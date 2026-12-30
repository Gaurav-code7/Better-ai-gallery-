package com.localmind.app.skills

import android.content.Context
import kotlin.math.pow

/**
 * Performs offline arithmetic for expressions like "5 + 3", "12 * 4", or "add 5 and 3".
 */
class CalculatorSkill : Skill {

    override val id = "calc"
    override val displayName = "Calculator"
    override val description = "Quick arithmetic fully on-device"
    override val example = "/calc 12.5 * 4"
    override val connectivity = SkillConnectivity.OFFLINE
    override val keywords = listOf("calculate", "compute", "add", "subtract", "multiply", "divide")

    override suspend fun execute(context: Context, input: String): SkillResult {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) {
            return SkillResult(false, displayName, "Enter an expression, e.g. `/calc 12 * 4` or `add 5 and 3`.")
        }

        val parsed = parseBinary(trimmed)
            ?: return SkillResult(false, displayName, "Could not parse expression: `$trimmed`. Try `5 + 3` or `divide 10 by 2`.")

        val (op, a, b) = parsed
        val result = when (op) {
            "+" -> a + b
            "-" -> a - b
            "*" -> a * b
            "/" -> {
                if (b == 0.0) return SkillResult(false, displayName, "Cannot divide by zero.")
                a / b
            }
            "%" -> {
                if (b == 0.0) return SkillResult(false, displayName, "Cannot modulo by zero.")
                a % b
            }
            "^" -> a.pow(b)
            else -> return SkillResult(false, displayName, "Unsupported operator: `$op`")
        }

        return SkillResult(
            ok = true,
            title = displayName,
            content = "**Result:** `${formatNumber(a)} $op ${formatNumber(b)} = ${formatNumber(result)}`",
        )
    }

    internal fun parseBinary(input: String): Triple<String, Double, Double>? {
        val exprMatch = Regex("^\\s*(-?\\d+(?:\\.\\d+)?)\\s*([+\\-*/%^])\\s*(-?\\d+(?:\\.\\d+)?)\\s*$")
            .matchEntire(input)
        if (exprMatch != null) {
            val a = exprMatch.groupValues[1].toDoubleOrNull() ?: return null
            val op = exprMatch.groupValues[2]
            val b = exprMatch.groupValues[3].toDoubleOrNull() ?: return null
            return Triple(op, a, b)
        }

        val lower = input.lowercase()
        val op = when {
            lower.contains("add") || lower.contains("plus") -> "+"
            lower.contains("subtract") || lower.contains("minus") -> "-"
            lower.contains("multiply") || lower.contains("times") -> "*"
            lower.contains("divide") -> "/"
            lower.contains("mod") -> "%"
            lower.contains("power") -> "^"
            else -> return null
        }

        val numbers = Regex("-?\\d+(?:\\.\\d+)?").findAll(input)
            .mapNotNull { it.value.toDoubleOrNull() }
            .toList()
        if (numbers.size < 2) return null
        return Triple(op, numbers[0], numbers[1])
    }

    private fun formatNumber(value: Double): String =
        if (value == value.toLong().toDouble()) value.toLong().toString()
        else value.toBigDecimal().stripTrailingZeros().toPlainString()
}