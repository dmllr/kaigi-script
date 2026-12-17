package com.eillance.kaigiscript.models

import com.eillance.kaigiscript.data.models.InstallStage
import com.eillance.kaigiscript.data.models.ModelArtifact
import com.eillance.kaigiscript.data.models.ModelCatalog
import com.eillance.kaigiscript.data.models.ModelInstaller
import com.eillance.kaigiscript.data.models.ModelKind
import com.eillance.kaigiscript.data.models.ModelPackage
import com.eillance.kaigiscript.data.models.ModelStore
import com.eillance.kaigiscript.data.models.UnpackSpec
import com.eillance.kaigiscript.settings.AppSettings
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ModelManagerTest {

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun testPackage(payload: ByteArray): ModelPackage = ModelPackage(
        id = "parakeet-ja",
        version = "35000",
        kind = ModelKind.RECOGNIZER,
        engine = "nemo_ctc",
        tier = "accurate",
        multilingual = false,
        languages = listOf("ja"),
        license = "CC-BY-4.0",
        displayName = "Parakeet",
        description = "JA ASR",
        installedBytes = payload.size.toLong(),
        artifacts = listOf(
            ModelArtifact(
                url = "https://example.com/model.int8.onnx",
                sha256 = sha256(payload),
                bytes = payload.size.toLong(),
                unpack = UnpackSpec.PlainFile("model.int8.onnx"),
            ),
        ),
    )

    @Test
    fun cancelResetsStateImmediatelyAndPreventsInstall() = runBlocking {
        val root = Files.createTempDirectory("kaigi-manager-cancel")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val payload = ByteArray(16_384) { (it % 251).toByte() }
            val pkg = testPackage(payload)
            val catalog = ModelCatalog(1, listOf(pkg))
            val store = ModelStore(root)

            val requestStarted = CompletableDeferred<Unit>()
            val releaseResponse = CompletableDeferred<Unit>()
            val client = HttpClient(MockEngine {
                requestStarted.complete(Unit)
                releaseResponse.await()
                respond(payload, HttpStatusCode.OK)
            })
            val manager = ModelManager(catalog, store, ModelInstaller(client, store), scope)

            manager.download(pkg)
            withTimeout(5_000) { requestStarted.await() }
            assertIs<PackageInstallState.Downloading>(manager.states.value[pkg.id])

            manager.cancel(pkg.id)
            // Must transition out of Downloading immediately without waiting for network/IO teardown
            assertEquals(PackageInstallState.NotInstalled, manager.states.value[pkg.id])

            releaseResponse.complete(Unit)
            assertFalse(store.isInstalled(pkg))
        } finally {
            scope.cancel()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun cancelThenImmediateRetryInstallsCleanly() = runBlocking {
        val root = Files.createTempDirectory("kaigi-manager-retry")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val payload = ByteArray(16_384) { (it % 241).toByte() }
            val pkg = testPackage(payload)
            val catalog = ModelCatalog(1, listOf(pkg))
            val store = ModelStore(root)

            val firstRequestStarted = CompletableDeferred<Unit>()
            var requestCount = 0
            val client = HttpClient(MockEngine {
                val n = ++requestCount
                if (n == 1) {
                    firstRequestStarted.complete(Unit)
                    CompletableDeferred<Unit>().await()
                }
                respond(payload, HttpStatusCode.OK)
            })
            val manager = ModelManager(catalog, store, ModelInstaller(client, store), scope)

            manager.download(pkg)
            withTimeout(5_000) { firstRequestStarted.await() }
            manager.cancel(pkg.id)
            assertEquals(PackageInstallState.NotInstalled, manager.states.value[pkg.id])

            manager.download(pkg)
            withTimeout(5_000) {
                manager.states.first { it[pkg.id] == PackageInstallState.Installed }
            }
            assertTrue(store.isInstalled(pkg))
            assertEquals(InstallStage.DOWNLOADING, InstallStage.entries.first())
        } finally {
            scope.cancel()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun missingForReflectsReactiveStatesMap() = runBlocking {
        val root = Files.createTempDirectory("kaigi-manager-missing")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val vad = testPackage(byteArrayOf(1)).copy(id = "silero-vad", kind = ModelKind.VOICE_DETECTOR, engine = "silero", languages = emptyList())
            val gtcrn = testPackage(byteArrayOf(2)).copy(id = "gtcrn", kind = ModelKind.DENOISER, engine = "gtcrn", languages = emptyList())
            val parakeet = testPackage(byteArrayOf(3))
            val campplus = testPackage(byteArrayOf(4)).copy(id = "campplus", kind = ModelKind.SPEAKER_EMBEDDING, engine = "3dspeaker", languages = emptyList())
            val catalog = ModelCatalog(1, listOf(vad, gtcrn, parakeet, campplus))
            val store = ModelStore(root)
            val client = HttpClient(MockEngine { respond(byteArrayOf(), HttpStatusCode.OK) })
            val manager = ModelManager(catalog, store, ModelInstaller(client, store), scope)
            val settings = AppSettings(sourceLanguage = "ja", autoTranslate = false)

            assertEquals(4, manager.missingFor(settings, manager.states.value).size)

            val allInstalled = catalog.packages.associate { it.id to PackageInstallState.Installed }
            assertEquals(emptyList(), manager.missingFor(settings, allInstalled))
        } finally {
            scope.cancel()
            root.toFile().deleteRecursively()
        }
    }
}
