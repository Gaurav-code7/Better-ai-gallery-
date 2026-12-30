package com.localmind.app.skills

import android.content.Context
import java.util.Locale

/**
 * Offline unit and approximate static currency converter skill
 * (`/convert 10 km to miles`, `/convert 100 usd to inr`, `/convert 37 c to f`).
 */
class ConvertSkill : Skill {

    override val id = "convert"
    override val displayName = "Unit Converter"
    override val description = "Convert length, weight, temp, volume, data, or approx currency offline"
    override val example = "/convert 10 km to miles"
    override val connectivity = SkillConnectivity.OFFLINE
    override val keywords = listOf("convert", "to miles", "to km", "to kg", "to inr", "to usd")

    override suspend fun execute(context: Context, input: String): SkillResult {
        val trimmed = input.trim()
        val match = PATTERN.matchEntire(trimmed)
            ?: return SkillResult(
                ok = false,
                title = displayName,
                content = USAGE,
            )

        val value = match.groupValues[1].toDoubleOrNull()
            ?: return SkillResult(false, displayName, "Could not parse number.\n\n$USAGE")
        val rawFrom = match.groupValues[2].lowercase(Locale.US)
        val rawTo = match.groupValues[3].lowercase(Locale.US)

        val from = normalizeUnit(rawFrom)
        val to = normalizeUnit(rawTo)

        if (from in TEMP_UNITS && to in TEMP_UNITS) {
            val out = convertTemp(value, from, to)
            return SkillResult(
                ok = true,
                title = displayName,
                content = "${fmt(value)} ${from.uppercase(Locale.US)} = **${fmt(out)} ${to.uppercase(Locale.US)}**",
            )
        }

        val length = tryLinear(value, from, to, LENGTH_TO_M)
        if (length != null) return formatLinear(value, from, length, to)

        val weight = tryLinear(value, from, to, WEIGHT_TO_G)
        if (weight != null) return formatLinear(value, from, weight, to)

        val volume = tryLinear(value, from, to, VOLUME_TO_ML)
        if (volume != null) return formatLinear(value, from, volume, to)

        val data = tryLinear(value, from, to, DATA_TO_BYTES)
        if (data != null) return formatLinear(value, from, data, to)

        val currency = tryLinear(value, from, to, CURRENCY_TO_USD)
        if (currency != null) {
            val fCode = from.uppercase(Locale.US)
            val tCode = to.uppercase(Locale.US)
            return SkillResult(
                ok = true,
                title = displayName,
                content = "${fmt(value)} $fCode ≈ **${fmt(currency)} $tCode**\n\n" +
                    "_Uses approximate offline rates; verify online before financial use._",
            )
        }

        return SkillResult(
            ok = false,
            title = displayName,
            content = "Cannot convert `$rawFrom` to `$rawTo` (unknown or incompatible units).\n\n$USAGE",
        )
    }

    private fun tryLinear(
        value: Double,
        from: String,
        to: String,
        table: Map<String, Double>,
    ): Double? {
        val fromFactor = table[from] ?: return null
        val toFactor = table[to] ?: return null
        return (value * fromFactor) / toFactor
    }

    private fun formatLinear(
        inputVal: Double,
        from: String,
        outVal: Double,
        to: String,
    ): SkillResult = SkillResult(
        ok = true,
        title = displayName,
        content = "${fmt(inputVal)} $from = **${fmt(outVal)} $to**",
    )

    private fun convertTemp(value: Double, from: String, to: String): Double {
        if (from == to) return value
        val celsius = when (from) {
            "c" -> value
            "f" -> (value - 32.0) * 5.0 / 9.0
            "k" -> value - 273.15
            else -> value
        }
        return when (to) {
            "c" -> celsius
            "f" -> celsius * 9.0 / 5.0 + 32.0
            "k" -> celsius + 273.15
            else -> celsius
        }
    }

    private fun normalizeUnit(u: String): String = UNIT_ALIASES[u] ?: u

