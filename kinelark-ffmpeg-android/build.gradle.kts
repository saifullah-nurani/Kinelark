import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.androidLibrary)
    alias(libs.plugins.dokka)
    alias(libs.plugins.mavenPublish)
}

val nativeLibraries: Provider<Directory> = layout.buildDirectory.dir("native/jniLibs")

android {
    namespace = "io.github.saifullah.nurani.kinelark.ffmpeg"
    compileSdk = libs.versions.android.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.android.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    testOptions.targetSdk = libs.versions.android.targetSdk.get().toInt()
    sourceSets["main"].jniLibs.directories.add(nativeLibraries.get().asFile.path)
}

kotlin {
    explicitApi()
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_11)
    }
}

dependencies {
    api(libs.media3.exoplayer)

    androidTestImplementation(projects.kinelarkCore)
    androidTestImplementation(libs.androidx.testCore)
    androidTestImplementation(libs.androidx.testExt.junit)
    androidTestImplementation(libs.androidx.testRunner)
    androidTestImplementation(libs.kotlin.test)
}

/** Compiles FFmpeg. Takes a few minutes and needs the Android NDK, so it only runs when a library is missing. */
val buildFfmpeg = tasks.register<Exec>("buildFfmpeg") {
    val libraries = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86").map { nativeLibraries.get().file("$it/libkinelark_ffmpeg.so") }
    inputs.files("build-ffmpeg.sh", fileTree("native")).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.files(libraries)
    commandLine("./build-ffmpeg.sh")
}

tasks.matching { it.name.startsWith("merge") && it.name.endsWith("JniLibFolders") }.configureEach { dependsOn(buildFfmpeg) }
