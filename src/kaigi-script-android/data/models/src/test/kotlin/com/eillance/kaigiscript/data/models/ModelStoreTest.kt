package com.eillance.kaigiscript.data.models

import java.nio.file.Files
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModelStoreTest {

    private val pkg = ModelPackage(
        id = "gtcrn",
        version = "simple",
        kind = ModelKind.DENOISER,
        engine = "gtcrn",
        tier = "standard",
        multilingual = false,
        languages = emptyList(),
        license = "MIT",
        displayName = "Light Noise Suppressor (GTCRN)",
        description = "Lightweight denoiser",
        installedBytes = 4,
        artifacts = listOf(
            ModelArtifact(
                url = "https://example.com/gtcrn.onnx",
                sha256 = "0".repeat(64),
                bytes = 4,
                unpack = UnpackSpec.PlainFile("gtcrn_simple.onnx"),
            ),
        ),
    )

    @Test
    fun tracksInstallationMarkerAndDeletion() {
        val root = Files.createTempDirectory("kaigi-store-test")
        try {
            val store = ModelStore(root)
            assertFalse(store.isInstalled(pkg))
            assertNull(store.installedDirectory(pkg))
            assertEquals(0L, store.totalInstalledBytes())

            val dir = store.directoryFor(pkg)
            Files.createDirectories(dir)
            dir.resolve("gtcrn_simple.onnx").writeBytes(byteArrayOf(1, 2, 3, 4))
            // Without install marker it is not considered complete
            assertFalse(store.isInstalled(pkg))

            store.markInstalled(pkg)
            assertTrue(store.isInstalled(pkg))
            assertEquals(dir, store.installedDirectory(pkg))
            assertEquals(4L, store.installedBytesOnDisk(pkg))
            assertTrue(store.totalInstalledBytes() >= 4L)

            store.delete(pkg)
            assertFalse(store.isInstalled(pkg))
            assertNull(store.installedDirectory(pkg))
            assertEquals(0L, store.installedBytesOnDisk(pkg))
            // Deleting a missing package is a safe no-op
            store.delete(pkg)

            // Deleting one version keeps sibling version directory intact
            val pkgV2 = pkg.copy(version = "v2")
            store.markInstalled(pkg)
            store.markInstalled(pkgV2)
            store.delete(pkg)
            assertFalse(store.isInstalled(pkg))
            assertTrue(store.isInstalled(pkgV2))

            // Non-existent root returns 0 bytes
            val missingRoot = root.resolve("does-not-exist")
            assertEquals(0L, ModelStore(missingRoot).totalInstalledBytes())
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
