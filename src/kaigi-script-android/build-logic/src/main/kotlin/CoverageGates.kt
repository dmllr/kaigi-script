/**
 * Minimum line and branch coverage in percent for a module (ADR-0002), or null when report-only.
 */
internal fun minimumCoveragePercent(projectPath: String): Int? = when {
    projectPath.startsWith(":core:") -> 90
    projectPath.startsWith(":data:") -> 80
    else -> null
}
