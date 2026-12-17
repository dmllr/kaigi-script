package com.eillance.kaigiscript.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.eillance.kaigiscript.data.models.InstallStage
import com.eillance.kaigiscript.data.models.ModelCatalog
import com.eillance.kaigiscript.data.models.ModelKind
import com.eillance.kaigiscript.data.models.ModelPackage
import com.eillance.kaigiscript.models.PackageInstallState

@Composable
fun ModelsScreen(
    contentPadding: PaddingValues,
    catalog: ModelCatalog,
    states: Map<String, PackageInstallState>,
    onDownload: (ModelPackage) -> Unit,
    onCancel: (String) -> Unit,
    onDelete: (ModelPackage) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val normalized = query.trim().lowercase()

    fun matches(pkg: ModelPackage): Boolean {
        if (normalized.isEmpty()) return true
        return pkg.displayName.lowercase().contains(normalized) ||
            pkg.description.lowercase().contains(normalized) ||
            pkg.id.lowercase().contains(normalized) ||
            pkg.languages.any { it.lowercase().contains(normalized) }
    }

    val sections = listOf(
        stringResource(R.string.models_section_frontend) to catalog.packages.filter {
            (it.kind == ModelKind.VOICE_DETECTOR || it.kind == ModelKind.DENOISER) && matches(it)
        },
        stringResource(R.string.models_section_asr) to catalog.ofKind(ModelKind.RECOGNIZER).filter(::matches),
        stringResource(R.string.models_section_speakers) to catalog.ofKind(ModelKind.SPEAKER_EMBEDDING).filter(::matches),
        stringResource(R.string.models_section_translation) to catalog.ofKind(ModelKind.TRANSLATOR).filter(::matches),
    ).filter { it.second.isNotEmpty() }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(contentPadding)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.models_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.models_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.models_filter_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        sections.forEach { (title, pkgs) ->
            item(key = "header-$title") {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            items(pkgs, key = { it.id }) { pkg ->
                ModelPackageCard(
                    pkg = pkg,
                    state = states[pkg.id] ?: PackageInstallState.NotInstalled,
                    onDownload = { onDownload(pkg) },
                    onCancel = { onCancel(pkg.id) },
                    onDelete = { onDelete(pkg) },
                )
            }
        }
    }
}

@Composable
private fun ModelPackageCard(
    pkg: ModelPackage,
    state: PackageInstallState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(pkg.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "${formatBytes(pkg.downloadBytes)} · ${pkg.license}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                when (state) {
                    PackageInstallState.NotInstalled -> {
                        FilledTonalButton(onClick = onDownload) {
                            Text(stringResource(R.string.action_download))
                        }
                    }
                    is PackageInstallState.Downloading -> {
                        TextButton(onClick = onCancel) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                    PackageInstallState.Installed -> {
                        OutlinedButton(onClick = onDelete) {
                            Text(stringResource(R.string.action_delete))
                        }
                    }
                    is PackageInstallState.Failed -> {
                        FilledTonalButton(onClick = onDownload) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            }
            Text(
                text = pkg.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (state) {
                is PackageInstallState.Downloading -> {
                    val pct = (state.progress.fraction * 100f).toInt()
                    val labelRes = when (state.progress.stage) {
                        InstallStage.DOWNLOADING -> R.string.model_downloading_fmt
                        InstallStage.VERIFYING -> R.string.model_verifying_fmt
                        InstallStage.UNPACKING -> R.string.model_unpacking_fmt
                    }
                    Text(
                        text = stringResource(labelRes, pct),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    LinearProgressIndicator(
                        progress = { state.progress.fraction },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                PackageInstallState.Installed -> {
                    Text(
                        text = stringResource(R.string.model_installed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                is PackageInstallState.Failed -> {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                PackageInstallState.NotInstalled -> Unit
            }
        }
    }
}
