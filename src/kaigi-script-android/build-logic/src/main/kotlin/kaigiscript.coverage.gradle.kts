import kotlinx.kover.gradle.plugin.dsl.CoverageUnit

plugins {
    id("org.jetbrains.kotlinx.kover")
}

val minimumPercent = minimumCoveragePercent(path)
if (minimumPercent != null) {
    kover {
        reports {
            verify {
                rule("Coverage gate for $path (ADR-0002)") {
                    bound {
                        coverageUnits = CoverageUnit.LINE
                        minValue = minimumPercent
                    }
                    bound {
                        coverageUnits = CoverageUnit.BRANCH
                        minValue = minimumPercent
                    }
                }
            }
        }
    }
}
