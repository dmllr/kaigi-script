import org.gradle.api.Project
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.getByType

internal const val BASE_PACKAGE = "com.eillance.kaigiscript"

internal val Project.libs: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun VersionCatalog.intVersion(alias: String): Int {
    val version = findVersion(alias).orElseThrow { IllegalStateException("version '$alias' missing in libs.versions.toml") }
    return version.requiredVersion.toIntOrNull()
        ?: throw IllegalStateException("version '$alias' is not an integer: '${version.requiredVersion}'")
}

internal fun VersionCatalog.library(alias: String): Provider<MinimalExternalModuleDependency> =
    findLibrary(alias).orElseThrow { IllegalStateException("library '$alias' missing in libs.versions.toml") }
