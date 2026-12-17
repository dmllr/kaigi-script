package com.eillance.kaigiscript.data.models

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelInstallerTest {

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun tarBz2(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        BZip2CompressorOutputStream(out).use { bz ->
            TarArchiveOutputStream(bz).use { tar ->
                val dirEntry = TarArchiveEntry("pkg/")
                tar.putArchiveEntry(dirEntry)
                tar.closeArchiveEntry()
                for ((name, data) in entries) {
                    val entry = TarArchiveEntry(name)
                    entry.size = data.size.toLong()
                    tar.putArchiveEntry(entry)
                    tar.write(data)
                    tar.closeArchiveEntry()
                }
            }
        }
        return out.toByteArray()
    }

    @Test
    fun downloadsVerifiesAndInstallsPlainFileWithResume() = runTest {
        val root = Files.createTempDirectory("kaigi-installer-plain")
        try {
            val payload = "hello-onnx-model-bytes".encodeToByteArray()
            val pkg = ModelPackage(
                id = "gtcrn",
                version = "simple",
                kind = ModelKind.DENOISER,
                engine = "gtcrn",
                tier = "standard",
                multilingual = false,
                languages = emptyList(),
                license = "MIT",
                displayName = "GTCRN",
                description = "Denoiser",
                installedBytes = payload.size.toLong(),
                artifacts = listOf(
                    ModelArtifact(
                        url = "https://example.com/gtcrn.onnx",
                        sha256 = sha256(payload),
                        bytes = payload.size.toLong(),
                        unpack = UnpackSpec.PlainFile("gtcrn_simple.onnx"),
                    ),
                ),
            )

            // Seed a partial download to exercise HTTP 206 resume.
            val store = ModelStore(root)
            val partFile = store.stagingPartFile(pkg, 0)
            Files.createDirectories(partFile.parent)
            partFile.writeBytes(payload.copyOfRange(0, 6))

            var sawRangeHeader: String? = null
            val client = HttpClient(MockEngine { request ->
                sawRangeHeader = request.headers[HttpHeaders.Range]
                val remaining = payload.copyOfRange(6, payload.size)
                respond(
                    content = remaining,
                    status = HttpStatusCode.PartialContent,
                    headers = headersOf(HttpHeaders.ContentLength, remaining.size.toString()),
                )
            })

            val progressUpdates = mutableListOf<DownloadProgress>()
            val installer = ModelInstaller(client, store)
            val dir = installer.install(pkg) { progressUpdates += it }

            assertEquals("bytes=6-", sawRangeHeader)
            assertTrue(store.isInstalled(pkg))
            assertContentEquals(payload, dir.resolve("gtcrn_simple.onnx").readBytes())
            assertTrue(progressUpdates.isNotEmpty())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun unpacksTarBz2FilteringRequestedEntriesByBasename() = runTest {
        val root = Files.createTempDirectory("kaigi-installer-tar")
        try {
            val modelBytes = byteArrayOf(10, 20, 30, 40)
            val tokensBytes = "a 0\nb 1\n".encodeToByteArray()
            val archive = tarBz2(
                mapOf(
                    "nested-dir/model.int8.onnx" to modelBytes,
                    "nested-dir/tokens.txt" to tokensBytes,
                    "nested-dir/ignored.fp32.onnx" to byteArrayOf(99, 99),
                ),
            )
            val pkg = ModelPackage(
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
                installedBytes = (modelBytes.size + tokensBytes.size).toLong(),
                artifacts = listOf(
                    ModelArtifact(
                        url = "https://example.com/parakeet.tar.bz2",
                        sha256 = sha256(archive),
                        bytes = archive.size.toLong(),
                        unpack = UnpackSpec.TarBz2(listOf("model.int8.onnx", "tokens.txt")),
                    ),
                ),
            )
            val client = HttpClient(MockEngine {
                respond(archive, HttpStatusCode.OK)
            })
            val store = ModelStore(root)
            val dir = ModelInstaller(client, store).install(pkg)

            assertContentEquals(modelBytes, dir.resolve("model.int8.onnx").readBytes())
            assertContentEquals(tokensBytes, dir.resolve("tokens.txt").readBytes())
            assertTrue(!Files.exists(dir.resolve("ignored.fp32.onnx")))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun failsWithChecksumErrorOnCorruptedDownload() = runTest {
        val root = Files.createTempDirectory("kaigi-installer-badsha")
        try {
            val pkg = ModelPackage(
                id = "silero-vad",
                version = "v4",
                kind = ModelKind.VOICE_DETECTOR,
                engine = "silero",
                tier = "standard",
                multilingual = false,
                languages = emptyList(),
                license = "MIT",
                displayName = "Silero",
                description = "VAD",
                installedBytes = 4,
                artifacts = listOf(
                    ModelArtifact(
                        url = "https://example.com/silero.onnx",
                        sha256 = "f".repeat(64),
                        bytes = 4,
                        unpack = UnpackSpec.PlainFile("silero_vad.onnx"),
                    ),
                ),
            )
            val client = HttpClient(MockEngine { respond(byteArrayOf(1, 2, 3, 4), HttpStatusCode.OK) })
            val store = ModelStore(root)
            assertFailsWith<ModelInstallException.ChecksumMismatch> {
                ModelInstaller(client, store).install(pkg)
            }
            assertTrue(!store.isInstalled(pkg))
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun failsWithHttpStatusErrorOnServerError() = runTest {
        val root = Files.createTempDirectory("kaigi-installer-http")
        try {
            val pkg = ModelPackage(
                id = "silero-vad",
                version = "v4",
                kind = ModelKind.VOICE_DETECTOR,
                engine = "silero",
                tier = "standard",
                multilingual = false,
                languages = emptyList(),
                license = "MIT",
                displayName = "Silero",
                description = "VAD",
                installedBytes = 4,
                artifacts = listOf(
                    ModelArtifact(
                        url = "https://example.com/silero.onnx",
                        sha256 = "0".repeat(64),
                        bytes = 4,
                        unpack = UnpackSpec.PlainFile("silero_vad.onnx"),
                    ),
                ),
            )
            val client = HttpClient(MockEngine { respond("not found", HttpStatusCode.NotFound) })
            assertFailsWith<ModelInstallException.HttpFailure> {
                ModelInstaller(client, ModelStore(root)).install(pkg)
            }
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun skipsDownloadWhenAlreadyInstalledOrVerifiedPartExists() = runTest {
        val root = Files.createTempDirectory("kaigi-installer-cached")
        try {
            val payload = "verified-bytes".encodeToByteArray()
            val pkg = ModelPackage(
                id = "gtcrn",
                version = "simple",
                kind = ModelKind.DENOISER,
                engine = "gtcrn",
                tier = "standard",
                multilingual = false,
                languages = emptyList(),
                license = "MIT",
                displayName = "GTCRN",
                description = "Denoiser",
                installedBytes = payload.size.toLong(),
                artifacts = listOf(
                    ModelArtifact(
                        url = "https://example.com/gtcrn.onnx",
                        sha256 = sha256(payload),
                        bytes = payload.size.toLong(),
                        unpack = UnpackSpec.PlainFile("gtcrn_simple.onnx"),
                    ),
                ),
            )
            val store = ModelStore(root)
            val part = store.stagingPartFile(pkg, 0)
            Files.createDirectories(part.parent)
            part.writeBytes(payload)

            var requests = 0
            val client = HttpClient(MockEngine {
                requests++
                respond(payload, HttpStatusCode.OK)
            })
            val installer = ModelInstaller(client, store)
            val dir1 = installer.install(pkg)
            assertEquals(0, requests)
            assertContentEquals(payload, dir1.resolve("gtcrn_simple.onnx").readBytes())

            // Second install short-circuits immediately
            val progresses = mutableListOf<DownloadProgress>()
            val dir2 = installer.install(pkg) { progresses += it }
            assertEquals(dir1, dir2)
            assertEquals(1f, progresses.last().fraction)
            assertEquals(0, requests)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun reportsMissingTarEntryAndNetworkFailure() = runTest {
        val root = Files.createTempDirectory("kaigi-installer-err")
        try {
            val archive = tarBz2(mapOf("dir/other.txt" to "hi".encodeToByteArray()))
            val pkg = ModelPackage(
                id = "bad-tar",
                version = "1",
                kind = ModelKind.RECOGNIZER,
                engine = "nemo_ctc",
                tier = "accurate",
                multilingual = false,
                languages = listOf("ja"),
                license = "MIT",
                displayName = "Bad",
                description = "Bad",
                installedBytes = 10,
                artifacts = listOf(
                    ModelArtifact(
                        url = "https://example.com/bad.tar.bz2",
                        sha256 = sha256(archive),
                        bytes = archive.size.toLong(),
                        unpack = UnpackSpec.TarBz2(listOf("model.int8.onnx")),
                    ),
                ),
            )
            val client = HttpClient(MockEngine { respond(archive, HttpStatusCode.OK) })
            assertFailsWith<ModelInstallException.UnpackFailure> {
                ModelInstaller(client, ModelStore(root)).install(pkg)
            }

            val root2 = Files.createTempDirectory("kaigi-installer-neterr")
            try {
                val failingClient = HttpClient(MockEngine { throw java.io.IOException("boom") })
                assertFailsWith<ModelInstallException.NetworkFailure> {
                    ModelInstaller(failingClient, ModelStore(root2)).install(pkg)
                }
            } finally {
                root2.toFile().deleteRecursively()
            }
        } finally {
            root.toFile().deleteRecursively()
        }
        assertEquals(0f, DownloadProgress("x", 0L, 0L).fraction)
        assertEquals(0.5f, DownloadProgress("x", 5L, 10L).fraction)
    }

    @Test
    fun resetsOversizedPartFileAndHandlesServerIgnoringRange() = runTest {
        val root = Files.createTempDirectory("kaigi-installer-reset")
        try {
            val payload = "abcdef1234".encodeToByteArray()
            val pkg = ModelPackage(
                id = "gtcrn",
                version = "simple",
                kind = ModelKind.DENOISER,
                engine = "gtcrn",
                tier = "standard",
                multilingual = false,
                languages = emptyList(),
                license = "MIT",
                displayName = "GTCRN",
                description = "Denoiser",
                installedBytes = payload.size.toLong(),
                artifacts = listOf(
                    ModelArtifact(
                        url = "https://example.com/gtcrn.onnx",
                        sha256 = sha256(payload),
                        bytes = payload.size.toLong(),
                        unpack = UnpackSpec.PlainFile("gtcrn_simple.onnx"),
                    ),
                ),
            )
            val store = ModelStore(root)
            val part = store.stagingPartFile(pkg, 0)
            Files.createDirectories(part.parent)
            // Oversized stale part file must be discarded
            part.writeBytes(ByteArray(payload.size + 5))
            val client = HttpClient(MockEngine { respond(payload, HttpStatusCode.OK) })
            val dir = ModelInstaller(client, store).install(pkg)
            assertContentEquals(payload, dir.resolve("gtcrn_simple.onnx").readBytes())

            // Server returning 200 OK instead of 206 Partial Content truncates and overwrites
            store.delete(pkg)
            Files.createDirectories(part.parent)
            part.writeBytes("ab".encodeToByteArray())
            val dir2 = ModelInstaller(client, store).install(pkg)
            assertContentEquals(payload, dir2.resolve("gtcrn_simple.onnx").readBytes())

            // Full-size corrupted part file must be discarded and re-downloaded
            store.delete(pkg)
            Files.createDirectories(part.parent)
            part.writeBytes(ByteArray(payload.size) { 0x55 })
            val dir3 = ModelInstaller(client, store).install(pkg)
            assertContentEquals(payload, dir3.resolve("gtcrn_simple.onnx").readBytes())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun reportsDownloadVerifyAndUnpackStagesForTarBz2() = runTest {
        val root = Files.createTempDirectory("kaigi-installer-stages")
        try {
            val modelBytes = ByteArray(150_000) { (it % 251).toByte() }
            val tokensBytes = "a 0\nb 1\n".encodeToByteArray()
            val archive = tarBz2(
                mapOf(
                    "pkg/model.int8.onnx" to modelBytes,
                    "pkg/tokens.txt" to tokensBytes,
                    "pkg/trailing.wav" to ByteArray(20_000) { 7 },
                ),
            )
            val pkg = ModelPackage(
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
                installedBytes = (modelBytes.size + tokensBytes.size).toLong(),
                artifacts = listOf(
                    ModelArtifact(
                        url = "https://example.com/parakeet.tar.bz2",
                        sha256 = sha256(archive),
                        bytes = archive.size.toLong(),
                        unpack = UnpackSpec.TarBz2(listOf("model.int8.onnx", "tokens.txt")),
                    ),
                ),
            )
            val client = HttpClient(MockEngine { respond(archive, HttpStatusCode.OK) })
            val store = ModelStore(root)
            val updates = mutableListOf<DownloadProgress>()
            val dir = ModelInstaller(client, store).install(pkg) { updates += it }

            assertContentEquals(modelBytes, dir.resolve("model.int8.onnx").readBytes())
            assertContentEquals(tokensBytes, dir.resolve("tokens.txt").readBytes())

            val stages = updates.map { it.stage }.distinct()
            assertEquals(
                listOf(InstallStage.DOWNLOADING, InstallStage.VERIFYING, InstallStage.UNPACKING),
                stages,
            )
            assertEquals(1f, updates.last().fraction)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun cancelsPromptlyDuringSha256AndTarBz2Unpack() = runTest {
        val root = Files.createTempDirectory("kaigi-installer-cancel")
        try {
            val modelBytes = ByteArray(300_000) { (it * 31 % 251).toByte() }
            val archive = tarBz2(mapOf("pkg/model.int8.onnx" to modelBytes))
            val pkg = ModelPackage(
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
                installedBytes = modelBytes.size.toLong(),
                artifacts = listOf(
                    ModelArtifact(
                        url = "https://example.com/parakeet.tar.bz2",
                        sha256 = sha256(archive),
                        bytes = archive.size.toLong(),
                        unpack = UnpackSpec.TarBz2(listOf("model.int8.onnx")),
                    ),
                ),
            )
            val store = ModelStore(root)
            val client = HttpClient(MockEngine { respond(archive, HttpStatusCode.OK) })
            val installer = ModelInstaller(client, store)

            // 1) Cancel during VERIFYING
            var verifyCancelled = false
            val verifyJob = launch {
                try {
                    installer.install(pkg) { progress ->
                        if (progress.stage == InstallStage.VERIFYING) {
                            throw CancellationException("cancel-verify")
                        }
                    }
                } catch (_: CancellationException) {
                    verifyCancelled = true
                }
            }
            verifyJob.join()
            assertTrue(verifyCancelled)
            assertFalse(store.isInstalled(pkg))
            // Downloaded part remains intact for resume without re-downloading
            assertTrue(store.stagingPartFile(pkg, 0).exists())

            // 2) Cancel via job.cancel() during UNPACKING (cooperative ensureActive check)
            var unpackCancelled = false
            lateinit var unpackJob: kotlinx.coroutines.Job
            unpackJob = launch {
                try {
                    installer.install(pkg) { progress ->
                        if (progress.stage == InstallStage.UNPACKING) {
                            unpackJob.cancel()
                        }
                    }
                } catch (_: CancellationException) {
                    unpackCancelled = true
                }
            }
            unpackJob.join()
            assertTrue(unpackCancelled)
            assertFalse(store.isInstalled(pkg))
            assertFalse(store.stagingDirectoryFor(pkg).resolve("unpacked").exists())
            assertTrue(store.stagingPartFile(pkg, 0).exists())
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun preservesPartFileOnIncompleteDownloadAndIgnoresLegacyStalePart() = runTest {
        val root = Files.createTempDirectory("kaigi-installer-incomplete")
        try {
            val payload = ByteArray(1024) { (it % 127).toByte() }
            val pkg = ModelPackage(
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
            val store = ModelStore(root)
            // Seed a legacy untagged staging file from an older catalog artifact
            val stagingDir = store.stagingDirectoryFor(pkg)
            Files.createDirectories(stagingDir)
            val legacyPart = stagingDir.resolve("artifact-0.part")
            legacyPart.writeBytes(ByteArray(300) { 9 })

            var attempt = 0
            val seenRanges = mutableListOf<String?>()
            val client = HttpClient(MockEngine { request ->
                attempt++
                seenRanges += request.headers[HttpHeaders.Range]
                if (attempt == 1) {
                    // Server drops connection halfway through
                    respond(payload.copyOfRange(0, 400), HttpStatusCode.OK)
                } else {
                    val remaining = payload.copyOfRange(400, payload.size)
                    respond(
                        content = remaining,
                        status = HttpStatusCode.PartialContent,
                        headers = headersOf(HttpHeaders.ContentLength, remaining.size.toString()),
                    )
                }
            })

            val installer = ModelInstaller(client, store)
            assertFailsWith<ModelInstallException.NetworkFailure> {
                installer.install(pkg)
            }
            assertNull(seenRanges[0], "Legacy stale part must not be used for Range resume")
            assertEquals(400L, store.stagingPartFile(pkg, 0).fileSize())

            val dir = installer.install(pkg)
            assertEquals("bytes=400-", seenRanges[1])
            assertContentEquals(payload, dir.resolve("model.int8.onnx").readBytes())
            assertFalse(legacyPart.exists())
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
