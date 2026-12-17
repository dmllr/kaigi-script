import java.util.Properties
import java.util.zip.ZipFile

plugins {
    id("kaigiscript.android.application")
    id("kaigiscript.android.compose")
    id("kaigiscript.android.robolectric")
    id("com.google.devtools.ksp")
    id("org.jetbrains.kotlin.plugin.serialization")
}

ksp {
    arg("room.schemaLocation", layout.projectDirectory.dir("schemas").asFile.path)
}

val skipNative = providers.gradleProperty("kaigiscript.skipNative").map(String::toBoolean).getOrElse(false)
val abiFilterList = providers.gradleProperty("kaigiscript.abis")
    .map { it.split(',').map(String::trim).filter(String::isNotEmpty) }
    .getOrElse(listOf("arm64-v8a", "x86_64"))

val repoRoot: File = rootDir.resolve("../..").canonicalFile
val repoVersionFile: File = repoRoot.resolve("VERSION")
val versionBump = VersionBumpPolicy.bump(
    ci = providers.environmentVariable("CI").orNull,
    noBump = providers.gradleProperty("kaigiscript.noVersionBump").orNull,
    tasks = gradle.startParameter.taskNames,
)
val appVersion = AppVersion.read(repoVersionFile).let { current ->
    when (versionBump) {
        VersionBump.NONE -> current
        VersionBump.BUILD -> current.copy(build = current.build + 1)
        VersionBump.BUILD_AND_RELEASE -> current.copy(build = current.build + 1, release = current.release + 1)
    }
}

val bumpVersion = tasks.register<BumpVersion>("bumpVersion") {
    versionFile.set(repoVersionFile)
    bump.set(versionBump)
}

val onnxRuntimeAar: Configuration = configurations.create("onnxRuntimeAar") {
    isCanBeConsumed = false
    isTransitive = false
}
val onnxRuntimeDir = layout.buildDirectory.dir("onnxruntime")

interface ArchiveAccess {
    @get:Inject val archives: ArchiveOperations
}

val unpackOnnxRuntime = tasks.register<Sync>("unpackOnnxRuntime") {
    val archives = objects.newInstance<ArchiveAccess>().archives
    val aar = onnxRuntimeAar
    from({ archives.zipTree(aar.singleFile) }) {
        include("headers/**", "jni/**")
    }
    into(onnxRuntimeDir)
}

val modelCatalogDir = layout.buildDirectory.dir("generated/model-catalog")

val copyModelCatalog = tasks.register<Sync>("copyModelCatalog") {
    from(layout.settingsDirectory.dir("../assets/models")) {
        include("catalog.json")
    }
    into(modelCatalogDir.map { it.dir("models") })
}

val releaseKeystoreFile: File = repoRoot.resolve("keystore.config")
val releaseSigningProps: Properties? = releaseKeystoreFile.takeIf { it.isFile }?.let { file ->
    Properties().apply { file.inputStream().use(::load) }
}

android {
    ndkVersion = libs.versions.android.ndk.get()
    buildFeatures {
        buildConfig = true
    }
    defaultConfig {
        versionCode = appVersion.versionCode
        versionName = appVersion.name
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += abiFilterList
        }
        if (!skipNative) {
            externalNativeBuild {
                cmake {
                    arguments += "-DKAIGISCRIPT_ONNXRUNTIME_DIR=${onnxRuntimeDir.get().asFile.invariantSeparatorsPath}"
                    targets += "kaigiscript_jni"
                }
            }
        }
    }
    if (!skipNative && file("src/main/cpp/CMakeLists.txt").isFile) {
        externalNativeBuild {
            cmake {
                path = file("src/main/cpp/CMakeLists.txt")
                version = libs.versions.android.cmake.get()
            }
        }
    }
    signingConfigs {
        if (releaseSigningProps != null) {
            val rawStore = releaseSigningProps.getProperty("storeFile")?.trim().orEmpty()
            val resolvedStore = File(rawStore).let { if (it.isAbsolute) it else repoRoot.resolve(rawStore) }
            if (resolvedStore.isFile) {
                create("release") {
                    storeFile = resolvedStore
                    storePassword = releaseSigningProps.getProperty("storePassword")
                    keyAlias = releaseSigningProps.getProperty("keyAlias")
                    keyPassword = releaseSigningProps.getProperty("keyPassword")
                }
            }
        }
    }
    buildTypes {
        debug {
            if (!skipNative) {
                externalNativeBuild {
                    cmake {
                        arguments += "-DCMAKE_BUILD_TYPE=RelWithDebInfo"
                    }
                }
            }
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release") ?: run {
                logger.warn("keystore.config missing or storeFile not found; signing release with debug key")
                signingConfigs.getByName("debug")
            }
        }
    }
    sourceSets {
        getByName("main").assets.directories.add(modelCatalogDir.get().asFile.path)
    }
    packaging {
        jniLibs.useLegacyPackaging = false
        jniLibs.excludes += "**/libonnxruntime4j_jni.so"
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

val isIdeSync = providers.gradleProperty("android.injected.build.model.v2").map(String::toBoolean).getOrElse(false) ||
    providers.gradleProperty("android.injected.build.model.only").map(String::toBoolean).getOrElse(false) ||
    providers.gradleProperty("android.injected.build.model.only.advanced").map(String::toBoolean).getOrElse(false)

if (isIdeSync && !skipNative) {
    afterEvaluate {
        val targetDir = onnxRuntimeDir.get().asFile.canonicalFile
        if (!targetDir.resolve("headers").isDirectory || !targetDir.resolve("jni").isDirectory) {
            val targetPrefix = targetDir.path + File.separator
            val aarFile = onnxRuntimeAar.singleFile
            ZipFile(aarFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    if (!entry.name.startsWith("headers/") && !entry.name.startsWith("jni/")) continue
                    val outFile = targetDir.resolve(entry.name).canonicalFile
                    require(outFile.path.startsWith(targetPrefix)) { "Unsafe zip entry: ${entry.name}" }
                    outFile.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input ->
                        outFile.outputStream().use { output -> input.copyTo(output) }
                    }
                }
            }
        }
    }
}

tasks.configureEach {
    if (!skipNative && (
            name == "preBuild" ||
                name.startsWith("configureCMake") ||
                name.startsWith("buildCMake") ||
                name.startsWith("generateJsonModel") ||
                (name.startsWith("externalNativeBuild") && !name.contains("Clean"))
            )
    ) {
        dependsOn(unpackOnnxRuntime)
    }
    if (Regex("(merge.*Assets|.*[Ll]int.*|process.*Resources|generate.*Assets)").matches(name)) dependsOn(copyModelCatalog)
    if (versionBump != VersionBump.NONE && Regex("^(assemble|bundle|install)(Debug|Release)$").matches(name)) {
        dependsOn(bumpVersion)
    }
}

dependencies {
    onnxRuntimeAar(libs.onnxruntime.android) { artifact { type = "aar" } }
    implementation(libs.onnxruntime.android)

    implementation(projects.core.pipeline)
    implementation(projects.data.models)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.room.runtime)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.okhttp)

    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
    testImplementation(libs.androidx.room.testing)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlin.test.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

apply(from = "../gradle/licenses.gradle.kts")
