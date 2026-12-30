package com.localmind.app.engine

import android.app.ActivityManager
import android.content.Context
import java.io.File
import java.util.Locale

data class CapabilityCheck(
    val capable: Boolean,
    val title: String,
    val message: String,
)

/**
 * Checks whether the current device and loaded model have enough RAM / CPU
 * headroom before enabling heavy features like Continuous Voice Conversation
 * or a large context window.
 */
object DeviceCapabilityGuard {

    private const val GB = 1L shl 30
    private const val MIN_CORES_VOICE = 4
    private const val MIN_TOTAL_RAM_VOICE = 5L * GB
    private const val MIN_FREE_RAM_HEADROOM = 1200L * (1L shl 20) // ~1.2 GB headroom
    private const val LARGE_MODEL_BYTES = 2_500_000_000L // ~2.5 GB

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
            warnings += "• Current model (${fmt(modelBytes)}) is large for live voice chat. A 1B–1.5B Q4_K_M model gives faster replies."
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

    private fun memInfo(context: Context): ActivityManager.MemoryInfo {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    }

    private fun fmt(bytes: Long): String = when {
        bytes >= GB -> String.format(Locale.US, "%.1f GB", bytes / GB.toDouble())
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.0f MB", bytes / (1L shl 20).toDouble())
        else -> "$bytes B"
    }
}
