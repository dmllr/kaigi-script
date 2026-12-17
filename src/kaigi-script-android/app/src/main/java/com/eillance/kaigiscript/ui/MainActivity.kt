package com.eillance.kaigiscript.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.eillance.kaigiscript.BuildConfig
import com.eillance.kaigiscript.R
import com.eillance.kaigiscript.core.pipeline.ExportScriptMode
import com.eillance.kaigiscript.core.pipeline.TranscriptExporter
import com.eillance.kaigiscript.core.pipeline.TranscriptUtterance
import com.eillance.kaigiscript.kaigiGraph
import com.eillance.kaigiscript.service.RecordingService
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private var pendingExportContent: String? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { granted ->
        if (granted[Manifest.permission.RECORD_AUDIO] == true) {
            RecordingService.start(this)
        } else {
            Toast.makeText(this, getString(R.string.permission_mic_required), Toast.LENGTH_LONG).show()
        }
    }

    private val audioFilePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            kaigiGraph.sessionController.transcribeFile(uri, displayNameFor(uri))
        }
    }

    private val createExportFile = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri: Uri? ->
        val content = pendingExportContent
        pendingExportContent = null
        if (uri != null && content != null) {
            runCatching {
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                } ?: error("Cannot open output stream")
            }.onSuccess {
                Toast.makeText(this, getString(R.string.export_saved_toast), Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(this, getString(R.string.export_failed_toast), Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val graph = kaigiGraph

        setContent {
            KaigiTheme {
                var selectedTab by rememberSaveable { mutableIntStateOf(0) }
                var showLicenses by rememberSaveable { mutableStateOf(false) }

                val settings by graph.settingsStore.settings.collectAsState()
                val liveState by graph.sessionController.state.collectAsState()
                val modelStates by graph.modelManager.states.collectAsState()

                LaunchedEffect(liveState.isActive) {
                    if (liveState.isActive) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                if (showLicenses) {
                    LicensesScreen(onBack = { showLicenses = false })
                    return@KaigiTheme
                }

                Scaffold(
                    bottomBar = {
                        FloatingBottomBar(selectedTab = selectedTab, onSelectTab = { selectedTab = it })
                    },
                ) { padding ->
                    when (selectedTab) {
                        0 -> {
                            val missingModels = remember(settings, modelStates) {
                                graph.modelManager.missingFor(settings, modelStates)
                            }
                            MeetingScreen(
                                contentPadding = padding,
                                settings = settings,
                                liveState = liveState,
                                missingModels = missingModels,
                                onUpdateSettings = graph.settingsStore::update,
                                onDownloadMissing = { pkgs ->
                                    graph.modelManager.downloadAll(pkgs)
                                    selectedTab = 2
                                },
                                onOpenModels = { selectedTab = 2 },
                                onStartRecording = ::requestAndStartRecording,
                                onStopRecording = { RecordingService.stop(this) },
                                onPickAudioFile = { audioFilePicker.launch(arrayOf("audio/*")) },
                                onRenameSpeaker = graph.sessionController::renameSpeaker,
                                onSaveScript = { mode ->
                                    saveTextExport(
                                        utterances = liveState.utterances,
                                        speakerNames = liveState.speakerNames,
                                        mode = mode,
                                    )
                                },
                                onShareScript = { mode ->
                                    shareTextExport(
                                        utterances = liveState.utterances,
                                        speakerNames = liveState.speakerNames,
                                        mode = mode,
                                    )
                                },
                                onDismissError = graph.sessionController::clearError,
                            )
                        }
                        1 -> HistoryScreen(
                            contentPadding = padding,
                            repository = graph.meetingRepository,
                            onRenameSpeaker = { sessionId, spk, name ->
                                lifecycleScope.launch {
                                    graph.meetingRepository.renameSpeaker(sessionId, spk, name)
                                }
                            },
                            onDeleteSession = { sessionId ->
                                lifecycleScope.launch {
                                    graph.meetingRepository.deleteSession(sessionId)
                                }
                            },
                            onSaveSession = { detail, mode ->
                                saveTextExport(detail.utterances, detail.speakerNames, mode)
                            },
                            onShareSession = { detail, mode ->
                                shareTextExport(detail.utterances, detail.speakerNames, mode)
                            },
                        )
                        2 -> ModelsScreen(
                            contentPadding = padding,
                            catalog = graph.catalog,
                            states = modelStates,
                            onDownload = graph.modelManager::download,
                            onCancel = graph.modelManager::cancel,
                            onDelete = graph.modelManager::delete,
                        )
                        else -> SettingsScreen(
                            contentPadding = padding,
                            settings = settings,
                            catalog = graph.catalog,
                            versionName = BuildConfig.VERSION_NAME,
                            onUpdateSettings = graph.settingsStore::update,
                            onOpenLicenses = { showLicenses = true },
                        )
                    }
                }
            }
        }
    }

    private fun requestAndStartRecording() {
        val needed = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed += Manifest.permission.RECORD_AUDIO
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        if (needed.isEmpty()) {
            RecordingService.start(this)
        } else {
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    private fun saveTextExport(
        utterances: List<TranscriptUtterance>,
        speakerNames: Map<Int, String>,
        mode: ExportScriptMode,
    ) {
        val content = TranscriptExporter.formatText(
            utterances = utterances,
            speakerNames = speakerNames,
            mode = mode,
            defaultSpeakerPrefix = getString(R.string.speaker_default_prefix),
        )
        pendingExportContent = content
        val suffix = when (mode) {
            ExportScriptMode.ORIGINAL -> "original"
            ExportScriptMode.TRANSLATED -> "translated"
            ExportScriptMode.BILINGUAL -> "bilingual"
        }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        createExportFile.launch("kaigi-script-$stamp-$suffix.txt")
    }

    private fun shareTextExport(
        utterances: List<TranscriptUtterance>,
        speakerNames: Map<Int, String>,
        mode: ExportScriptMode,
    ) {
        val content = TranscriptExporter.formatText(
            utterances = utterances,
            speakerNames = speakerNames,
            mode = mode,
            defaultSpeakerPrefix = getString(R.string.speaker_default_prefix),
        )
        val dir = File(cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "kaigi-script-share.txt")
        file.writeText(content, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, content)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(shareIntent, getString(R.string.share_chooser_title)))
    }

    private fun displayNameFor(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx).orEmpty()
            }
        }
        return uri.lastPathSegment.orEmpty()
    }
}
