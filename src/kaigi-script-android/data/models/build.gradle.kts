plugins {
    id("kaigiscript.jvm.library")
    id("org.jetbrains.kotlin.plugin.serialization")
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.commons.compress)

    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
}

tasks.withType<Test>().configureEach {
    val catalog = rootProject.file("../assets/models/catalog.json")
    inputs.file(catalog).withPathSensitivity(PathSensitivity.NONE)
    systemProperty("kaigiscript.catalog", catalog.absolutePath)
}
