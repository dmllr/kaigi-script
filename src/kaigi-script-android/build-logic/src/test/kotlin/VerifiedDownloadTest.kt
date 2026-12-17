import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.net.URI
import java.security.MessageDigest
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class VerifiedDownloadTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun reusesCachedFileWithMatchingChecksum() {
        val file = temp.newFile("cached.bin")
        file.writeBytes(byteArrayOf(1, 2, 3, 4))
        val digest = MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            .joinToString("") { "%02x".format(it) }

        downloadVerified(URI("https://example.invalid/file"), digest, file.toPath(), offline = true)
        assertEquals(4, file.length())
    }

    @Test
    fun failsWhenOfflineAndMissing() {
        val target = temp.root.toPath().resolve("missing.bin")
        val sha = "0".repeat(64)
        assertFailsWith<VerifiedDownloadException> {
            downloadVerified(URI("https://example.invalid/file"), sha, target, offline = true)
        }
    }

    @Test
    fun rejectsMalformedSha256() {
        val target = temp.root.toPath().resolve("x.bin")
        assertFailsWith<IllegalArgumentException> {
            downloadVerified(URI("https://example.invalid/file"), "not-a-hash", target, offline = true)
        }
    }
}
