plugins {
    id("org.jetbrains.kotlin.plugin.compose")
}

dependencies {
    val composeBom = platform(libs.library("androidx-compose-bom"))
    "implementation"(composeBom)
    "testImplementation"(composeBom)
    "implementation"(libs.library("androidx-compose-ui"))
    "implementation"(libs.library("androidx-compose-foundation"))
    "implementation"(libs.library("androidx-compose-material3"))
    "implementation"(libs.library("androidx-compose-material-icons-extended"))
}
