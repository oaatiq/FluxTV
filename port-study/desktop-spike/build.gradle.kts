/*
 * The core: FluxTV's non-UI code (playlists, Xtream, guide, settings, caches, recovery and update rules),
 * compiled from app/src as it is, for a plain desktop JVM with no Android SDK, and app/'s own unit tests
 * run against it. main-files.txt and test-files.txt list the files; desktop-actuals/ holds the desktop
 * versions of the few Android APIs that code calls (port-study/README.md, "What the spike shows").
 *
 *     ../../gradlew -p port-study/desktop-spike test          (from the repository root)
 */
plugins {
    id("org.jetbrains.compose") version "1.7.3" apply false   // used by :ui-desktop
    kotlin("plugin.compose") version "2.0.21" apply false     // used by :ui-desktop
    kotlin("jvm") version "2.0.21"                            // FluxTV's Kotlin
    kotlin("plugin.serialization") version "2.0.21"
}
val app = rootDir.resolve("../../app/src")
fun listed(name: String) = file(name).readLines().map { it.trim().removePrefix("./") }.filter { it.isNotEmpty() && !it.startsWith("#") }
kotlin { jvmToolchain(21) }

// ErrorMapper.kt holds pure problem types above `object ErrorMapper`, which needs Media3. A port splits
// the file; here its pure top half is copied out at build time so nothing in app/ has to change.
val splitErrorTypes by tasks.registering {
    val source = app.resolve("main/java/com/fluxtv/app/playback/ErrorMapper.kt")
    val out = layout.buildDirectory.file("generated/split/com/fluxtv/app/playback/ErrorTypes.kt")
    inputs.file(source); outputs.file(out)
    doLast {
        val lines = source.readLines().filterNot { it.startsWith("import androidx.") || it.startsWith("import android.") }
        val end = lines.indexOfFirst { it.startsWith("object ErrorMapper") }
        out.get().asFile.apply { parentFile.mkdirs(); writeText(lines.take(end).joinToString("\n")) }
    }
}
sourceSets {
    main {
        kotlin.srcDir(app.resolve("main/java"))
        kotlin.srcDir(file("desktop-actuals"))
        kotlin.srcDir(splitErrorTypes.map { layout.buildDirectory.dir("generated/split").get() })
        // One include filter covers every folder of the set, so the stand-ins and the split are listed too.
        kotlin.include(listed("main-files.txt").map { "com/fluxtv/app/$it" })
        kotlin.include("android/**", "androidx/**", "com/fluxtv/app/BuildConfig.kt", "com/fluxtv/app/DesktopDeviceKind.kt",
            "com/fluxtv/app/playback/DesktopNetworkMonitor.kt", "com/fluxtv/app/playback/ErrorTypes.kt")
    }
    test {
        kotlin.srcDir(app.resolve("test/java"))
        kotlin.include(listed("test-files.txt").map { "com/fluxtv/app/$it" })
    }
}
dependencies {
    // The same libraries and versions as app/ (gradle/libs.versions.toml), in their JVM builds.
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.datastore:datastore-preferences-core:1.1.1") // multiplatform: has a JVM build
    implementation("net.sf.kxml:kxml2:2.3.0") // the XmlPullParser Android ships, for the guide (XMLTV)
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
}
// MockPanelTest signs in to tools/mock_xtream_server.py when XTREAM_MOCK_URL (and the _EXPIRED/_BANNED/
// _LEGACY ones) name a running panel, as it does in app/; skipped otherwise.
tasks.test { testLogging { events("failed") } }
