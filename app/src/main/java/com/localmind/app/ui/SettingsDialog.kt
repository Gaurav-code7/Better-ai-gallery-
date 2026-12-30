package com.localmind.app.ui

import android.view.LayoutInflater
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.localmind.app.R
import com.localmind.app.databinding.DialogSettingsBinding
import com.localmind.app.engine.DeviceCapabilityGuard
import com.localmind.app.engine.GenerationSettings
import com.localmind.app.engine.SettingsStore
import com.localmind.app.security.AppLockManager
import java.util.Locale

/**
 * Material 3 dialog for generation parameters, persona presets, opt-in
 * Continuous Voice Conversation Mode, experience preferences, app lock,
 * and local JSON backup/restore with pre-enable device capability warnings.
 */
object SettingsDialog {

    private val CONTEXT_OPTIONS = listOf(1024, 2048, 4096)

    fun show(
        activity: AppCompatActivity,
        store: SettingsStore,
        modelPath: String?,
        onSaved: (GenerationSettings, Boolean) -> Unit,
        onBackup: (() -> Unit)? = null,
        onRestore: (() -> Unit)? = null,
        onPrefsChanged: (() -> Unit)? = null,
    ) {
        val current = store.load()
        val db = DialogSettingsBinding.inflate(LayoutInflater.from(activity))

        var pendingVoice = current.continuousVoice
        var pendingCtx = current.contextSize
        var pendingSyntax = store.isSyntaxHighlightEnabled(activity)
        var syntaxTouched = false
        var pendingAppLock = store.appLockEnabled

        var suppressVoiceListener = false
        var suppressCtxListener = false
        var suppressSyntaxListener = false
        var suppressLockListener = false

        // Battery, thermal & low-capability status banner (hidden when healthy/capable)
        val statusNotices = mutableListOf<String>()
        val btCheck = DeviceCapabilityGuard.checkBatteryAndThermal(activity)
        if (!btCheck.capable && btCheck.message.isNotBlank()) {
            statusNotices += btCheck.message
        }
        if (DeviceCapabilityGuard.isLowCapabilityDevice(activity)) {
            statusNotices += "Constrained device detected: heavy optional features default to off."
        }
        if (statusNotices.isNotEmpty()) {
            db.tvDeviceGuardStatus.text = statusNotices.joinToString("\n")
            db.tvDeviceGuardStatus.visibility = View.VISIBLE
        } else {
            db.tvDeviceGuardStatus.visibility = View.GONE
        }

        // Continuous Voice Mode toggle with capability guard
        db.switchContinuousVoice.isChecked = pendingVoice
        db.switchContinuousVoice.setOnCheckedChangeListener { _, checked ->
            if (suppressVoiceListener) return@setOnCheckedChangeListener
            if (!checked) {
                pendingVoice = false
                return@setOnCheckedChangeListener
            }
            val check = DeviceCapabilityGuard.checkContinuousVoice(activity, modelPath)
            if (check.capable) {
                pendingVoice = true
            } else {
                MaterialAlertDialogBuilder(activity)
                    .setTitle(check.title)
                    .setMessage(check.message)
                    .setPositiveButton(R.string.settings_enable_anyway) { _, _ ->
                        pendingVoice = true
                    }
                    .setNegativeButton(android.R.string.cancel) { _, _ ->
                        suppressVoiceListener = true
                        db.switchContinuousVoice.isChecked = false
                        suppressVoiceListener = false
                        pendingVoice = false
                    }
                    .setOnCancelListener {
                        suppressVoiceListener = true
                        db.switchContinuousVoice.isChecked = false
                        suppressVoiceListener = false
                        pendingVoice = false
                    }
                    .show()
            }
        }

        // Sampling sliders
        db.sliderTemp.value = snapToStep(current.temperature, 0.0f, 1.5f, 0.05f)
        db.tvTempValue.text = fmt2(db.sliderTemp.value)
        db.sliderTemp.addOnChangeListener { _, v, _ -> db.tvTempValue.text = fmt2(v) }

        db.sliderTopP.value = snapToStep(current.topP, 0.1f, 1.0f, 0.05f)
        db.tvTopPValue.text = fmt2(db.sliderTopP.value)
        db.sliderTopP.addOnChangeListener { _, v, _ -> db.tvTopPValue.text = fmt2(v) }

        db.sliderTopK.value = snapToStep(current.topK.toFloat(), 5f, 100f, 5f)
        db.tvTopKValue.text = db.sliderTopK.value.toInt().toString()
        db.sliderTopK.addOnChangeListener { _, v, _ -> db.tvTopKValue.text = v.toInt().toString() }

        db.sliderRepeatPenalty.value = snapToStep(current.repeatPenalty, 1.0f, 1.5f, 0.05f)
        db.tvRepeatPenaltyValue.text = fmt2(db.sliderRepeatPenalty.value)
        db.sliderRepeatPenalty.addOnChangeListener { _, v, _ -> db.tvRepeatPenaltyValue.text = fmt2(v) }

        db.sliderMaxTokens.value = snapToStep(current.maxTokens.toFloat(), 128f, 2048f, 128f)
        db.tvMaxTokensValue.text = db.sliderMaxTokens.value.toInt().toString()
        db.sliderMaxTokens.addOnChangeListener { _, v, _ -> db.tvMaxTokensValue.text = v.toInt().toString() }

        // Context size spinner with RAM check for 4096
        val labels = CONTEXT_OPTIONS.map { "$it tokens" }
        db.spinnerContextSize.adapter = ArrayAdapter(activity, R.layout.item_spinner, labels)
            .also { it.setDropDownViewResource(R.layout.item_spinner) }
        val initialIdx = CONTEXT_OPTIONS.indexOf(current.contextSize).takeIf { it >= 0 } ?: 1
        suppressCtxListener = true
        db.spinnerContextSize.setSelection(initialIdx)
        suppressCtxListener = false
        db.spinnerContextSize.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (suppressCtxListener) return
                val chosen = CONTEXT_OPTIONS[pos]
                val check = DeviceCapabilityGuard.checkContextSize(activity, chosen)
                if (check.capable) {
                    pendingCtx = chosen
                } else {
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(check.title)
                        .setMessage(check.message)
                        .setPositiveButton(R.string.settings_enable_anyway) { _, _ ->
                            pendingCtx = chosen
                        }
                        .setNegativeButton(android.R.string.cancel) { _, _ ->
                            val prevIdx = CONTEXT_OPTIONS.indexOf(pendingCtx).takeIf { it >= 0 } ?: 1
                            suppressCtxListener = true
                            db.spinnerContextSize.setSelection(prevIdx)
                            suppressCtxListener = false
                        }
                        .show()
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        // Persona / prompt preset chips
        db.chipGroupPresets.removeAllViews()
        SettingsStore.PROMPT_PRESETS.forEach { preset ->
            val chip = Chip(activity).apply {
                text = preset.label
                isCheckable = false
                setOnClickListener { db.etSystemPrompt.setText(preset.prompt) }
            }
            db.chipGroupPresets.addView(chip)
        }
        val clearChip = Chip(activity).apply {
            setText(R.string.settings_preset_clear)
            isCheckable = false
            setOnClickListener { db.etSystemPrompt.setText("") }
        }
        db.chipGroupPresets.addView(clearChip)

        db.etSystemPrompt.setText(current.systemPrompt)

        // Experience preferences
        db.switchEnterToSend.isChecked = store.enterToSend

        db.sliderFontScale.value = snapToStep(store.chatFontScale.toFloat(), 85f, 140f, 5f)
        db.tvFontScaleValue.text = "${db.sliderFontScale.value.toInt()}%"
        db.sliderFontScale.addOnChangeListener { _, v, _ ->
            db.tvFontScaleValue.text = "${v.toInt()}%"
        }

        db.switchHaptics.isChecked = store.hapticsEnabled

        db.switchSyntaxHighlight.isChecked = pendingSyntax
        db.switchSyntaxHighlight.setOnCheckedChangeListener { _, checked ->
            if (suppressSyntaxListener) return@setOnCheckedChangeListener
            if (!checked) {
                pendingSyntax = false
                syntaxTouched = true
                return@setOnCheckedChangeListener
            }
            val check = DeviceCapabilityGuard.checkSyntaxHighlighting(activity)
            if (check.capable) {
                pendingSyntax = true
                syntaxTouched = true
            } else {
                MaterialAlertDialogBuilder(activity)
                    .setTitle(check.title)
                    .setMessage(check.message)
                    .setPositiveButton(R.string.settings_enable_anyway) { _, _ ->
                        pendingSyntax = true
                        syntaxTouched = true
                    }
                    .setNegativeButton(android.R.string.cancel) { _, _ ->
                        suppressSyntaxListener = true
                        db.switchSyntaxHighlight.isChecked = false
                        suppressSyntaxListener = false
                        pendingSyntax = false
                    }
                    .setOnCancelListener {
                        suppressSyntaxListener = true
                        db.switchSyntaxHighlight.isChecked = false
                        suppressSyntaxListener = false
                        pendingSyntax = false
                    }
                    .show()
            }
        }

        // App-lock / biometric privacy toggle
        db.switchAppLock.isChecked = pendingAppLock
        db.switchAppLock.setOnCheckedChangeListener { _, checked ->
            if (suppressLockListener) return@setOnCheckedChangeListener
            if (!checked) {
                pendingAppLock = false
                return@setOnCheckedChangeListener
            }
            if (AppLockManager.canAuthenticate(activity)) {
                pendingAppLock = true
            } else {
                suppressLockListener = true
                db.switchAppLock.isChecked = false
                suppressLockListener = false
                pendingAppLock = false
                MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.settings_app_lock_unavailable_title)
                    .setMessage(R.string.settings_app_lock_unavailable_msg)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }

        // Backup & restore triggers
        db.btnBackupJson.isEnabled = onBackup != null
        db.btnRestoreJson.isEnabled = onRestore != null
        db.layoutBackupButtons.visibility =
            if (onBackup == null && onRestore == null) View.GONE else View.VISIBLE
        db.btnBackupJson.setOnClickListener { onBackup?.invoke() }
        db.btnRestoreJson.setOnClickListener { onRestore?.invoke() }

        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.settings_title)
            .setView(db.root)
            .setPositiveButton(R.string.settings_save) { _, _ ->
                val updated = GenerationSettings(
                    temperature = db.sliderTemp.value,
                    topP = db.sliderTopP.value,
                    topK = db.sliderTopK.value.toInt(),
                    repeatPenalty = db.sliderRepeatPenalty.value,
                    maxTokens = db.sliderMaxTokens.value.toInt(),
                    contextSize = pendingCtx,
                    systemPrompt = db.etSystemPrompt.text?.toString().orEmpty().trim(),
                    continuousVoice = pendingVoice,
                )
                store.save(updated)
                store.enterToSend = db.switchEnterToSend.isChecked
                store.chatFontScale = db.sliderFontScale.value.toInt().coerceIn(85, 140)
                store.hapticsEnabled = db.switchHaptics.isChecked
                if (syntaxTouched) {
                    store.setSyntaxHighlightEnabled(pendingSyntax)
                }
                store.appLockEnabled = pendingAppLock
                onSaved(updated, updated.contextSize != current.contextSize)
                onPrefsChanged?.invoke()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun snapToStep(value: Float, from: Float, to: Float, step: Float): Float {
        val steps = kotlin.math.round((value - from) / step)
        return (from + steps * step).coerceIn(from, to)
    }

    private fun fmt2(v: Float): String = String.format(Locale.US, "%.2f", v)
}
