plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.androidLint)
    alias(libs.plugins.dokka)
    alias(libs.plugins.mavenPublish)
}

kotlin {
    explicitApi()

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    androidLibrary {
        namespace = "io.github.saifullah.nurani.kinelark"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        }

        withHostTestBuilder {}

        withDeviceTestBuilder {
            sourceSetTreeName = "test"
        }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }

    listOf(iosX64(), iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.compilations.getByName("main").cinterops.create("kvo") {
            defFile(project.file("src/nativeInterop/cinterop/kvo.def"))
            packageName("io.github.saifullah.nurani.kinelark.kvo")
        }
    }

    applyDefaultHierarchyTemplate()

    sourceSets {
        // Tests that need a real player. They run on iOS and on Android devices, but not on the JVM.
        val playbackTest = create("playbackTest") { dependsOn(commonTest.get()) }
        iosTest.get().dependsOn(playbackTest)
        getByName("androidDeviceTest") {
            dependsOn(playbackTest)
            resources.srcDir("testmedia")
        }

        commonMain.dependencies {
            api(libs.kotlinx.coroutines.core)
            // Only the @Stable and @Immutable annotations, 9 kB and no Compose runtime. With them, screens
            // that take a PlayerState or a VideoSource are skipped when the new one is equal.
            implementation(libs.compose.runtimeAnnotation)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        androidMain.dependencies {
            implementation(libs.androidx.core.ktx)
            implementation(libs.androidx.lifecycle.process)
            implementation(libs.androidx.startup.runtime)
            implementation(libs.kotlinx.coroutines.android)
            implementation(libs.media3.exoplayer)
            implementation(libs.media3.exoplayer.dash)
            implementation(libs.media3.exoplayer.hls)
            implementation(libs.media3.session)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.testCore)
            implementation(libs.androidx.testExt.junit)
            implementation(libs.androidx.testRunner)
        }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeSimulatorTest>().configureEach {
    // The prefix makes simctl pass the variable on to the test process.
    environment("SIMCTL_CHILD_KINELARK_TEST_MEDIA", file("testmedia/media").absolutePath)
    // Audio only works in a booted simulator, so boot one first: xcrun simctl boot "iPhone 17"
    standalone.set(false)
    device.set(providers.gradleProperty("iosSimulator").orElse("booted"))
}
