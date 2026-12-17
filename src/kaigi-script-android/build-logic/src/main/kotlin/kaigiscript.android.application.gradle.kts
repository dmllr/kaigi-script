import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    id("com.android.application")
    id("kaigiscript.coverage")
}

android {
    namespace = BASE_PACKAGE
    compileSdk = libs.intVersion("android-compileSdk")
    defaultConfig {
        applicationId = BASE_PACKAGE
        minSdk = libs.intVersion("android-minSdk")
        targetSdk = libs.intVersion("android-targetSdk")
        versionCode = 1
        versionName = "0.1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions.jvmTarget = JvmTarget.JVM_17
}
