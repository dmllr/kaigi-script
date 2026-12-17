plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(libs.android.gradle.plugin)
    implementation(libs.compose.compiler.gradle.plugin)
    implementation(libs.kotlin.gradle.plugin)
    implementation(libs.kotlin.serialization.gradle.plugin)
    implementation(libs.kover.gradle.plugin)
    implementation(libs.ksp.gradle.plugin)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test.junit)
}
