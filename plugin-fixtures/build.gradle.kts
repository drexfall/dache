// The plugin manifests the tests run against. The app ships no plugins: every one it uses is installed from the
// signed registry (drexfall/dache-plugins). Only test source sets depend on this module.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

// Turns manifests/*.json into Kotlin string constants, so tests on every target read them without resources.
val generateFixtureManifests by tasks.registering {
    val manifestsDir = layout.projectDirectory.dir("manifests").asFile
    val outputDir = layout.buildDirectory.dir("generated/fixtures")
    inputs.dir(manifestsDir).withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.dir(outputDir)
    doLast {
        val entries =
            manifestsDir
                .listFiles { file -> file.extension == "json" }
                .orEmpty()
                .sortedBy { it.name }
                .joinToString("\n") { file ->
                    val json = file.readText()
                    require("\"\"\"" !in json) { "${file.name} contains a triple quote" }
                    val literal = json.replace("$", "\${'$'}")
                    "        \"${file.nameWithoutExtension}\" to\n            \"\"\"$literal\"\"\","
                }
        val dir = outputDir.get().asFile.resolve("dev/dache/plugin/fixtures")
        dir.deleteRecursively()
        dir.mkdirs()
        dir.resolve("FixtureManifests.kt").writeText(
            """
            |// Generated from plugin-fixtures/manifests by generateFixtureManifests. Do not edit.
            |package dev.dache.plugin.fixtures
            |
            |internal val fixtureManifestJson: Map<String, String> =
            |    mapOf(
            |$entries
            |    )
            |
            """.trimMargin(),
        )
    }
}

kotlin {
    android {
        namespace = "dev.dache.plugin.fixtures"
        compileSdk =
            libs.versions.android.compileSdk
                .get()
                .toInt()
        minSdk =
            libs.versions.android.minSdk
                .get()
                .toInt()
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    jvm {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateFixtureManifests)
            dependencies {
                api(projects.pluginRuntime)
            }
        }
    }
}
