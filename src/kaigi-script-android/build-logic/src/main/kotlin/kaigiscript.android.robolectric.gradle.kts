val robolectricSdk = configurations.dependencyScope("robolectricSdk")
val robolectricSdkFiles = configurations.resolvable("robolectricSdkFiles") {
    extendsFrom(robolectricSdk.get())
    isTransitive = false
}

dependencies {
    "robolectricSdk"(libs.library("robolectric-android-all"))
    "testImplementation"(libs.library("junit4"))
    "testImplementation"(libs.library("kotlin-test-junit"))
    "testImplementation"(libs.library("robolectric"))
    "testImplementation"(libs.library("androidx-test-ext-junit"))
}

val syncRobolectricSdk = tasks.register<Sync>("syncRobolectricSdk") {
    from(robolectricSdkFiles)
    into(layout.buildDirectory.dir("robolectric-sdk"))
}
val robolectricSdkDir = layout.buildDirectory.dir("robolectric-sdk").map { it.asFile.absolutePath }

tasks.withType<Test>().configureEach {
    inputs.files(syncRobolectricSdk).withPropertyName("robolectricSdk").withNormalizer(ClasspathNormalizer::class)
    jvmArgumentProviders.add(RobolectricArguments(robolectricSdkDir))
}
