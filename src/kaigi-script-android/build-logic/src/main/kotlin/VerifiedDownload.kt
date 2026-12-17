import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.DigestInputStream
import java.security.MessageDigest
import java.time.Duration
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.name

class VerifiedDownloadException(message: String, cause: Throwable? = null) : GradleException(message, cause)

private val SHA256_HEX = Regex("[0-9a-fA-F]{64}")

internal fun downloadVerified(source: URI, sha256: String, target: Path, offline: Boolean) {
    require(SHA256_HEX.matches(sha256)) { "not a SHA-256 hex digest: '$sha256'" }
    val expected = sha256.lowercase()
    if (target.exists() && sha256Of(target) == expected) return
    if (offline) {
        throw VerifiedDownloadException("$target is not cached and Gradle runs offline; run once online to fetch $source")
    }

    Files.createDirectories(target.parent)
    val partial = Files.createTempFile(target.parent, target.name, ".part")
    try {
        fetch(source, partial)
        val actual = sha256Of(partial)
        if (actual != expected) {
            throw VerifiedDownloadException("checksum mismatch for $source: expected $expected, got $actual")
        }
        Files.move(partial, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } finally {
        Files.deleteIfExists(partial)
    }
}

private fun fetch(source: URI, destination: Path) {
    val client = HttpClient.newBuilder()
        .followRedirects(HttpClient.Redirect.NORMAL)
        .connectTimeout(Duration.ofSeconds(30))
        .build()
    val request = HttpRequest.newBuilder(source).GET().build()
    val response = try {
        client.send(request, HttpResponse.BodyHandlers.ofFile(destination))
    } catch (e: IOException) {
        throw VerifiedDownloadException("download of $source failed: ${e.message}", e)
    }
    if (response.statusCode() != 200) {
        throw VerifiedDownloadException("download of $source failed: HTTP ${response.statusCode()}")
    }
}

private fun sha256Of(file: Path): String {
    val digest = MessageDigest.getInstance("SHA-256")
    DigestInputStream(file.inputStream(), digest).use { stream ->
        val buffer = ByteArray(1 shl 16)
        while (stream.read(buffer) != -1) {
            continue
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

@DisableCachingByDefault(because = "The download target is itself a cache outside the build directory")
abstract class VerifiedDownloadTask : DefaultTask() {
    @get:Input
    abstract val url: Property<String>

    @get:Input
    abstract val sha256: Property<String>

    @get:OutputFile
    abstract val target: RegularFileProperty

    @get:Internal
    abstract val offline: Property<Boolean>

    @TaskAction
    fun download() {
        downloadVerified(URI(url.get()), sha256.get(), target.get().asFile.toPath(), offline.get())
    }
}
