import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.CommonExtension
import java.time.Duration

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

/** Added to the TV app's version code: TV bundles are 1_000_000 + n, phone bundles n (one Play package). */
val TV_VERSION_CODE_OFFSET = 1_000_000

fun Project.setting(name: String): String? =
    (providers.environmentVariable(name).orNull ?: providers.gradleProperty(name).orNull)?.takeIf { it.isNotBlank() }

// Release settings shared by the TV and phone apps (see docs/RELEASE.md):
// - version name from `antresolVersionName` (gradle.properties), version code from `GITHUB_RUN_NUMBER` (CI) or
//   `antresolVersionCode` (gradle.properties, local builds); the TV app adds TV_VERSION_CODE_OFFSET, because
//   both apps share the package `app.antresol.mobile` on Google Play and every bundle needs its own version code;
// - R8 minification and resource shrinking;
// - signing from `ANTRESOL_KEYSTORE_FILE` / `_PASSWORD` / `_KEY_ALIAS` / `_KEY_PASSWORD` (environment variables or
//   Gradle properties). Without a keystore the release outputs are unsigned.
subprojects {
    plugins.withId("com.android.application") {
        extensions.configure<ApplicationExtension> {
            defaultConfig {
                versionName = providers.gradleProperty("antresolVersionName").get()
                val base = setting("GITHUB_RUN_NUMBER")?.toIntOrNull()
                    ?: providers.gradleProperty("antresolVersionCode").get().toInt()
                versionCode = if (project.name == "tv") TV_VERSION_CODE_OFFSET + base else base
            }
            val keystore = setting("ANTRESOL_KEYSTORE_FILE")?.let { rootProject.file(it) }
            val release = keystore?.let { file ->
                signingConfigs.create("release") {
                    storeFile = file
                    storePassword = setting("ANTRESOL_KEYSTORE_PASSWORD")
                    keyAlias = setting("ANTRESOL_KEY_ALIAS")
                    keyPassword = setting("ANTRESOL_KEY_PASSWORD") ?: setting("ANTRESOL_KEYSTORE_PASSWORD")
                }
            }
            buildTypes.getByName("release") {
                isMinifyEnabled = true
                isShrinkResources = true
                proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
                signingConfig = release
            }
            // The interface language is the profile's, not the device's: without this Play installs only the strings of the
            // device's languages, and a Russian profile on an English TV stays in English.
            bundle { language { enableSplit = false } }
            // The fake server of the shell UI tests and its media: one copy, compiled into both apps' unit tests; the server's
            // sample answers are :core's.
            sourceSets.getByName("test") {
                java.srcDir(rootProject.file("test-fixtures/kotlin"))
                resources.srcDir(rootProject.file("test-fixtures/resources"))
                resources.srcDir(rootProject.file("core/src/test/resources"))
            }
        }

        // Proves the R8 output still has what kotlinx.serialization needs (see verifySerializationKeepRules below).
        val verify = tasks.register("verifyReleaseSerialization") {
            group = "verification"
            description = "Checks that R8 kept the generated serializers of every @Serializable class."
            val mappingDir = layout.buildDirectory.dir("outputs/mapping/release")
            inputs.dir(mappingDir)
            dependsOn("minifyReleaseWithR8")
            doLast {
                val dir = mappingDir.get().asFile
                println(verifySerializationKeepRules(dir.resolve("mapping.txt"), dir.resolve("usage.txt")))
            }
        }
        tasks.matching { it.name == "assembleRelease" || it.name == "bundleRelease" }.configureEach { dependsOn(verify) }
    }
}

/**
 * Robolectric's Android runtimes (a 150-200 MB jar per API level) come through Gradle like every other dependency,
 * and the unit tests run offline on them. Left alone, Robolectric downloads them from Maven Central while the first
 * test that needs one runs, and a failed download (CI saw those at random) fails that test and the next ones, a
 * different few every run. Gradle retries a download, and CI keeps what it fetched in its Gradle cache. After a
 * Robolectric upgrade the versions in libs.versions.toml move with it; a test run on a runtime that is not listed
 * there fails naming the missing jar.
 */
// One configuration for each: the runtimes are one module in two versions, and a single configuration keeps the newer.
val robolectricRuntimes = listOf(libs.robolectric.runtime.api34, libs.robolectric.runtime.api35).map { runtime ->
    configurations.detachedConfiguration(runtime.get()).apply { isTransitive = false }
}

// Robolectric looks a runtime up by file name in one directory; Gradle's cache keeps each jar in a folder of its own.
val prepareRobolectricRuntimes by tasks.registering(Sync::class) {
    robolectricRuntimes.forEach { from(it) }
    into(layout.buildDirectory.dir("robolectric-runtimes"))
}

