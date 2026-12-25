plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.composeMultiplatform) // Packs the covers and posters
}

kotlin {
    androidLibrary {
        namespace = "io.github.saifullah.nurani.kinelark.sample"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        androidResources.enable = true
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
            implementation(libs.compose.resources)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
        }
    }
}

compose.resources {
    packageOfResClass = "io.github.saifullah.nurani.kinelark.sample.resources"
    generateResClass = always
}
