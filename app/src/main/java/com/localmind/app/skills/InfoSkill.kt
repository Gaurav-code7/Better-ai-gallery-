package com.localmind.app.skills

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import com.localmind.app.BuildConfig
import java.util.Locale

/**
 * Reports safe, privacy-friendly on-device specs (no QUERY_ALL_PACKAGES needed).
 */
class InfoSkill : Skill {

    override val id = "info"
    override val displayName = "Device Info"
    override val description = "Hardware, RAM, storage, and app version"
    override val example = "/info"
    override val connectivity = SkillConnectivity.OFFLINE
    override val keywords = listOf("device info", "system info", "hardware info")

    override suspend fun execute(context: Context, input: String): SkillResult {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val storage = StatFs(context.filesDir.path)

        val text = buildString {
            append("**LocalMind** `v${BuildConfig.VERSION_NAME}`\n")
            append("- **Device:** ${Build.MANUFACTURER} ${Build.MODEL}\n")
            append("- **Android:** ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            append("- **ABI:** ${Build.SUPPORTED_ABIS.joinToString()}\n")
            append("- **CPU cores:** ${Runtime.getRuntime().availableProcessors()}\n")
            append("- **RAM:** ${fmt(mem.availMem)} free / ${fmt(mem.totalMem)} total\n")
            append("- **Storage:** ${fmt(storage.availableBytes)} free\n")
        }.trimEnd()

        return SkillResult(ok = true, title = displayName, content = text)
    }

    private fun fmt(bytes: Long): String = when {
        bytes >= 1L shl 30 -> String.format(Locale.US, "%.1f GB", bytes / 1073741824.0)
        bytes >= 1L shl 20 -> String.format(Locale.US, "%.0f MB", bytes / 1048576.0)
        else -> "$bytes B"
    }
}