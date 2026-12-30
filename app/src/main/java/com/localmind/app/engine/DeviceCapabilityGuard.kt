package com.localmind.app.engine

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import java.io.File
import java.util.Locale

data class CapabilityCheck(
    val capable: Boolean,
    val title: String,
    val message: String,
)

/** Rough RAM safety bucket for showing a color indicator on the model card. */
enum class RamLevel {
    GOOD,
    TIGHT,
    CRITICAL,
}

/**
 * Checks whether the current device and loaded model have enough RAM / CPU /
 * battery / thermal headroom before enabling heavy features like Continuous
 * Voice Conversation, syntax highlighting, or a large context window.
 *
 * Warnings are emitted only when the device would genuinely be impacted.
 */
object DeviceCapabilityGuard {

    private const val GB = 1L shl 30
    private const val MB = 1L shl 20
    private const val MIN_CORES_VOICE = 4
    private const val MIN_TOTAL_RAM_VOICE = 5L * GB
    private const val MIN_FREE_RAM_HEADROOM = 1200L * MB // ~1.2 GB headroom
    private const val LARGE_MODEL_BYTES = 2_500_000_000L // ~2.5 GB
    private const val LOW_BATTERY_PERCENT = 15
    private const val THERMAL_MODERATE_API29 = 2 // PowerManager.THERMAL_STATUS_MODERATE

    fun checkContinuousVoice(
        context: Context,
        modelPath: String?,
    ): CapabilityCheck {
        val mem = memInfo(context)
        val totalRam = mem.totalMem
        val freeRam = mem.availMem
        val cores = Runtime.getRuntime().availableProcessors()
        val modelBytes = modelPath?.let { File(it).takeIf(File::exists)?.length() } ?: 0L

        val warnings = mutableListOf<String>()
        if (cores < MIN_CORES_VOICE) {
            warnings += "• CPU has $cores cores ($MIN_CORES_VOICE+ recommended for real-time voice + LLM)."
        }
        if (totalRam < MIN_TOTAL_RAM_VOICE) {
            warnings += "• Device has ${fmt(totalRam)} RAM (6 GB+ recommended to run LLM + STT + TTS together)."
        }
        if (freeRam < MIN_FREE_RAM_HEADROOM) {
            warnings += "• Only ${fmt(freeRam)} RAM is currently free; the app may lag or close."
        }
        if (modelBytes > LARGE_MODEL_BYTES) {
            warnings += "• Current model (${fmt(modelBytes)}) is large for live voice chat. " +
                "A 1B–1.5B Q4_K_M model gives faster replies."
        }

        val battery = batteryLevelPercent(context)
        val charging = isCharging(context)
        if (battery in 0 until LOW_BATTERY_PERCENT && !charging) {
            warnings += "• Battery is at $battery% and not charging; live voice drains power quickly."
        }
        val thermal = thermalStatus(context)
        if (thermal >= THERMAL_MODERATE_API29) {
            warnings += "• Device is warm (${thermalLabel(thermal)}); live voice may throttle or heat further."
        }

        return if (warnings.isEmpty()) {
            CapabilityCheck(
                capable = true,
                title = "Live Voice Chat",
                message = "",
            )
        } else {
            CapabilityCheck(
                capable = false,
                title = "Device may struggle with Live Voice Chat",
                message = buildString {
                    append("Continuous Voice Mode runs Speech-to-Text, the local LLM, and TTS together:\n\n")
                    warnings.forEach { append("$it\n") }
                    append("\nYou can still enable it, or keep it off to avoid lag and memory crashes.")
                },
            )
        }
    }

    fun checkContextSize(context: Context, requestedCtx: Int): CapabilityCheck {
        if (requestedCtx <= 2048) {
            return CapabilityCheck(true, "", "")
        }
        val mem = memInfo(context)
        if (mem.availMem < 2L * GB || mem.totalMem < 6L * GB) {
            return CapabilityCheck(
                capable = false,
                title = "Large context window warning",
                message = "A $requestedCtx-token context needs extra RAM (${fmt(mem.availMem)} free). " +
                    "On this device, 1024 or 2048 is safer and faster.",
            )
        }
        return CapabilityCheck(true, "", "")
    }

    /** True on phones with < 5 GB total RAM or fewer than 4 CPU cores. */
    fun isLowCapabilityDevice(context: Context): Boolean {
        val mem = memInfo(context)
        val cores = Runtime.getRuntime().availableProcessors()
        return mem.totalMem < MIN_TOTAL_RAM_VOICE || cores < MIN_CORES_VOICE
    }