subprojects {
    for (androidPlugin in listOf("com.android.application", "com.android.library")) {
        plugins.withId(androidPlugin) {
            // The check misses a `value =` that is there (behind a loop, a call or a try) and fails the build for it.
            extensions.configure<CommonExtension<*, *, *, *, *, *>>("android") { lint { disable += "ProduceStateDoesNotAssignValue" } }
            tasks.withType<Test>().configureEach {
                dependsOn(prepareRobolectricRuntimes)
                systemProperty("robolectric.offline", "true")
                systemProperty("robolectric.dependency.dir", rootProject.layout.buildDirectory.dir("robolectric-runtimes").get().asFile.path)
                // A test that never returns (a runBlocking on the main thread waiting for a coroutine that needs the main looper) would hold
                // the build for ever and say nothing: a run takes 7-10 minutes per module, so past this the task is stopped and fails, and the
                // "started" lines name the test that was running.
                timeout.set(Duration.ofMinutes((findProperty("antresol.testTimeoutMinutes") as String?)?.toLong() ?: 25))
                testLogging { events("started", "failed", "skipped") }
                // CI runs a module's test classes in two JVMs (-Pantresol.testForks=2); one JVM otherwise.
                (findProperty("antresol.testForks") as String?)?.let { maxParallelForks = it.toInt() }
            }
        }
    }
}

/**
 * Reads R8's `mapping.txt` (what survived, old -> new names) and `usage.txt` (what was removed). Together they list
 * every class R8 saw. For every app class that is serializable — it has a generated `$$serializer`, or it or its
 * companion declares `serializer()` — this fails unless:
 * - every `$$serializer` survived under its original name with its members;
 * - a surviving serializable class kept `serializer()` (on itself or on a surviving companion) unrenamed.
 */
fun verifySerializationKeepRules(mapping: File, usage: File): String {
    class Members(val kept: Boolean, val renamedTo: String?, val members: MutableMap<String, String?> = mutableMapOf())
    val classes = mutableMapOf<String, Members>()
    val removedClasses = mutableSetOf<String>()

    var current: Members? = null
    mapping.forEachLine { line ->
        when {
            line.isBlank() || line.trimStart().startsWith("#") -> Unit
            !line.startsWith(" ") -> {
                val (from, to) = line.removeSuffix(":").split(" -> ")
                current = Members(kept = true, renamedTo = to).also { classes[from] = it }
            }
            else -> {
                val (signature, newName) = line.trim().split(" -> ")
                val name = signature.substringBefore("(").substringAfterLast(" ").substringAfterLast(":")
                if (signature.contains("(")) current?.members?.put(name, newName)
            }
        }
    }
    var removedOf: String? = null
    val removedMembers = mutableMapOf<String, MutableSet<String>>()
    usage.forEachLine { line ->
        when {
            line.isBlank() -> Unit
            !line.startsWith(" ") && line.endsWith(":") -> removedOf = line.removeSuffix(":")
            !line.startsWith(" ") -> { removedClasses += line.trim(); removedOf = null }
            else -> removedOf?.let { owner ->
                val name = line.trim().substringBefore("(").substringAfterLast(" ")
                removedMembers.getOrPut(owner) { mutableSetOf() } += name
            }
        }
    }

    val all = (classes.keys + removedClasses + removedMembers.keys).filter { it.startsWith("app.antresol.") }.toSet()
    fun declaresSerializer(name: String) =
        classes[name]?.members?.containsKey("serializer") == true || removedMembers[name]?.contains("serializer") == true
    val serializable = all.filter { it.endsWith("\$\$serializer") }.map { it.removeSuffix("\$\$serializer") }.toSet() +
        all.filter { !it.endsWith("\$Companion") && (declaresSerializer(it) || declaresSerializer("$it\$Companion")) }

    val problems = mutableListOf<String>()
    var surviving = 0
    for (name in serializable.sorted()) {
        val generated = "$name\$\$serializer"
        if (generated in all) {
            val kept = classes[generated]
            if (kept == null) problems += "$generated was removed"
            else if (kept.renamedTo != generated) problems += "$generated was renamed to ${kept.renamedTo}"
            else if (removedMembers[generated].orEmpty().isNotEmpty()) problems += "$generated lost ${removedMembers[generated]}"
        }
        if (name !in classes) continue
        surviving++
        val companion = "$name\$Companion"
        val owner = when {
            classes[companion]?.members?.containsKey("serializer") == true -> companion
            classes[name]?.members?.containsKey("serializer") == true -> name
            companion in classes || companion in all || declaresSerializer(name) -> null
            else -> continue // Only reached with a custom serializer (`@Serializable(with = …)`); nothing to look up.
        }
        when {
            owner == null -> problems += "$name survived but its serializer() was removed"
            classes.getValue(owner).members["serializer"] != "serializer" ->
                problems += "$owner.serializer() was renamed to ${classes.getValue(owner).members["serializer"]}"
        }
    }
    check(problems.isEmpty()) { "R8 broke kotlinx.serialization:\n" + problems.joinToString("\n") }
    return "Serialization keep rules OK: ${serializable.size} serializable classes, $surviving in the release build."
}
