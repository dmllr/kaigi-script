package com.eillance.kaigiscript.data.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

class CatalogFormatException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

enum class ModelKind {
    VOICE_DETECTOR,
    DENOISER,
    SPEAKER_EMBEDDING,
    RECOGNIZER,
    TRANSLATOR,
}

sealed interface UnpackSpec {
    data class PlainFile(val name: String) : UnpackSpec
    data class TarBz2(val entries: List<String>) : UnpackSpec
}

data class ModelArtifact(
    val url: String,
    val sha256: String,
    val bytes: Long,
    val unpack: UnpackSpec,
)

data class ModelPackage(
    val id: String,
    val version: String,
    val kind: ModelKind,
    val engine: String,
    val tier: String,
    val multilingual: Boolean,
    val languages: List<String>,
    val license: String,
    val displayName: String,
    val description: String,
    val installedBytes: Long,
    val artifacts: List<ModelArtifact>,
) {
    val downloadBytes: Long get() = artifacts.sumOf { it.bytes }
}

data class ModelCatalog(
    val version: Int,
    val packages: List<ModelPackage>,
) {
    private val byId: Map<String, ModelPackage> = packages.associateBy { it.id }

    fun find(id: String): ModelPackage? = byId[id]

    fun require(id: String): ModelPackage =
        byId[id] ?: throw NoSuchElementException("Unknown model package '$id'")

    fun ofKind(kind: ModelKind): List<ModelPackage> = packages.filter { it.kind == kind }

    companion object {
        private val SHA256_REGEX = Regex("^[0-9a-f]{64}$")
        private val SAFE_NAME_REGEX = Regex("^[A-Za-z0-9._-]+$")
        private val json = Json { ignoreUnknownKeys = false }

        fun parse(rawJson: String): ModelCatalog {
            val dto = try {
                json.decodeFromString<CatalogDto>(rawJson)
            } catch (e: SerializationException) {
                throw CatalogFormatException("Invalid catalog JSON: ${e.message}", e)
            } catch (e: IllegalArgumentException) {
                throw CatalogFormatException("Invalid catalog JSON: ${e.message}", e)
            }
            if (dto.version != 1) {
                throw CatalogFormatException("Unsupported catalog version: ${dto.version}")
            }
            val seenIds = mutableSetOf<String>()
            val packages = dto.packages.map { pkg ->
                validatePackage(pkg, seenIds)
            }
            return ModelCatalog(dto.version, packages)
        }

        private fun validatePackage(dto: PackageDto, seenIds: MutableSet<String>): ModelPackage {
            if (dto.id.isBlank() || !SAFE_NAME_REGEX.matches(dto.id)) {
                throw CatalogFormatException("Invalid package id '${dto.id}'")
            }
            if (!seenIds.add(dto.id)) {
                throw CatalogFormatException("Duplicate package id '${dto.id}'")
            }
            if (dto.version.isBlank() || !SAFE_NAME_REGEX.matches(dto.version)) {
                throw CatalogFormatException("Invalid version '${dto.version}' for '${dto.id}'")
            }
            val kind = try {
                ModelKind.valueOf(dto.kind)
            } catch (e: IllegalArgumentException) {
                throw CatalogFormatException("Unknown kind '${dto.kind}' for '${dto.id}'", e)
            }
            if (dto.displayName.isBlank() || dto.description.isBlank()) {
                throw CatalogFormatException("Package '${dto.id}' must include displayName and description")
            }
            if (dto.license.isBlank() || dto.engine.isBlank()) {
                throw CatalogFormatException("Package '${dto.id}' must include engine and license")
            }
            if (dto.installedBytes <= 0L) {
                throw CatalogFormatException("Package '${dto.id}' must have positive installedBytes")
            }
            if (dto.artifacts.isEmpty()) {
                throw CatalogFormatException("Package '${dto.id}' has no artifacts")
            }
            val artifacts = dto.artifacts.map { artifact -> validateArtifact(dto.id, artifact) }
            return ModelPackage(
                id = dto.id,
                version = dto.version,
                kind = kind,
                engine = dto.engine,
                tier = dto.tier,
                multilingual = dto.multilingual,
                languages = dto.languages,
                license = dto.license,
                displayName = dto.displayName,
                description = dto.description,
                installedBytes = dto.installedBytes,
                artifacts = artifacts,
            )
        }

        private fun validateArtifact(pkgId: String, dto: ArtifactDto): ModelArtifact {
            if (!dto.url.startsWith("https://")) {
                throw CatalogFormatException("Artifact URL for '$pkgId' must use HTTPS: '${dto.url}'")
            }
            val sha = dto.sha256.lowercase()
            if (!SHA256_REGEX.matches(sha)) {
                throw CatalogFormatException("Invalid SHA-256 for '$pkgId': '${dto.sha256}'")
            }
            if (dto.bytes <= 0L) {
                throw CatalogFormatException("Artifact bytes for '$pkgId' must be positive")
            }
            val unpack = when (dto.unpack.type) {
                "file" -> {
                    val name = dto.unpack.name
                        ?: throw CatalogFormatException("Plain file artifact for '$pkgId' lacks name")
                    requireSafeFileName(pkgId, name)
                    UnpackSpec.PlainFile(name)
                }
                "tar.bz2" -> {
                    val entries = dto.unpack.entries
                        ?: throw CatalogFormatException("tar.bz2 artifact for '$pkgId' lacks entries")
                    if (entries.isEmpty()) {
                        throw CatalogFormatException("tar.bz2 artifact for '$pkgId' has empty entries")
                    }
                    entries.forEach { requireSafeFileName(pkgId, it) }
                    UnpackSpec.TarBz2(entries)
                }
                else -> throw CatalogFormatException("Unsupported unpack type '${dto.unpack.type}' for '$pkgId'")
            }
            return ModelArtifact(dto.url, sha, dto.bytes, unpack)
        }

        private fun requireSafeFileName(pkgId: String, name: String) {
            if (name == "." || name == ".." || !SAFE_NAME_REGEX.matches(name)) {
                throw CatalogFormatException("Unsafe filename '$name' in package '$pkgId'")
            }
        }
    }
}

@Serializable
private data class CatalogDto(
    val version: Int,
    val packages: List<PackageDto>,
)

@Serializable
private data class PackageDto(
    val id: String,
    val version: String,
    val kind: String,
    val engine: String,
    val tier: String = "standard",
    val multilingual: Boolean = false,
    val languages: List<String> = emptyList(),
    val license: String,
    val displayName: String,
    val description: String,
    val installedBytes: Long,
    val artifacts: List<ArtifactDto>,
)

@Serializable
private data class ArtifactDto(
    val url: String,
    val sha256: String,
    val bytes: Long,
    val unpack: UnpackDto,
)

@Serializable
private data class UnpackDto(
    val type: String,
    @SerialName("name") val name: String? = null,
    @SerialName("entries") val entries: List<String>? = null,
)
