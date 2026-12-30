package com.localmind.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.localmind.app.R
import com.localmind.app.databinding.DialogSettingsBinding
import com.localmind.app.engine.DeviceCapabilityGuard
import com.localmind.app.engine.GenerationSettings
import java.util.Locale

/**
 * Material 3 dialog for generation parameters (temp, top-p, top-k, repeat
 * penalty, max tokens, context size, system prompt) and opt-in Continuous Voice
 * Conversation Mode with pre-enable device capability warnings.
 */
object SettingsDialog {

    private val CONTEXT_OPTIONS = listOf(1024, 2048, 4096)

    fun show(
        context: Context,
        current: GenerationSettings,
        modelPath: String?,
        onSave: (updated: GenerationSettings, contextChanged: Boolean) -> Unit,
    ) {
        val db = DialogSettingsBinding.inflate(LayoutInflater.from(context))
        var pendingVoice = current.continuousVoice
        var pendingCtx = current.contextSize
        var suppressVoiceListener = false
        var suppressCtxListener = false

        db.switchContinuousVoice.isChecked = pendingVoice
        db.switchContinuousVoice.setOnCheckedChangeListener { _, checked ->
            if (suppressVoiceListener) return@setOnCheckedChangeListener
            if (!checked) {
                pendingVoice = false
                return@setOnCheckedChangeListener
            }
            val check = DeviceCapabilityGuard.checkContinuousVoice(context, modelPath)
            if (check.capable) {
                pendingVoice = true
            } else {
                MaterialAlertDialogBuilder(context)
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

        // Sliders
        db.sliderTemp.value = current.temperature.coerceIn(0.0f, 1.5f)
        db.tvTempValue.text = fmt2(db.sliderTemp.value)
        db.sliderTemp.addOnChangeListener { _, v, _ -> db.tvTempValue.text = fmt2(v) }

        db.sliderTopP.value = current.topP.coerceIn(0.1f, 1.0f)
        db.tvTopPValue.text = fmt2(db.sliderTopP.value)
        db.sliderTopP.addOnChangeListener { _, v, _ -> db.tvTopPValue.text = fmt2(v) }

        db.sliderTopK.value = current.topK.toFloat().coerceIn(5f, 100f)
        db.tvTopKValue.text = db.sliderTopK.value.toInt().toString()
        db.sliderTopK.addOnChangeListener { _, v, _ -> db.tvTopKValue.text = v.toInt().toString() }

        db.sliderRepeatPenalty.value = current.repeatPenalty.coerceIn(1.0f, 1.5f)
        db.tvRepeatPenaltyValue.text = fmt2(db.sliderRepeatPenalty.value)
        db.sliderRepeatPenalty.addOnChangeListener { _, v, _ -> db.tvRepeatPenaltyValue.text = fmt2(v) }

        db.sliderMaxTokens.value = current.maxTokens.toFloat().coerceIn(128f, 2048f)
        db.tvMaxTokensValue.text = db.sliderMaxTokens.value.toInt().toString()
        db.sliderMaxTokens.addOnChangeListener { _, v, _ -> db.tvMaxTokensValue.text = v.toInt().toString() }

        // Context size spinner with RAM check for 4096
        val labels = CONTEXT_OPTIONS.map { "$it tokens" }
        db.spinnerContextSize.adapter = ArrayAdapter(context, R.layout.item_spinner, labels)
            .also { it.setDropDownViewResource(R.layout.item_spinner) }
        val initialIdx = CONTEXT_OPTIONS.indexOf(current.contextSize).takeIf { it >= 0 } ?: 1
        suppressCtxListener = true
        db.spinnerContextSize.setSelection(initialIdx)
        suppressCtxListener = false
        db.spinnerContextSize.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                if (suppressCtxListener) return
                val chosen = CONTEXT_OPTIONS[pos]
                val check = DeviceCapabilityGuard.checkContextSize(context, chosen)
                if (check.capable) {
                    pendingCtx = chosen
                } else {
                    MaterialAlertDialogBuilder(context)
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

        db.etSystemPrompt.setText(current.systemPrompt)

        MaterialAlertDialogBuilder(context)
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
                onSave(updated, updated.contextSize != current.contextSize)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun fmt2(v: Float): String = String.format(Locale.US, "%.2f", v)
}
