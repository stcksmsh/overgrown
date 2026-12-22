// SPDX-License-Identifier: GPL-3.0-only

import java.time.Duration
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.licensee)
}

// The languages the app offers: English plus each values-* translation that is at least 95% done
// (TranslatedLocales below). Weblate adds the folders; nothing here needs editing for a new language.
val offeredLocales: Provider<List<String>> = providers.of(TranslatedLocales::class) {
    parameters.resDir.set(layout.projectDirectory.dir("src/main/res"))
}.map { (listOf("en") + it).distinct() }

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

    // Only offered languages go into the APK; a partial translation stays out instead of showing half English.
    androidResources {
        localeFilters += offeredLocales.get()
    }

    // A string Weblate has not translated yet falls back to English, so a gap is a warning, not a failed build.
    lint {
        warning += "MissingTranslation"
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

// Screenshot tests compare against the committed goldens in src/test/snapshots, and the store pictures
// in fastlane's phoneScreenshots (D174) and the store icon beside them (D175), on every test run, so
// `./gradlew build` fails when a rendered image differs. Re-record them on purpose with
// `./gradlew :app:testFossDebugUnitTest -Proborazzi.record=true`.
tasks.withType<Test>().configureEach {
    val record = providers.gradleProperty("roborazzi.record").isPresent
    systemProperty(if (record) "roborazzi.test.record" else "roborazzi.test.verify", "true")
    inputs.files(fileTree("src/test/snapshots")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(fileTree("../fastlane/metadata/android/en-US/images/phoneScreenshots")).withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files("../fastlane/metadata/android/en-US/images/icon.png").withPathSensitivity(PathSensitivity.RELATIVE)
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

// Lists the offered languages in res/xml/locales_config.xml, which the manifest names, so Android 13+
// shows them in the per-app language setting.
abstract class WriteLocalesConfig : DefaultTask() {
    @get:Input
    abstract val locales: ListProperty<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun write() {
        val entries = locales.get().joinToString("") { "    <locale android:name=\"${bcp47(it)}\" />\n" }
        val file = outputDir.get().file("xml/locales_config.xml").asFile
        file.parentFile.mkdirs()
        file.writeText(
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<locale-config xmlns:android=\"http://schemas.android.com/apk/res/android\">\n" +
                entries +
                "</locale-config>\n",
        )
    }

    // locales holds folder qualifiers, as localeFilters takes them; locales_config.xml takes BCP-47 tags:
    // sr -> sr, pt-rBR -> pt-BR, b+sr+Latn -> sr-Latn.
    private fun bcp47(qualifier: String): String =
        if (qualifier.startsWith("b+")) qualifier.removePrefix("b+").replace('+', '-') else qualifier.replace("-r", "-")
}

val writeLocalesConfig = tasks.register<WriteLocalesConfig>("writeLocalesConfig") {
    locales.set(offeredLocales)
    outputDir.set(layout.buildDirectory.dir("generated/localesConfig"))
}

// A language counts as translated once at least minTranslatedPercent (95%) of the translatable entries in
// values/strings*.xml are present and non-empty in its values-<qualifier>/strings*.xml, as in Aegis.
// A plurals entry counts once, by its "other" item. A string-array counts once and needs as many items as
// the English one, all non-empty and all different (the date name arrays crash kotlinx-datetime otherwise).
// Returns the folder qualifiers, as localeFilters takes them: values-sr -> sr, values-pt-rBR -> pt-rBR,
// values-b+sr+Latn -> b+sr+Latn. WriteLocalesConfig turns them into BCP-47 tags.
// A ValueSource is read again on every build, so a new folder is picked up with the configuration cache on.
abstract class TranslatedLocales : ValueSource<List<String>, TranslatedLocales.Params> {
    interface Params : ValueSourceParameters {
        val resDir: DirectoryProperty
    }

    private val minTranslatedPercent = 95

    // Language folders only: values-sr, values-pt-rBR, values-b+sr+Latn. Other qualifiers (night, v31) never match.
    private val languageDir = Regex("""values-([a-z]{2,3}(?:-r[A-Z]{2})?|b\+[A-Za-z0-9+]+)""")

    private class Entry(val id: String, val translatable: Boolean, val filled: Boolean, val itemCount: Int)

    override fun obtain(): List<String> {
        val res = parameters.resDir.get().asFile
        val sourceEntries = entries(res.resolve("values"), emptyMap()).filter { it.translatable }
        val source = sourceEntries.map { it.id }.toSet()
        if (source.isEmpty()) return emptyList()
        val sourceItemCounts = sourceEntries.associate { it.id to it.itemCount }
        return res.listFiles().orEmpty()
            .mapNotNull { dir -> languageDir.matchEntire(dir.name)?.let { dir to it.groupValues[1] } }
            .filter { (dir, _) ->
                val filled = entries(dir, sourceItemCounts).filter { it.filled }.map { it.id }.toSet()
                100 * source.count { it in filled } >= minTranslatedPercent * source.size
            }
            .map { (_, qualifier) -> qualifier }
            .sorted()
    }

    // expectedItemCounts: the English entries' item counts by id; empty when reading values/ itself.
    private fun entries(dir: java.io.File, expectedItemCounts: Map<String, Int>): List<Entry> =
        dir.listFiles { file -> file.name.startsWith("strings") && file.name.endsWith(".xml") }.orEmpty()
            .sortedBy { it.name }
            .flatMap { file ->
                val factory = DocumentBuilderFactory.newInstance()
                factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                val children = factory.newDocumentBuilder().parse(file).documentElement.childNodes
                (0 until children.length).map { children.item(it) }.filterIsInstance<Element>().mapNotNull { element ->
                    val itemNodes = element.getElementsByTagName("item")
                    val items = (0 until itemNodes.length).map { itemNodes.item(it) as Element }
                    val id = "${element.tagName}:${element.getAttribute("name")}"
                    val filled = when (element.tagName) {
                        "string" -> element.textContent.isNotBlank()
                        "plurals" -> items.any { it.getAttribute("quantity") == "other" && it.textContent.isNotBlank() }
                        "string-array" -> items.isNotEmpty() &&
                            items.all { it.textContent.isNotBlank() } &&
                            items.map { it.textContent.trim() }.distinct().size == items.size &&
                            (expectedItemCounts[id] ?: items.size) == items.size
                        else -> return@mapNotNull null
                    }
                    val translatable = element.getAttribute("translatable") != "false"
                    Entry(id, translatable, filled, items.size)
                }
            }
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(compileCareAsset, CompileCareAsset::outputDir)
        variant.sources.res?.addGeneratedSourceDirectory(writeLocalesConfig, WriteLocalesConfig::outputDir)
    }
}
