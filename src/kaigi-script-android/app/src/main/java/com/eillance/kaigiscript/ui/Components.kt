package com.eillance.kaigiscript.ui

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eillance.kaigiscript.R
import com.eillance.kaigiscript.core.pipeline.ExportScriptMode
import com.eillance.kaigiscript.core.pipeline.TranscriptExporter
import com.eillance.kaigiscript.core.pipeline.TranscriptUtterance
import com.eillance.kaigiscript.data.models.LanguageInfo
import com.eillance.kaigiscript.data.models.LanguageRegistry

@Composable
fun KaigiTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

/**
 * Floating pill bottom bar adapted from screen-translate for Kaigi Script's 4 tabs.
 */
@Composable
fun FloatingBottomBar(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
) {
    val items = listOf(
        Triple(stringResource(R.string.tab_meeting), Icons.Filled.Mic, Icons.Outlined.Mic),
        Triple(stringResource(R.string.tab_history), Icons.Filled.History, Icons.Outlined.History),
        Triple(stringResource(R.string.tab_models), Icons.Filled.Download, Icons.Outlined.Download),
        Triple(stringResource(R.string.tab_settings), Icons.Filled.Settings, Icons.Outlined.Settings),
    )
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.height(56.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .selectableGroup()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, (label, selectedIcon, unselectedIcon) ->
                    val selected = selectedTab == index
                    val containerColor by animateColorAsState(
                        if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                        label = "tabContainer",
                    )
                    val contentColor by animateColorAsState(
                        if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        label = "tabContent",
                    )
                    Column(
                        modifier = Modifier
                            .widthIn(min = 72.dp)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(containerColor)
                            .selectable(
                                selected = selected,
                                onClick = { onSelectTab(index) },
                                role = Role.Tab,
                            )
                            .padding(horizontal = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = if (selected) selectedIcon else unselectedIcon,
                            contentDescription = null,
                            tint = contentColor,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = contentColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            content()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LanguageDropdown(
    label: String,
    selectedCode: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    languages: List<LanguageInfo> = LanguageRegistry.all,
) {
    var expanded by remember { mutableStateOf(false) }
    val current = LanguageRegistry.byCode(selectedCode)
    val display = current?.let { "${it.englishName} (${it.nativeName})" } ?: selectedCode

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = display,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            singleLine = true,
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            languages.forEach { lang ->
                DropdownMenuItem(
                    text = { Text("${lang.englishName} (${lang.nativeName})") },
                    onClick = {
                        expanded = false
                        onSelect(lang.code)
                    },
                )
            }
        }
    }
}

@Composable
fun ScriptViewToggle(
    mode: ExportScriptMode,
    onSelect: (ExportScriptMode) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = mode == ExportScriptMode.BILINGUAL,
            onClick = { onSelect(ExportScriptMode.BILINGUAL) },
            label = { Text(stringResource(R.string.view_both)) },
        )
        FilterChip(
            selected = mode == ExportScriptMode.ORIGINAL,
            onClick = { onSelect(ExportScriptMode.ORIGINAL) },
            label = { Text(stringResource(R.string.view_original)) },
        )
        FilterChip(
            selected = mode == ExportScriptMode.TRANSLATED,
            onClick = { onSelect(ExportScriptMode.TRANSLATED) },
            label = { Text(stringResource(R.string.view_translated)) },
        )
    }
}

@Composable
fun UtteranceCard(
    utterance: TranscriptUtterance,
    speakerNames: Map<Int, String>,
    viewMode: ExportScriptMode,
    onSpeakerClick: ((Int) -> Unit)?,
) {
    val defaultPrefix = stringResource(R.string.speaker_default_prefix)
    val speakerLabel = TranscriptExporter.speakerName(utterance.speakerIndex, speakerNames, defaultPrefix)
    val stamp = TranscriptExporter.formatTimestamp(utterance.startSec)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = stamp,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (utterance.speakerIndex >= 0) {
                    SuggestionChip(
                        onClick = { onSpeakerClick?.invoke(utterance.speakerIndex) },
                        label = { Text(speakerLabel, style = MaterialTheme.typography.labelMedium) },
                    )
                }
            }
            val showOriginal = viewMode == ExportScriptMode.ORIGINAL ||
                viewMode == ExportScriptMode.BILINGUAL ||
                utterance.translatedText.isNullOrBlank()
            val showTranslated = !utterance.translatedText.isNullOrBlank() &&
                (viewMode == ExportScriptMode.TRANSLATED || viewMode == ExportScriptMode.BILINGUAL)

            if (showOriginal) {
                Text(
                    text = utterance.originalText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (showTranslated) {
                Text(
                    text = utterance.translatedText.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
fun RenameSpeakerDialog(
    speakerIndex: Int,
    currentName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(speakerIndex, currentName) { mutableStateOf(currentName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_speaker_title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.rename_speaker_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

/**
 * Popup asking the user whether to save/share the original script, translated script, or both.
 */
@Composable
fun ExportScriptDialog(
    hasTranslations: Boolean,
    onSaveToFile: (ExportScriptMode) -> Unit,
    onShare: (ExportScriptMode) -> Unit,
    onDismiss: () -> Unit,
) {
    var selected by remember(hasTranslations) {
        mutableStateOf(if (hasTranslations) ExportScriptMode.BILINGUAL else ExportScriptMode.ORIGINAL)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.export_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.export_dialog_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ExportRadioRow(
                    title = stringResource(R.string.export_option_original_title),
                    subtitle = stringResource(R.string.export_option_original_desc),
                    selected = selected == ExportScriptMode.ORIGINAL,
                    enabled = true,
                    onClick = { selected = ExportScriptMode.ORIGINAL },
                )
                ExportRadioRow(
                    title = stringResource(R.string.export_option_translated_title),
                    subtitle = if (hasTranslations) {
                        stringResource(R.string.export_option_translated_desc)
                    } else {
                        stringResource(R.string.export_no_translation_note)
                    },
                    selected = selected == ExportScriptMode.TRANSLATED,
                    enabled = hasTranslations,
                    onClick = { selected = ExportScriptMode.TRANSLATED },
                )
                ExportRadioRow(
                    title = stringResource(R.string.export_option_bilingual_title),
                    subtitle = stringResource(R.string.export_option_bilingual_desc),
                    selected = selected == ExportScriptMode.BILINGUAL,
                    enabled = hasTranslations,
                    onClick = { selected = ExportScriptMode.BILINGUAL },
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onShare(selected) }) {
                    Text(stringResource(R.string.action_share))
                }
                TextButton(onClick = { onSaveToFile(selected) }) {
                    Text(stringResource(R.string.action_save_file))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun ExportRadioRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        RadioButton(selected = selected, onClick = if (enabled) onClick else null, enabled = enabled)
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.2f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.0f MB".format(bytes / 1_048_576.0)
    bytes >= 1_024L -> "%.0f KB".format(bytes / 1_024.0)
    else -> "$bytes B"
}
