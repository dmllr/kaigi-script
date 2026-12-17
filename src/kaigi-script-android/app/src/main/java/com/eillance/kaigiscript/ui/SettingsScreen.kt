package com.eillance.kaigiscript.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eillance.kaigiscript.R
import com.eillance.kaigiscript.core.pipeline.DenoiserMode
import com.eillance.kaigiscript.data.models.AsrQuality
import com.eillance.kaigiscript.data.models.ModelCatalog
import com.eillance.kaigiscript.data.models.ModelKind
import com.eillance.kaigiscript.data.models.ModelSelection
import com.eillance.kaigiscript.settings.AppSettings

@Composable
fun SettingsScreen(
    settings: AppSettings,
    catalog: ModelCatalog,
    versionName: String,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onOpenLicenses: () -> Unit,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val availableQualities = ModelSelection.availableQualities(catalog, settings.sourceLanguage)
    val speakerModels = catalog.ofKind(ModelKind.SPEAKER_EMBEDDING)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        // Audio enhancement
        SectionCard(title = stringResource(R.string.settings_section_audio)) {
            ToggleRow(
                title = stringResource(R.string.settings_auto_volume_title),
                description = stringResource(R.string.settings_auto_volume_desc),
                checked = settings.autoVolume,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(autoVolume = checked) } },
            )
            HorizontalDivider()
            ToggleRow(
                title = stringResource(R.string.settings_auto_denoise_title),
                description = stringResource(R.string.settings_auto_denoise_desc),
                checked = settings.autoDenoise,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(autoDenoise = checked) } },
            )
            if (!settings.autoDenoise) {
                Text(
                    text = stringResource(R.string.settings_manual_denoise_title),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 4.dp),
                )
                val denoiseOptions = listOf(
                    Triple(DenoiserMode.OFF, R.string.denoise_off_title, R.string.denoise_off_desc),
                    Triple(DenoiserMode.GTCRN_VAD, R.string.denoise_gtcrn_vad_title, R.string.denoise_gtcrn_vad_desc),
                    Triple(DenoiserMode.GTCRN_FULL, R.string.denoise_gtcrn_full_title, R.string.denoise_gtcrn_full_desc),
                    Triple(DenoiserMode.DPDFNET, R.string.denoise_dpdfnet_title, R.string.denoise_dpdfnet_desc),
                )
                denoiseOptions.forEach { (mode, titleRes, descRes) ->
                    RadioDescriptionRow(
                        title = stringResource(titleRes),
                        description = stringResource(descRes),
                        selected = settings.manualDenoiseMode == mode,
                        onClick = { onUpdateSettings { it.copy(manualDenoiseMode = mode) } },
                    )
                }
            }
        }

        // Speech recognition
        SectionCard(title = stringResource(R.string.settings_section_asr)) {
            LanguageDropdown(
                label = stringResource(R.string.meeting_language_label),
                selectedCode = settings.sourceLanguage,
                onSelect = { code ->
                    onUpdateSettings { cur ->
                        val nextQuality = if (code != "ja" && cur.asrQuality == AsrQuality.ULTRA_FAST) {
                            AsrQuality.FAST
                        } else {
                            cur.asrQuality
                        }
                        cur.copy(sourceLanguage = code, asrQuality = nextQuality)
                    }
                },
            )
            Text(
                text = stringResource(R.string.settings_asr_quality_title),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(top = 4.dp),
            )
            availableQualities.forEach { quality ->
                val pkg = ModelSelection.recognizer(catalog, settings.sourceLanguage, quality)
                val qualityLabel = when (quality) {
                    AsrQuality.ACCURATE -> stringResource(R.string.asr_quality_accurate)
                    AsrQuality.FAST -> stringResource(R.string.asr_quality_fast)
                    AsrQuality.ULTRA_FAST -> stringResource(R.string.asr_quality_ultra_fast)
                }
                RadioDescriptionRow(
                    title = "$qualityLabel · ${pkg.displayName}",
                    description = "${pkg.description} (${formatBytes(pkg.downloadBytes)})",
                    selected = settings.asrQuality == quality,
                    onClick = { onUpdateSettings { it.copy(asrQuality = quality) } },
                )
            }
        }

        // Speaker separation
        SectionCard(title = stringResource(R.string.settings_section_speakers)) {
            ToggleRow(
                title = stringResource(R.string.settings_speaker_id_title),
                description = stringResource(R.string.settings_speaker_id_desc),
                checked = settings.speakerIdEnabled,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(speakerIdEnabled = checked) } },
            )
            if (settings.speakerIdEnabled) {
                Text(
                    text = stringResource(R.string.settings_speaker_model_title),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 4.dp),
                )
                speakerModels.forEach { pkg ->
                    RadioDescriptionRow(
                        title = pkg.displayName,
                        description = "${pkg.description} (${formatBytes(pkg.downloadBytes)})",
                        selected = settings.speakerModelId == pkg.id,
                        onClick = { onUpdateSettings { it.copy(speakerModelId = pkg.id) } },
                    )
                }
            }
        }

        // Auto-translation
        SectionCard(title = stringResource(R.string.settings_section_translation)) {
            ToggleRow(
                title = stringResource(R.string.settings_auto_translate_title),
                description = stringResource(R.string.settings_auto_translate_desc),
                checked = settings.autoTranslate,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(autoTranslate = checked) } },
            )
            if (settings.autoTranslate) {
                LanguageDropdown(
                    label = stringResource(R.string.target_language_label),
                    selectedCode = settings.targetLanguage,
                    onSelect = { code -> onUpdateSettings { it.copy(targetLanguage = code) } },
                )
                ToggleRow(
                    title = stringResource(R.string.settings_multilingual_mt_title),
                    description = stringResource(R.string.settings_multilingual_mt_desc),
                    checked = settings.preferMultilingualTranslator,
                    onCheckedChange = { checked ->
                        onUpdateSettings { it.copy(preferMultilingualTranslator = checked) }
                    },
                )
            }
        }

        // Recording
        SectionCard(title = stringResource(R.string.settings_section_recording)) {
            ToggleRow(
                title = stringResource(R.string.settings_save_wav_title),
                description = stringResource(R.string.settings_save_wav_desc),
                checked = settings.saveRawAudio,
                onCheckedChange = { checked -> onUpdateSettings { it.copy(saveRawAudio = checked) } },
            )
        }

        // About & Licenses
        SectionCard(title = stringResource(R.string.settings_section_about)) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_version_label)) },
                supportingContent = { Text(versionName) },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_licenses_title)) },
                supportingContent = { Text(stringResource(R.string.settings_licenses_desc)) },
                modifier = Modifier.clickable(onClick = onOpenLicenses),
            )
        }

        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun ToggleRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun RadioDescriptionRow(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