    /** True when Android Battery Saver / Power Save mode is active. */
    fun isPowerSaveActive(context: Context): Boolean = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isPowerSaveMode == true
    }.getOrDefault(false)

    /** Returns 0..100 battery percentage, or -1 if unavailable. */
    fun batteryLevelPercent(context: Context): Int = runCatching {
        val intent = context.applicationContext
            .registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return@runCatching -1
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) -1 else (level * 100) / scale
    }.getOrDefault(-1)

    /** True if the device is currently plugged in / charging / full. */
    fun isCharging(context: Context): Boolean = runCatching {
        val intent = context.applicationContext
            .registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return@runCatching false
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }.getOrDefault(false)

    /**
     * Returns Android thermal status integer (API 29+), or 0 (`THERMAL_STATUS_NONE`)
     * on older API levels or if unavailable.
     */
    fun thermalStatus(context: Context): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        return runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.currentThermalStatus ?: 0
        }.getOrDefault(0)
    }

    /**
     * Silent (`capable = true, message = ""`) when battery >= 15% (or charging),
     * thermal status is below MODERATE, and power save mode is off.
     */
    fun checkBatteryAndThermal(context: Context): CapabilityCheck {
        val battery = batteryLevelPercent(context)
        val charging = isCharging(context)
        val thermal = thermalStatus(context)
        val powerSave = isPowerSaveActive(context)

        val reasons = mutableListOf<String>()
        if (battery in 0 until LOW_BATTERY_PERCENT && !charging) {
            reasons += "Low battery ($battery%, not charging)"
        }
        if (thermal >= THERMAL_MODERATE_API29) {
            reasons += "Device thermal status is ${thermalLabel(thermal)}"
        }
        if (powerSave) {
            reasons += "Power Save mode is active"
        }

        if (reasons.isEmpty()) {
            return CapabilityCheck(capable = true, title = "", message = "")
        }

        return CapabilityCheck(
            capable = false,
            title = "Battery / Thermal Guard",
            message = reasons.joinToString("; ") +
                ". LocalMind will use fewer CPU threads to reduce heat and battery drain.",
        )
    }

    /**
     * Throttles thread count down (up to 2) when running on low battery while
     * discharging, moderate+ thermal pressure, or Power Save mode.
     */
    fun effectiveThreads(
        context: Context,
        requested: Int = LlamaEngine.recommendedThreads(),
    ): Int {
        val safeRequested = requested.coerceAtLeast(1)
        val battery = batteryLevelPercent(context)
        val lowBatDischarging = battery in 0 until LOW_BATTERY_PERCENT && !isCharging(context)
        val hot = thermalStatus(context) >= THERMAL_MODERATE_API29
        val powerSave = isPowerSaveActive(context)
        return if (lowBatDischarging || hot || powerSave) {
            minOf(safeRequested, 2)
        } else {
            safeRequested
        }
    }

    /**
     * Checks whether offline syntax highlighting is safe to enable by default.
     * Warns only if total RAM < 5 GB or free RAM headroom < 1.2 GB.
     */
    fun checkSyntaxHighlighting(context: Context): CapabilityCheck {
        val mem = memInfo(context)
        return if (mem.totalMem < MIN_TOTAL_RAM_VOICE || mem.availMem < MIN_FREE_RAM_HEADROOM) {
            CapabilityCheck(
                capable = false,
                title = "Syntax highlighting on low RAM",
                message = "Syntax highlighting adds extra WebView memory and CPU work " +
                    "(${fmt(mem.availMem)} free of ${fmt(mem.totalMem)}). " +
                    "It is off by default on this device to keep scrolling smooth.",
            )
        } else {
            CapabilityCheck(capable = true, title = "", message = "")
        }
    }

    /**
     * Warns when shared text is likely to consume more than 65% of the active
     * context window, or is very large on a low-RAM phone.
     */
    fun checkSharedTextSize(
        context: Context,
        charCount: Int,
        ctxTokens: Int,
    ): CapabilityCheck {
        if (charCount <= 0) return CapabilityCheck(true, "", "")
        val safeCtx = ctxTokens.coerceAtLeast(512)
        val estTokens = charCount / 4
        val threshold = (safeCtx * 65) / 100
        val lowCap = isLowCapabilityDevice(context)

        return when {
            estTokens > threshold -> CapabilityCheck(
                capable = false,
                title = "Shared text is long for current context",
                message = "This text is roughly $estTokens tokens, over 65% of the " +
                    "$safeCtx-token context window. Consider trimming it or summarizing in parts.",
            )
            lowCap && estTokens > 1000 -> CapabilityCheck(
                capable = false,
                title = "Large shared text on constrained device",
                message = "Processing ~$estTokens tokens on this device may take longer or use extra RAM.",
            )
            else -> CapabilityCheck(capable = true, title = "", message = "")
        }
    }

    /** Classifies remaining RAM headroom after accounting for [modelBytes]. */
    fun ramHeadroomLevel(context: Context, modelBytes: Long): RamLevel {
        val mem = memInfo(context)
        val estimatedFootprint = (modelBytes.coerceAtLeast(0L) * 12L) / 10L + 400L * MB
        val headroom = mem.availMem - estimatedFootprint
        return when {
            headroom >= 1200L * MB && mem.totalMem >= MIN_TOTAL_RAM_VOICE -> RamLevel.GOOD
            headroom >= 400L * MB -> RamLevel.TIGHT
            else -> RamLevel.CRITICAL
        }
    }

    private fun thermalLabel(status: Int): String = when (status) {
        1 -> "light"
        2 -> "moderate"
        3 -> "severe"
        4 -> "critical"
        5 -> "emergency"
        6 -> "shutdown"
        else -> "normal"
    }

    private fun memInfo(context: Context): ActivityManager.MemoryInfo {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    }

    private fun fmt(bytes: Long): String = when {
        bytes >= GB -> String.format(Locale.US, "%.1f GB", bytes / GB.toDouble())
        bytes >= MB -> String.format(Locale.US, "%.0f MB", bytes / MB.toDouble())
        else -> "$bytes B"
    }
}
