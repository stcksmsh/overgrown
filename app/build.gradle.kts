// SPDX-License-Identifier: GPL-3.0-only

import java.time.Duration

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.licensee)
}

android {
    namespace = "com.kostavukicevic.plants"
    // Current AndroidX releases require compiling against 37.1. targetSdk stays 36.
    compileSdk {
        version = release(37) { minorApiLevel = 1 }
    }
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "com.kostavukicevic.plants"
        minSdk = 26
        targetSdk = 36
        // Static literals, parsed by F-Droid. Change only these two lines to bump.
        versionCode = 1
        versionName = "0.1.0"
    }

    // One dimension. `foss` is the default and the only build distributed outside Play.
    // Anything store-specific goes in src/play, never in main or foss.
    flavorDimensions += "store"
    productFlavors {
        create("foss") {
            dimension = "store"
            isDefault = true
        }
        create("play") {
            dimension = "store"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Test builds for the owner's phone: optimised like release (debug builds are janky), but signed with the
        // debug key so they install over the debug builds already there (D45).
        create("beta") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    // Reproducible builds: no Google-encrypted dependency blob in the APK or bundle.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures {
        compose = true
    }

    // Lists the shipped values-* locales in a generated locale config, so Android 13+ offers a per-app language.
    androidResources {
        generateLocaleConfig = true
    }

    // Robolectric screenshot tests need the merged resources (fonts, strings).
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":engine"))
    implementation(project(":weather"))
    implementation(project(":caredb"))
    implementation(project(":data"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.work.runtime.ktx)
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
}

// Screenshot tests compare against the committed goldens in src/test/snapshots on every test run,
// so `./gradlew build` fails when a rendered image differs. Re-record them on purpose with
// `./gradlew :app:testFossDebugUnitTest -Proborazzi.record=true`.
tasks.withType<Test>().configureEach {
    val record = providers.gradleProperty("roborazzi.record").isPresent
    systemProperty(if (record) "roborazzi.test.record" else "roborazzi.test.verify", "true")
    inputs.files(fileTree("src/test/snapshots")).withPathSensitivity(PathSensitivity.RELATIVE)
    if (record) outputs.upToDateWhen { false }
    // A test that hangs (seen on CI and locally) fails the task instead of holding it for hours,
    // and the STARTED lines name it.
    timeout.set(Duration.ofMinutes(25))
    testLogging { events("started", "failed") }
}

// ---- Care database asset ---------------------------------------------------------------
// The YAML in the pinned overgrown-data submodule is the source form; this task compiles it,
// with the data repository's own tool, into assets/caredb.json, the object form.

val careTool: Configuration by configurations.creating

dependencies {
    careTool(libs.overgrown.data.tools)
}

abstract class CompileCareAsset @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val dataFiles: ConfigurableFileCollection

    @get:Internal
    abstract val dataRoot: DirectoryProperty

    @get:Classpath
    abstract val toolClasspath: ConfigurableFileCollection

    /** The submodule commit the asset was built from. Pinned, so builds stay reproducible. */
    @get:Input
    abstract val sourceCommit: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun compile() {
        val out = outputDir.get().file("caredb.json").asFile
        exec.javaexec {
            classpath = toolClasspath
            mainClass.set("overgrown.data.MainKt")
            args("--root", dataRoot.get().asFile.path, "compile", "--out", out.path, "--commit", sourceCommit.get())
        }
    }
}

val dataDir = rootProject.layout.projectDirectory.dir("overgrown-data")

val compileCareAsset = tasks.register<CompileCareAsset>("compileCareAsset") {
    dataRoot.set(dataDir)
    dataFiles.from(fileTree(dataDir) {
        include("species/**", "names/**", "archetypes/**", "schema/**", "provenance/snapshots/**", "redirects.yaml", "DATA_VERSION")
    })
    toolClasspath.from(careTool)
    sourceCommit.set(
        providers.exec {
            workingDir = dataDir.asFile
            commandLine("git", "rev-parse", "HEAD")
        }.standardOutput.asText.map { it.trim() },
    )
    outputDir.set(layout.buildDirectory.dir("generated/caredb"))
}

// NameTablePinTest reads the generated asset from disk, so the tests need it built first and rerun when it changes.
tasks.withType<Test>().configureEach {
    inputs.files(compileCareAsset).withPropertyName("careAsset").withPathSensitivity(PathSensitivity.RELATIVE)
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(compileCareAsset, CompileCareAsset::outputDir)
    }
}
