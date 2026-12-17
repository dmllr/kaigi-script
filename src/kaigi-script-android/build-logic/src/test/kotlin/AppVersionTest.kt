import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppVersionTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun parsesValidVersion() {
        val v = AppVersion.parse("MAJOR=1\nMINOR=2\nREVISION=3\nBUILD=4\nRELEASE=5\n")
        assertEquals("1.2.3.4", v.name)
        assertEquals(5, v.versionCode)
    }

    @Test
    fun rejectsMissingKeyOrZeroBuild() {
        assertFailsWith<AppVersionException> {
            AppVersion.parse("MAJOR=1\nMINOR=0\n")
        }
        assertFailsWith<AppVersionException> {
            AppVersion.parse("MAJOR=0\nMINOR=1\nREVISION=0\nBUILD=0\nRELEASE=1\n")
        }
    }

    @Test
    fun bumpsBuildAndReleaseInPlace() {
        val file = temp.newFile("VERSION")
        file.writeText("# comment\nMAJOR=0\nMINOR=1\nREVISION=0\nBUILD=3\nRELEASE=2\n")
        val debugBump = AppVersion.bump(file, VersionBump.BUILD)
        assertEquals("0.1.0.4", debugBump.name)
        assertEquals(2, debugBump.versionCode)

        val releaseBump = AppVersion.bump(file, VersionBump.BUILD_AND_RELEASE)
        assertEquals("0.1.0.5", releaseBump.name)
        assertEquals(3, releaseBump.versionCode)
        assertEquals("# comment\nMAJOR=0\nMINOR=1\nREVISION=0\nBUILD=5\nRELEASE=3\n", file.readText())
    }

    @Test
    fun policyMatchesTaskTypes() {
        assertEquals(VersionBump.NONE, VersionBumpPolicy.bump("true", null, listOf("assembleRelease")))
        assertEquals(VersionBump.NONE, VersionBumpPolicy.bump(null, "true", listOf("assembleDebug")))
        assertEquals(VersionBump.NONE, VersionBumpPolicy.bump(null, null, listOf(":app:testDebugUnitTest", "check")))
        assertEquals(VersionBump.BUILD, VersionBumpPolicy.bump(null, null, listOf(":app:assembleDebug")))
        assertEquals(VersionBump.BUILD_AND_RELEASE, VersionBumpPolicy.bump(null, null, listOf(":app:assembleRelease")))
        assertEquals(VersionBump.BUILD_AND_RELEASE, VersionBumpPolicy.bump(null, null, listOf("bundle")))
    }
}
