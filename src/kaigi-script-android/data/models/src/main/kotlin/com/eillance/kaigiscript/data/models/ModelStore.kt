package com.eillance.kaigiscript.data.models

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.isRegularFile

/**
 * Manages installed model directories under `<root>/<id>/<version>/` with a completion marker file.
 */
class ModelStore(val root: Path) {

    fun directoryFor(pkg: ModelPackage): Path = root.resolve(pkg.id).resolve(pkg.version)

    fun stagingDirectoryFor(pkg: ModelPackage): Path = root.resolve(".staging").resolve("${pkg.id}-${pkg.version}")

    fun stagingPartFile(pkg: ModelPackage, artifactIndex: Int): Path {
        val hashPrefix = pkg.artifacts[artifactIndex].sha256.take(12)
        return stagingDirectoryFor(pkg).resolve("artifact-$artifactIndex-$hashPrefix.part")
    }

    fun isInstalled(pkg: ModelPackage): Boolean {
        val dir = directoryFor(pkg)
        return Files.isRegularFile(dir.resolve(COMPLETE_MARKER))
    }

    fun installedDirectory(pkg: ModelPackage): Path? =
        if (isInstalled(pkg)) directoryFor(pkg) else null

    fun markInstalled(pkg: ModelPackage) {
        val dir = directoryFor(pkg)
        Files.createDirectories(dir)
        Files.writeString(dir.resolve(COMPLETE_MARKER), "${pkg.id}:${pkg.version}\n")
    }

    fun installedBytesOnDisk(pkg: ModelPackage): Long {
        val dir = installedDirectory(pkg) ?: return 0L
        return directoryBytes(dir)
    }

    fun totalInstalledBytes(): Long {
        if (!root.exists()) return 0L
        return directoryBytes(root)
    }

    fun delete(pkg: ModelPackage) {
        deleteRecursively(directoryFor(pkg))
        val idDir = root.resolve(pkg.id)
        if (Files.isDirectory(idDir)) {
            Files.list(idDir).use { stream ->
                if (!stream.findFirst().isPresent) {
                    Files.deleteIfExists(idDir)
                }
            }
        }
        deleteRecursively(stagingDirectoryFor(pkg))
    }

    internal fun deleteRecursively(path: Path) {
        if (!path.exists()) return
        Files.walk(path).use { stream ->
            stream.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
        }
    }

    private fun directoryBytes(dir: Path): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        Files.walk(dir).use { stream ->
            stream.forEach { path ->
                if (path.isRegularFile() && path.fileName.toString() != COMPLETE_MARKER) {
                    total += path.fileSize()
                }
            }
        }
        return total
    }

    companion object {
        const val COMPLETE_MARKER = ".installed"
    }
}
