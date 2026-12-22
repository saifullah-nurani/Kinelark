plugins {
    // Declared here so every module shares one plugin classloader.
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.androidKotlinMultiplatformLibrary) apply false
    alias(libs.plugins.androidLint) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.dokka)
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.mavenPublish) apply false
}

allprojects {
    group = property("PROJECT_GROUP").toString()
    version = property("PROJECT_VERSION").toString()
}

dependencies {
    dokka(projects.kinelarkCore)
    //dokka(projects.kinelarkCompose)
}
