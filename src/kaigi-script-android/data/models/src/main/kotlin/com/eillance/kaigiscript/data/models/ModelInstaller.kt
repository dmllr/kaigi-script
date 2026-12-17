package com.eillance.kaigiscript.data.models

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.inputStream

enum class InstallStage {
    DOWNLOADING,
    VERIFYING,
    UNPACKING,
}

data class DownloadProgress(
    val packageId: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val stage: InstallStage = InstallStage.DOWNLOADING,
) {
    val fraction: Float
        get() = if (totalBytes <= 0L) 0f else (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
}

sealed class ModelInstallException(message: String, cause: Throwable? = null) : RuntimeException(message, cause) {
    class HttpFailure(val status: Int, url: String) :
        ModelInstallException("Download failed with HTTP $status for $url")

    class NetworkFailure(url: String, cause: Throwable) :
        ModelInstallException("Network error downloading $url: ${cause.message}", cause)

    class ChecksumMismatch(url: String, expected: String, actual: String) :
        ModelInstallException("SHA-256 mismatch for $url: expected $expected, got $actual")

    class UnpackFailure(packageId: String, reason: String, cause: Throwable? = null) :
        ModelInstallException("Failed to unpack $packageId: $reason", cause)
}

/**
 * Downloads, resumes, SHA-256 verifies, and atomically installs model packages into [ModelStore].
 */
class ModelInstaller(
    private val httpClient: HttpClient,
    private val store: ModelStore,
) {
    suspend fun install(
        pkg: ModelPackage,
        onProgress: (DownloadProgress) -> Unit = {},
    ): Path = withContext(Dispatchers.IO) {
        store.installedDirectory(pkg)?.let { existing ->
            onProgress(DownloadProgress(pkg.id, pkg.downloadBytes, pkg.downloadBytes, InstallStage.DOWNLOADING))
            return@withContext existing
        }

        val stagingDir = store.stagingDirectoryFor(pkg)
        val unpackedDir = stagingDir.resolve("unpacked")
        prepareStagingDirectory(pkg, stagingDir, unpackedDir)

        val totalBytes = pkg.downloadBytes
        var completedArtifactsBytes = 0L

        try {
            pkg.artifacts.forEachIndexed { index, artifact ->
                currentCoroutineContext().ensureActive()
                val partFile = store.stagingPartFile(pkg, index)
                val alreadyVerified = downloadArtifact(
                    pkgId = pkg.id,
                    artifact = artifact,
                    partFile = partFile,
                    baseCompleted = completedArtifactsBytes,
                    totalBytes = totalBytes,
                    onProgress = onProgress,
                )
                if (!alreadyVerified) {
                    verifySha256(pkg.id, artifact, partFile, onProgress)
                }
                unpackArtifact(pkg.id, artifact, partFile, unpackedDir, onProgress)
                Files.deleteIfExists(partFile)
                completedArtifactsBytes += artifact.bytes
            }

            currentCoroutineContext().ensureActive()
            Files.writeString(unpackedDir.resolve(ModelStore.COMPLETE_MARKER), "${pkg.id}:${pkg.version}\n")
            val targetDir = store.directoryFor(pkg)
            store.deleteRecursively(targetDir)
            Files.createDirectories(targetDir.parent)
            moveDirectory(unpackedDir, targetDir)
            store.deleteRecursively(stagingDir)
            val finalStage = if (pkg.artifacts.last().unpack is UnpackSpec.TarBz2) {
                InstallStage.UNPACKING
            } else {
                InstallStage.DOWNLOADING
            }
            onProgress(DownloadProgress(pkg.id, totalBytes, totalBytes, finalStage))
            targetDir
        } catch (e: CancellationException) {
            store.deleteRecursively(unpackedDir)
            throw e
        } catch (e: ModelInstallException) {
            throw e
        } catch (e: IOException) {
            throw ModelInstallException.UnpackFailure(pkg.id, e.message ?: "I/O error", e)
        }
    }

    private fun prepareStagingDirectory(pkg: ModelPackage, stagingDir: Path, unpackedDir: Path) {
        Files.createDirectories(stagingDir)
        val keepPartNames = pkg.artifacts.indices.map { store.stagingPartFile(pkg, it).fileName.toString() }.toSet()
        Files.list(stagingDir).use { entries ->
            entries.forEach { entry ->
                if (entry.fileName.toString() !in keepPartNames) {
                    store.deleteRecursively(entry)
                }
            }
        }
        Files.createDirectories(unpackedDir)
    }

    private suspend fun downloadArtifact(
        pkgId: String,
        artifact: ModelArtifact,
        partFile: Path,
        baseCompleted: Long,
        totalBytes: Long,
        onProgress: (DownloadProgress) -> Unit,
    ): Boolean {
        Files.createDirectories(partFile.parent)
        val existingBytes = if (partFile.exists()) partFile.fileSize() else 0L
        if (existingBytes == artifact.bytes) {
            onProgress(DownloadProgress(pkgId, (baseCompleted + existingBytes).coerceAtMost(totalBytes), totalBytes, InstallStage.DOWNLOADING))
            if (sha256Of(pkgId, partFile, artifact.bytes, onProgress) == artifact.sha256) {
                return true
            }
            Files.deleteIfExists(partFile)
        } else if (existingBytes > artifact.bytes) {
            Files.deleteIfExists(partFile)
        }
        val resumeOffset = if (partFile.exists()) partFile.fileSize() else 0L

        val progressStep = progressStepFor(totalBytes)
        try {
            httpClient.prepareGet(artifact.url) {
                if (resumeOffset > 0L) {
                    header(HttpHeaders.Range, "bytes=$resumeOffset-")
                }
            }.execute { response ->
                val append = resumeOffset > 0L && response.status == HttpStatusCode.PartialContent
                if (!response.status.isSuccess()) {
                    throw ModelInstallException.HttpFailure(response.status.value, artifact.url)
                }
                val startOffset = if (append) resumeOffset else 0L
                val openOptions = if (append) {
                    arrayOf(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)
                } else {
                    arrayOf(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
                }
                val channel = response.bodyAsChannel()
                val buffer = ByteArray(BUFFER_SIZE)
                var written = startOffset
                var lastReported = startOffset
                Files.newOutputStream(partFile, *openOptions).use { out ->
                    while (!channel.isClosedForRead) {
                        currentCoroutineContext().ensureActive()
                        val read = channel.readAvailable(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        written += read
                        if (written - lastReported >= progressStep || written >= artifact.bytes) {
                            lastReported = written
                            onProgress(
                                DownloadProgress(
                                    pkgId,
                                    (baseCompleted + written).coerceAtMost(totalBytes),
                                    totalBytes,
                                    InstallStage.DOWNLOADING,
                                ),
                            )
                        }
                    }
                }
                if (written < artifact.bytes) {
                    throw IOException("Incomplete download: received $written of ${artifact.bytes} bytes")
                }
            }
            return false
        } catch (e: CancellationException) {
            throw e
        } catch (e: ModelInstallException) {
            throw e
        } catch (e: Exception) {
            throw ModelInstallException.NetworkFailure(artifact.url, e)
        }
    }

    private suspend fun verifySha256(
        pkgId: String,
        artifact: ModelArtifact,
        file: Path,
        onProgress: (DownloadProgress) -> Unit,
    ) {
        val actual = sha256Of(pkgId, file, artifact.bytes, onProgress)
        if (actual != artifact.sha256) {
            Files.deleteIfExists(file)
            throw ModelInstallException.ChecksumMismatch(artifact.url, artifact.sha256, actual)
        }
    }

    private suspend fun unpackArtifact(
        pkgId: String,
        artifact: ModelArtifact,
        partFile: Path,
        outputDir: Path,
        onProgress: (DownloadProgress) -> Unit,
    ) {
        currentCoroutineContext().ensureActive()
        when (val spec = artifact.unpack) {
            is UnpackSpec.PlainFile -> {
                val dest = outputDir.resolve(spec.name)
                Files.move(partFile, dest, StandardCopyOption.REPLACE_EXISTING)
            }
            is UnpackSpec.TarBz2 -> {
                val wanted = spec.entries.toSet()
                val found = mutableSetOf<String>()
                val totalCompressed = artifact.bytes
                val progressStep = progressStepFor(totalCompressed)
                var lastReported = 0L
                onProgress(DownloadProgress(pkgId, 0L, totalCompressed, InstallStage.UNPACKING))
                CountingInputStream(partFile.inputStream()).use { counting ->
                    BufferedInputStream(counting, BUFFER_SIZE).use { raw ->
                        BZip2CompressorInputStream(raw).use { bz ->
                            TarArchiveInputStream(bz).use { tar ->
                                val buffer = ByteArray(BUFFER_SIZE)
                                var entry = tar.nextEntry
                                while (entry != null) {
                                    currentCoroutineContext().ensureActive()
                                    if (!entry.isDirectory) {
                                        val baseName = entry.name.substringAfterLast('/')
                                        if (baseName in wanted) {
                                            val dest = outputDir.resolve(baseName).normalize()
                                            if (!dest.startsWith(outputDir.normalize())) {
                                                throw ModelInstallException.UnpackFailure(pkgId, "Unsafe tar entry: ${entry.name}")
                                            }
                                            BufferedOutputStream(Files.newOutputStream(dest), BUFFER_SIZE).use { out ->
                                                while (true) {
                                                    currentCoroutineContext().ensureActive()
                                                    val read = tar.read(buffer)
                                                    if (read <= 0) break
                                                    out.write(buffer, 0, read)
                                                    val consumed = counting.bytesRead.coerceAtMost(totalCompressed)
                                                    if (consumed - lastReported >= progressStep) {
                                                        lastReported = consumed
                                                        onProgress(DownloadProgress(pkgId, consumed, totalCompressed, InstallStage.UNPACKING))
                                                    }
                                                }
                                            }
                                            found += baseName
                                            if (found.size == wanted.size) break
                                        }
                                    }
                                    entry = tar.nextEntry
                                }
                            }
                        }
                    }
                }
                val missing = wanted - found
                if (missing.isNotEmpty()) {
                    throw ModelInstallException.UnpackFailure(pkgId, "Missing expected archive entries: $missing")
                }
                onProgress(DownloadProgress(pkgId, totalCompressed, totalCompressed, InstallStage.UNPACKING))
            }
        }
    }

    private fun moveDirectory(source: Path, target: Path) {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: IOException) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private suspend fun sha256Of(
        pkgId: String,
        file: Path,
        expectedBytes: Long,
        onProgress: (DownloadProgress) -> Unit,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val progressStep = progressStepFor(expectedBytes)
        var hashed = 0L
        var lastReported = 0L
        onProgress(DownloadProgress(pkgId, 0L, expectedBytes, InstallStage.VERIFYING))
        DigestInputStream(BufferedInputStream(file.inputStream(), BUFFER_SIZE), digest).use { stream ->
            val buf = ByteArray(BUFFER_SIZE)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = stream.read(buf)
                if (read == -1) break
                hashed += read
                if (hashed - lastReported >= progressStep) {
                    lastReported = hashed
                    onProgress(DownloadProgress(pkgId, hashed.coerceAtMost(expectedBytes), expectedBytes, InstallStage.VERIFYING))
                }
            }
        }
        onProgress(DownloadProgress(pkgId, expectedBytes, expectedBytes, InstallStage.VERIFYING))
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun progressStepFor(totalBytes: Long): Long =
        (totalBytes / 200L).coerceIn(1L, MAX_PROGRESS_STEP_BYTES)

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        @Volatile
        var bytesRead: Long = 0L
            private set

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) bytesRead += count
            return count
        }
    }

    private companion object {
        const val BUFFER_SIZE = 1 shl 16
        const val MAX_PROGRESS_STEP_BYTES = 256L * 1024L
    }
}
