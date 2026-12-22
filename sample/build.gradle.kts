plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    androidLibrary {
        namespace = "io.github.saifullah.nurani.kinelark.sample"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
        }
    }

    listOf(iosX64(), iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "SampleKit"
            binaryOption("bundleId", "io.github.saifullah.nurani.kinelark.samplekit")
            isStatic = true
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.kinelarkCompose)
            implementation(libs.compose.foundation)
        }
    }
}
