package com.localmind.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.localmind.app.R
import com.localmind.app.databinding.BottomSheetSkillsBinding
import com.localmind.app.databinding.ItemSkillBinding
import com.localmind.app.skills.Skill
import com.localmind.app.skills.SkillConnectivity
import com.localmind.app.skills.SkillManager

/**
 * Material 3 bottom sheet displaying registered skills with live offline/online status.
 *
 * Offline skills are always interactive. Online skills automatically dim and show an
 * "Internet required" badge when the device is offline.
 */
object SkillsSheet {

    fun show(
        context: Context,
        skillManager: SkillManager,
        isOnline: Boolean,
        onSelectSkill: (Skill) -> Unit,
    ) {
        val inflater = LayoutInflater.from(context)
        val binding = BottomSheetSkillsBinding.inflate(inflater)
        val dialog = BottomSheetDialog(context)
        dialog.setContentView(binding.root)

        val statusText = context.getString(
            if (isOnline) R.string.network_online else R.string.network_offline
        )
        val statusColor = ContextCompat.getColor(
            context,
            if (isOnline) R.color.success else R.color.on_surface_variant,
        )
        val statusBg = ContextCompat.getColor(
            context,
            if (isOnline) R.color.status_offline_bg else R.color.status_disabled_bg,
        )
        binding.tvNetworkStatus.text = statusText
        binding.tvNetworkStatus.setTextColor(statusColor)
        binding.tvNetworkStatus.backgroundTintList = ColorStateList.valueOf(statusBg)

        for (skill in skillManager.allSkills()) {
            val row = ItemSkillBinding.inflate(inflater, binding.skillsContainer, true)
            val available = skillManager.isAvailable(skill, isOnline)

            row.tvSkillName.text = skill.displayName
            row.tvSkillDesc.text = skill.description
            row.tvSkillExample.text = skill.example

            when {
                skill.connectivity == SkillConnectivity.OFFLINE -> {
                    row.tvSkillBadge.text = context.getString(R.string.skill_badge_offline)
                    row.tvSkillBadge.setTextColor(ContextCompat.getColor(context, R.color.success))
                    row.tvSkillBadge.backgroundTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(context, R.color.status_offline_bg)
                    )
                }
                available -> {
                    row.tvSkillBadge.text = context.getString(R.string.skill_badge_online)
                    row.tvSkillBadge.setTextColor(ContextCompat.getColor(context, R.color.brand))
                    row.tvSkillBadge.backgroundTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(context, R.color.status_online_bg)
                    )
                }
                else -> {
                    row.tvSkillBadge.text = context.getString(R.string.skill_badge_needs_net)
                    row.tvSkillBadge.setTextColor(ContextCompat.getColor(context, R.color.on_surface_variant))
                    row.tvSkillBadge.backgroundTintList = ColorStateList.valueOf(
                        ContextCompat.getColor(context, R.color.status_disabled_bg)
                    )
                }
            }

            row.skillCard.alpha = if (available) 1.0f else 0.48f
            row.skillCard.setOnClickListener {
                if (!available) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.skill_requires_internet, skill.displayName),
                        Toast.LENGTH_SHORT,
                    ).show()
                } else {
                    dialog.dismiss()
                    onSelectSkill(skill)
                }
            }
        }

        dialog.show()
    }
}
