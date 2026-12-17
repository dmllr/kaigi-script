package com.eillance.kaigiscript.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eillance.kaigiscript.R
import com.eillance.kaigiscript.core.pipeline.ExportScriptMode
import com.eillance.kaigiscript.core.pipeline.TranscriptExporter
import com.eillance.kaigiscript.data.models.LanguageRegistry
import com.eillance.kaigiscript.history.MeetingRepository
import com.eillance.kaigiscript.history.MeetingSessionDetail
import com.eillance.kaigiscript.history.SessionSummaryRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HistoryScreen(
    contentPadding: PaddingValues,
    repository: MeetingRepository,
    onRenameSpeaker: (Long, Int, String) -> Unit,
    onDeleteSession: (Long) -> Unit,
    onSaveSession: (MeetingSessionDetail, ExportScriptMode) -> Unit,
    onShareSession: (MeetingSessionDetail, ExportScriptMode) -> Unit,
) {
    val summaries by repository.observeSummaries().collectAsState(initial = emptyList())
    var openSessionId by remember { mutableStateOf<Long?>(null) }

    val selectedId = openSessionId
    if (selectedId != null) {
        val detail by repository.observeSession(selectedId).collectAsState(initial = null)
        BackHandler { openSessionId = null }
        SessionDetailContent(
            contentPadding = contentPadding,
            detail = detail,
            onBack = { openSessionId = null },
            onRenameSpeaker = { spk, name -> onRenameSpeaker(selectedId, spk, name) },
            onDelete = {
                onDeleteSession(selectedId)
                openSessionId = null
            },
            onSave = { mode -> detail?.let { onSaveSession(it, mode) } },
            onShare = { mode -> detail?.let { onShareSession(it, mode) } },
        )
        return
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
            text = stringResource(R.string.history_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
        )
        if (summaries.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = stringResource(R.string.history_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(summaries, key = { it.id }) { row ->
                    SessionSummaryCard(row = row, onClick = { openSessionId = row.id })
                }
            }
        }
    }
}

@Composable
private fun SessionSummaryCard(row: SessionSummaryRow, onClick: () -> Unit) {
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
    val srcName = LanguageRegistry.byCode(row.sourceLanguage)?.englishName ?: row.sourceLanguage
    val dstName = LanguageRegistry.byCode(row.targetLanguage)?.englishName ?: row.targetLanguage

    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(row.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = listOf(
                    dateFmt.format(Date(row.startedAtEpochMs)),
                    TranscriptExporter.formatTimestamp(row.durationSec),
                    stringResource(R.string.history_utterance_count_fmt, row.utteranceCount),
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(onClick = onClick, label = { Text(srcName) })
                if (row.translatedCount > 0) {
                    AssistChip(
                        onClick = onClick,
                        label = { Text("${stringResource(R.string.history_translated_badge)} -> $dstName") },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SessionDetailContent(
    contentPadding: PaddingValues,
    detail: MeetingSessionDetail?,
    onBack: () -> Unit,
    onRenameSpeaker: (Int, String) -> Unit,
    onDelete: () -> Unit,
    onSave: (ExportScriptMode) -> Unit,
    onShare: (ExportScriptMode) -> Unit,
) {
    var viewMode by remember { mutableStateOf(ExportScriptMode.BILINGUAL) }
    var renameTarget by remember { mutableStateOf<Int?>(null) }
    var showExport by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (detail != null) {
        renameTarget?.let { spk ->
            RenameSpeakerDialog(
                speakerIndex = spk,
                currentName = detail.speakerNames[spk].orEmpty(),
                onConfirm = { name ->
                    onRenameSpeaker(spk, name)
                    renameTarget = null
                },
                onDismiss = { renameTarget = null },
            )
        }
        if (showExport) {
            ExportScriptDialog(
                hasTranslations = detail.hasTranslations,
                onSaveToFile = { mode ->
                    showExport = false
                    onSave(mode)
                },
                onShare = { mode ->
                    showExport = false
                    onShare(mode)
                },
                onDismiss = { showExport = false },
            )
        }
        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                title = { Text(stringResource(R.string.delete_session_title)) },
                text = { Text(stringResource(R.string.delete_session_body)) },
                confirmButton = {
                    TextButton(onClick = { showDeleteConfirm = false; onDelete() }) {
                        Text(stringResource(R.string.action_delete))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                },
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = contentPadding.calculateBottomPadding()),
    ) {
        TopAppBar(
            title = { Text(detail?.session?.title ?: "") },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
            },
            actions = {
                if (detail != null && detail.utterances.isNotEmpty()) {
                    IconButton(onClick = { showExport = true }) {
                        Icon(Icons.Filled.Save, contentDescription = stringResource(R.string.action_save_export))
                    }
                }
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete))
                }
            },
        )
        if (detail != null) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (detail.hasTranslations) {
                    ScriptViewToggle(mode = viewMode, onSelect = { viewMode = it })
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(detail.utterances, key = { it.id }) { utterance ->
                        UtteranceCard(
                            utterance = utterance,
                            speakerNames = detail.speakerNames,
                            viewMode = viewMode,
                            onSpeakerClick = { spk -> renameTarget = spk },
                        )
                    }
                }
            }
        }
    }
}
