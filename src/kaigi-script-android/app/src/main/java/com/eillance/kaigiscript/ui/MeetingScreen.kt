package com.eillance.kaigiscript.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eillance.kaigiscript.R
import com.eillance.kaigiscript.core.pipeline.DenoiserMode
import com.eillance.kaigiscript.core.pipeline.ExportScriptMode
import com.eillance.kaigiscript.core.pipeline.TranscriptExporter
import com.eillance.kaigiscript.data.models.ModelPackage
import com.eillance.kaigiscript.session.LiveSessionState
import com.eillance.kaigiscript.session.SessionPhase
import com.eillance.kaigiscript.settings.AppSettings

@Composable
fun MeetingScreen(
    contentPadding: PaddingValues,
    settings: AppSettings,
    liveState: LiveSessionState,
    missingModels: List<ModelPackage>,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onDownloadMissing: (List<ModelPackage>) -> Unit,
    onOpenModels: () -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onPickAudioFile: () -> Unit,
    onRenameSpeaker: (Int, String) -> Unit,
    onSaveScript: (ExportScriptMode) -> Unit,
    onShareScript: (ExportScriptMode) -> Unit,
    onDismissError: () -> Unit,
) {
    var viewMode by remember { mutableStateOf(ExportScriptMode.BILINGUAL) }
    var renameTarget by remember { mutableStateOf<Int?>(null) }
    var showExportDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(liveState.utterances.size, liveState.partialText) {
        val lastIdx = liveState.utterances.size - 1
        if (lastIdx >= 0 && liveState.isActive) {
            listState.animateScrollToItem(lastIdx)
        }
    }

    renameTarget?.let { spk ->
        RenameSpeakerDialog(
            speakerIndex = spk,
            currentName = liveState.speakerNames[spk].orEmpty(),
            onConfirm = { newName ->
                onRenameSpeaker(spk, newName)
                renameTarget = null
            },
            onDismiss = { renameTarget = null },
        )
    }

    if (showExportDialog) {
        ExportScriptDialog(
            hasTranslations = liveState.hasTranslations,
            onSaveToFile = { mode ->
                showExportDialog = false
                onSaveScript(mode)
            },
            onShare = { mode ->
                showExportDialog = false
                onShareScript(mode)
            },
            onDismiss = { showExportDialog = false },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )

        // Language + quick auto-translate bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LanguageDropdown(
                label = stringResource(R.string.meeting_language_label),
                selectedCode = settings.sourceLanguage,
                onSelect = { code -> onUpdateSettings { it.copy(sourceLanguage = code) } },
                modifier = Modifier.weight(1f),
            )
            if (settings.autoTranslate) {
                LanguageDropdown(
                    label = stringResource(R.string.target_language_label),
                    selectedCode = settings.targetLanguage,
                    onSelect = { code -> onUpdateSettings { it.copy(targetLanguage = code) } },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = settings.autoTranslate,
                onClick = { onUpdateSettings { it.copy(autoTranslate = !it.autoTranslate) } },
                label = { Text(stringResource(R.string.auto_translate_chip)) },
            )
            if (liveState.hasTranslations) {
                ScriptViewToggle(mode = viewMode, onSelect = { viewMode = it })
            }
        }

        // Error card
        liveState.errorMessage?.let { error ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismissError) {
                        Text(stringResource(R.string.action_dismiss))
                    }
                }
            }
        }

        // Missing models card
        if (missingModels.isNotEmpty()) {
            val totalSize = formatBytes(missingModels.sumOf { it.downloadBytes })
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.missing_models_title, totalSize),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = missingModels.joinToString(" · ") { it.displayName },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onDownloadMissing(missingModels) }) {
                            Text(stringResource(R.string.download_missing_cta, totalSize))
                        }
                        TextButton(onClick = onOpenModels) {
                            Text(stringResource(R.string.action_open_models))
                        }
                    }
                }
            }
        }

        // Live status strip
        StatusStrip(liveState)

        // Transcript list
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (liveState.utterances.isEmpty() && liveState.partialText.isNullOrBlank()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.meeting_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    items(liveState.utterances, key = { it.id }) { utterance ->
                        UtteranceCard(
                            utterance = utterance,
                            speakerNames = liveState.speakerNames,
                            viewMode = viewMode,
                            onSpeakerClick = { spk -> renameTarget = spk },
                        )
                    }
                    if (!liveState.partialText.isNullOrBlank()) {
                        item(key = "partial") {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ),
                            ) {
                                Text(
                                    text = liveState.partialText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontStyle = FontStyle.Italic,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Action row
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (liveState.isActive) {
                Button(
                    onClick = onStopRecording,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null)
                    Text(" " + stringResource(R.string.action_stop))
                }
            } else {
                Button(
                    onClick = onStartRecording,
                    enabled = missingModels.isEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = null)
                    Text(" " + stringResource(R.string.action_start))
                }
            }
            FilledTonalButton(
                onClick = onPickAudioFile,
                enabled = !liveState.isActive && missingModels.isEmpty(),
            ) {
                Icon(Icons.Filled.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(" " + stringResource(R.string.action_file))
            }
            if (liveState.utterances.isNotEmpty() && !liveState.isActive) {
                OutlinedButton(onClick = { showExportDialog = true }) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(" " + stringResource(R.string.action_save_export))
                }
            }
        }
    }
}

@Composable
private fun StatusStrip(liveState: LiveSessionState) {
    val statusText = when (liveState.phase) {
        SessionPhase.LOADING -> stringResource(R.string.status_loading_models)
        SessionPhase.RECORDING -> stringResource(R.string.status_recording)
        SessionPhase.TRANSCRIBING_FILE -> stringResource(R.string.status_transcribing_file)
        SessionPhase.REFINING -> stringResource(R.string.status_refining_speakers)
        SessionPhase.IDLE -> stringResource(R.string.status_ready)
    }
    val telemetry = liveState.telemetry
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val dotColor = when {
                telemetry?.isSpeaking == true -> MaterialTheme.colorScheme.primary
                liveState.isActive -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.outline
            }
            Box(Modifier.size(10.dp).clip(CircleShape).background(dotColor))
            Column(modifier = Modifier.weight(1f)) {
                Text(statusText, style = MaterialTheme.typography.labelLarge)
                if (telemetry != null) {
                    val parts = buildList {
                        add(TranscriptExporter.formatTimestamp(telemetry.elapsedSec))
                        if (telemetry.gainDb > 0.5f) add(stringResource(R.string.status_gain_fmt, telemetry.gainDb))
                        telemetry.estimatedSnrDb?.let { add(stringResource(R.string.status_snr_fmt, it)) }
                        if (telemetry.activeDenoiserMode != DenoiserMode.OFF) {
                            add(
                                when (telemetry.activeDenoiserMode) {
                                    DenoiserMode.GTCRN_VAD -> "GTCRN (VAD)"
                                    DenoiserMode.GTCRN_FULL -> "GTCRN"
                                    DenoiserMode.DPDFNET -> "DPDFNet-2"
                                    DenoiserMode.OFF -> ""
                                },
                            )
                        }
                        if (telemetry.speakerCount > 0) {
                            add(stringResource(R.string.status_speakers_fmt, telemetry.speakerCount))
                        }
                    }
                    Text(
                        text = parts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
