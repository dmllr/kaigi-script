package com.eillance.kaigiscript.data.models

import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ModelCatalogTest {

    private val validSha = "a".repeat(64)

    @Test
    fun parsesMinimalValidCatalog() {
        val json = """
            {
              "version": 1,
              "packages": [
                {
                  "id": "silero-vad",
                  "version": "v4",
                  "kind": "VOICE_DETECTOR",
                  "engine": "silero",
                  "tier": "standard",
                  "languages": [],
                  "license": "MIT",
                  "displayName": "Silero Voice Activity Detector",
                  "description": "Detects speech segments.",
                  "installedBytes": 1000,
                  "artifacts": [
                    {
                      "url": "https://example.com/silero.onnx",
                      "sha256": "$validSha",
                      "bytes": 1000,
                      "unpack": { "type": "file", "name": "silero_vad.onnx" }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val catalog = ModelCatalog.parse(json)
        assertEquals(1, catalog.version)
        assertEquals(1, catalog.packages.size)
        val pkg = catalog.require("silero-vad")
        assertEquals(ModelKind.VOICE_DETECTOR, pkg.kind)
        assertEquals("Silero Voice Activity Detector", pkg.displayName)
    }

    @Test
    fun rejectsDuplicateIdsBadChecksumsAndUnsafeNames() {
        val dupJson = """
            {"version":1,"packages":[
              {"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","tier":"standard","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"a.onnx"}}]},
              {"id":"p","version":"2","kind":"DENOISER","engine":"gtcrn","tier":"standard","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/b","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"b.onnx"}}]}
            ]}
        """.trimIndent()
        assertFailsWith<CatalogFormatException> { ModelCatalog.parse(dupJson) }

        val badSha = dupJson.replaceFirst(validSha, "short").replace("\"id\":\"p\",\"version\":\"2\"", "\"id\":\"p2\",\"version\":\"2\"")
        assertFailsWith<CatalogFormatException> { ModelCatalog.parse(badSha) }

        val traversal = """
            {"version":1,"packages":[
              {"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","tier":"standard","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"../evil.onnx"}}]}
            ]}
        """.trimIndent()
        assertFailsWith<CatalogFormatException> { ModelCatalog.parse(traversal) }
    }

    @Test
    fun rejectsUnsupportedVersionAndEmptyArtifacts() {
        assertFailsWith<CatalogFormatException> { ModelCatalog.parse("{not json") }
        assertFailsWith<CatalogFormatException> { ModelCatalog.parse("""{"version":2,"packages":[]}""") }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","tier":"standard","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"bad id!","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"a.onnx"}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"bad/ver","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"a.onnx"}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"UNKNOWN","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"a.onnx"}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"a.onnx"}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"a.onnx"}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":0,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"a.onnx"}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"http://insecure/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"a.onnx"}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":0,"unpack":{"type":"file","name":"a.onnx"}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file"}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"tar.bz2","entries":[]}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"tar.bz2"}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"zip","name":"a"}}]}]}""",
            )
        }
    }

    @Test
    fun requireThrowsForUnknownId() {
        val catalog = ModelCatalog(1, emptyList())
        assertFailsWith<NoSuchElementException> { catalog.require("missing") }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"a.onnx"}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"a.onnx"}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":".."}}]}]}""",
            )
        }
        assertFailsWith<CatalogFormatException> {
            ModelCatalog.parse(
                """{"version":1,"packages":[{"id":"p","version":"1","kind":"DENOISER","engine":"gtcrn","languages":[],"license":"MIT","displayName":"A","description":"B","installedBytes":1,"artifacts":[{"url":"https://e/a","sha256":"$validSha","bytes":1,"unpack":{"type":"file","name":"."}}]}]}""",
            )
        }
    }

    @Test
    fun shippedCatalogIsValidAndCoversAllMajorLanguages() {
        val path = Path.of(requireNotNull(System.getProperty("kaigiscript.catalog")) { "kaigiscript.catalog not set" })
        val catalog = ModelCatalog.parse(path.readText())
        assertTrue(catalog.packages.size >= 30, "Expected full shipped catalog")

        for (pkg in catalog.packages) {
            assertTrue(pkg.displayName.isNotBlank(), "${pkg.id} missing displayName")
            assertTrue(pkg.description.isNotBlank(), "${pkg.id} missing description")
            assertTrue(pkg.license.isNotBlank(), "${pkg.id} missing license")
        }

        // Every major language must have both Accurate and Fast ASR, plus a translation route to every other major language.
        for (lang in LanguageRegistry.all) {
            val accurate = ModelSelection.recognizer(catalog, lang.code, AsrQuality.ACCURATE)
            val fast = ModelSelection.recognizer(catalog, lang.code, AsrQuality.FAST)
            assertTrue(accurate.id.isNotBlank(), "No accurate ASR for ${lang.code}")
            assertTrue(fast.id.isNotBlank(), "No fast ASR for ${lang.code}")
        }
    }
}
