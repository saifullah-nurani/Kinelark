import com.vanniktech.maven.publish.MavenPublishBaseExtension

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
    dokka(projects.kinelarkCompose)
}

subprojects {
    plugins.withId("com.vanniktech.maven.publish") {
        configure<MavenPublishBaseExtension> {
            coordinates(group.toString(), name, version.toString())
            publishToMavenCentral()
            // Without a key, publishToMavenLocal still works. The key can be a file or text.
            val hasKey = listOf("signing.keyId", "signingInMemoryKey").any { providers.gradleProperty(it).isPresent }
            if (hasKey) signAllPublications()

            pom {
                val projectUrl = property("PROJECT_URL").toString()
                name.set(project.name)
                description.set(
                    when (project.name) {
                        "kinelark-core" -> "Video and audio player for Kotlin Multiplatform on Android and iOS"
                        else -> "Compose Multiplatform views and controls for the Kinelark video and audio player"
                    },
                )
                url.set(projectUrl)
                inceptionYear.set("2026")
                licenses {
                    license {
                        name.set("MIT License")
                        url.set("https://opensource.org/licenses/MIT")
                    }
                }
                developers {
                    developer {
                        id.set("saifullah-nurani")
                        name.set("Saifullah Nurani")
                    }
                }
                scm {
                    url.set(projectUrl)
                    connection.set("scm:git:$projectUrl.git")
                    developerConnection.set("scm:git:$projectUrl.git")
                }
            }
        }
    }
}