    private fun fmt(v: Double): String {
        val abs = kotlin.math.abs(v)
        val raw = when {
            abs == 0.0 -> "0"
            abs >= 1000.0 -> String.format(Locale.US, "%.2f", v)
            abs >= 1.0 -> String.format(Locale.US, "%.4f", v)
            else -> String.format(Locale.US, "%.6f", v)
        }
        return if (raw.contains('.')) raw.trimEnd('0').trimEnd('.') else raw
    }

    companion object {
        private val PATTERN = Regex(
            "^([+-]?\\d+(?:\\.\\d+)?)\\s*([a-zA-Z]+)\\s+(?:to|in)\\s+([a-zA-Z]+)$",
            RegexOption.IGNORE_CASE,
        )

        private const val USAGE = "Usage: `/convert <value> <from> to <to>`\n" +
            "Examples:\n" +
            "- `/convert 10 km to miles`\n" +
            "- `/convert 75 kg to lb`\n" +
            "- `/convert 37 c to f`\n" +
            "- `/convert 2 gb to mb`\n" +
            "- `/convert 50 usd to inr` _(approx offline rates)_"

        private val TEMP_UNITS = setOf("c", "f", "k")

        private val UNIT_ALIASES = mapOf(
            "inch" to "in", "inches" to "in",
            "foot" to "ft", "feet" to "ft",
            "yard" to "yd", "yards" to "yd",
            "mile" to "mi", "miles" to "mi",
            "meter" to "m", "meters" to "m", "metre" to "m", "metres" to "m",
            "kilometer" to "km", "kilometers" to "km", "kilometre" to "km", "kilometres" to "km",
            "centimeter" to "cm", "centimeters" to "cm",
            "millimeter" to "mm", "millimeters" to "mm",
            "gram" to "g", "grams" to "g",
            "kilogram" to "kg", "kilograms" to "kg", "kgs" to "kg",
            "milligram" to "mg", "milligrams" to "mg",
            "ounce" to "oz", "ounces" to "oz",
            "pound" to "lb", "pounds" to "lb", "lbs" to "lb",
            "celsius" to "c", "degc" to "c",
            "fahrenheit" to "f", "degf" to "f",
            "kelvin" to "k",
            "liter" to "l", "liters" to "l", "litre" to "l", "litres" to "l",
            "gallon" to "gal", "gallons" to "gal",
            "cups" to "cup",
            "byte" to "b", "bytes" to "b",
            "rupee" to "inr", "rupees" to "inr", "rs" to "inr",
            "dollar" to "usd", "dollars" to "usd",
            "euro" to "eur", "euros" to "eur",
            "yen" to "jpy",
        )

        private val LENGTH_TO_M = mapOf(
            "mm" to 0.001,
            "cm" to 0.01,
            "m" to 1.0,
            "km" to 1000.0,
            "in" to 0.0254,
            "ft" to 0.3048,
            "yd" to 0.9144,
            "mi" to 1609.344,
        )

        private val WEIGHT_TO_G = mapOf(
            "mg" to 0.001,
            "g" to 1.0,
            "kg" to 1000.0,
            "oz" to 28.349523125,
            "lb" to 453.59237,
        )

        private val VOLUME_TO_ML = mapOf(
            "ml" to 1.0,
            "l" to 1000.0,
            "cup" to 236.5882365,
            "gal" to 3785.411784,
        )

        private val DATA_TO_BYTES = mapOf(
            "b" to 1.0,
            "kb" to 1024.0,
            "mb" to 1024.0 * 1024.0,
            "gb" to 1024.0 * 1024.0 * 1024.0,
            "tb" to 1024.0 * 1024.0 * 1024.0 * 1024.0,
        )

        // Approximate static offline rates relative to 1 USD.
        private val CURRENCY_TO_USD = mapOf(
            "usd" to 1.0,
            "eur" to 1.08,
            "gbp" to 1.27,
            "inr" to 0.0119,
            "jpy" to 0.0066,
            "aud" to 0.65,
            "cad" to 0.72,
        )
    }
}
