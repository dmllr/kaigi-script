package com.eillance.kaigiscript.models

import com.eillance.kaigiscript.data.models.DownloadProgress
import com.eillance.kaigiscript.data.models.ModelCatalog
import com.eillance.kaigiscript.data.models.ModelInstaller
import com.eillance.kaigiscript.data.models.ModelPackage
import com.eillance.kaigiscript.data.models.ModelSelection
import com.eillance.kaigiscript.data.models.ModelStore
import com.eillance.kaigiscript.settings.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

sealed interface PackageInstallState {
    data object NotInstalled : PackageInstallState
    data class Downloading(val progress: DownloadProgress) : PackageInstallState
    data object Installed : PackageInstallState
    data class Failed(val message: String) : PackageInstallState
}

class ModelManager(
    val catalog: ModelCatalog,
    val store: ModelStore,
    private val installer: ModelInstaller,
    private val scope: CoroutineScope,
) {
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val cancellingJobs = ConcurrentHashMap<String, Job>()

    private val _states = MutableStateFlow(initialStates())
    val states: StateFlow<Map<String, PackageInstallState>> = _states.asStateFlow()

    fun refresh() {
        _states.update { current ->
            catalog.packages.associate { pkg ->
                val existing = current[pkg.id]
                val state = when {
                    existing is PackageInstallState.Downloading -> existing
                    store.isInstalled(pkg) -> PackageInstallState.Installed
                    else -> PackageInstallState.NotInstalled
                }
                pkg.id to state
            }
        }
    }

    fun missingFor(
        settings: AppSettings,
        states: Map<String, PackageInstallState> = _states.value,
    ): List<ModelPackage> =
        requiredFor(settings).filterNot { states[it.id] == PackageInstallState.Installed }

    fun requiredFor(settings: AppSettings): List<ModelPackage> =
        ModelSelection.requiredPackages(
            catalog = catalog,
            sourceLanguage = settings.sourceLanguage,
            asrQuality = settings.asrQuality,
            denoiseChoice = settings.effectiveDenoiseChoice,
            speakerIdEnabled = settings.speakerIdEnabled,
            speakerModelId = settings.speakerModelId,
            autoTranslate = settings.autoTranslate,
            targetLanguage = settings.targetLanguage,
            preferMultilingualTranslator = settings.preferMultilingualTranslator,
        )

    fun download(pkg: ModelPackage) {
        if (activeJobs[pkg.id]?.isActive == true) return
        val previousJob = cancellingJobs[pkg.id]
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            _states.update { current ->
                if (activeJobs[pkg.id] === job) {
                    current + (pkg.id to PackageInstallState.Downloading(DownloadProgress(pkg.id, 0L, pkg.downloadBytes)))
                } else {
                    current
                }
            }
            try {
                previousJob?.join()
                installer.install(pkg) { progress ->
                    _states.update { current ->
                        if (activeJobs[pkg.id] === job) {
                            current + (pkg.id to PackageInstallState.Downloading(progress))
                        } else {
                            current
                        }
                    }
                }
                _states.update { current ->
                    if (activeJobs[pkg.id] === job) {
                        current + (pkg.id to PackageInstallState.Installed)
                    } else {
                        current
                    }
                }
            } catch (_: CancellationException) {
                _states.update { current ->
                    if (activeJobs[pkg.id] == null || activeJobs[pkg.id] === job) {
                        current + (pkg.id to idleStateFor(pkg))
                    } else {
                        current
                    }
                }
            } catch (e: Exception) {
                _states.update { current ->
                    if (activeJobs[pkg.id] === job) {
                        current + (pkg.id to PackageInstallState.Failed(e.message ?: "Download failed"))
                    } else {
                        current
                    }
                }
            } finally {
                activeJobs.remove(pkg.id, job)
                cancellingJobs.remove(pkg.id, job)
            }
        }
        activeJobs[pkg.id] = job
        job.start()
    }

    fun downloadAll(packages: List<ModelPackage>) {
        packages.forEach(::download)
    }

    fun cancel(packageId: String) {
        val job = activeJobs.remove(packageId) ?: return
        cancellingJobs[packageId] = job
        job.cancel()
        val pkg = catalog.find(packageId)
        _states.update { current ->
            if (activeJobs[packageId] == null) {
                val resetState = if (pkg != null) idleStateFor(pkg) else PackageInstallState.NotInstalled
                current + (packageId to resetState)
            } else {
                current
            }
        }
    }

    fun delete(pkg: ModelPackage) {
        cancel(pkg.id)
        store.delete(pkg)
        _states.update { it + (pkg.id to PackageInstallState.NotInstalled) }
    }

    private fun idleStateFor(pkg: ModelPackage): PackageInstallState =
        if (store.isInstalled(pkg)) PackageInstallState.Installed else PackageInstallState.NotInstalled

    private fun initialStates(): Map<String, PackageInstallState> =
        catalog.packages.associate { pkg ->
            pkg.id to idleStateFor(pkg)
        }
}
