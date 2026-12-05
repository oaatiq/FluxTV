// app/'s Compose UI compiled for a desktop JVM with Compose Multiplatform, in one module with the core
// (as a port would have it: `internal` declarations are shared between them). Compose Multiplatform
// 1.7.3 matches the Jetpack Compose the Android app is on (BOM 2024.09, Compose 1.7) and Kotlin 2.0.21.
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    kotlin("plugin.compose")
    id("org.jetbrains.compose")
}
val app = rootDir.resolve("../../app/src")
fun listed(name: String) = file(name).readLines().map { it.trim().removePrefix("./") }.filter { it.isNotEmpty() && !it.startsWith("#") }
val coreFiles = listed("../main-files.txt")
val uiFiles = listed("ui-files.txt")
val uiTests = listed("ui-test-files.txt")

/**
 * The porting diff, written out: files that need a mechanical edit on a desktop are copied here with
 * these edits made, as <Name>.ported.kt, and compiled in place of the original. Everything else in
 * app/ compiles as it is.
 */
val portTransforms by tasks.registering {
    val src = app.resolve("main/java/com/fluxtv/app")
    val out = layout.buildDirectory.dir("generated/ported/com/fluxtv/app")
    inputs.dir(src); outputs.dir(out)
    doLast {
        val root = out.get().asFile
        fun write(path: String, text: String) = File(root, path).apply { parentFile.mkdirs(); writeText(text) }
        // The part of a file above [marker] (and above the KDoc that opens it), with only the imports it uses.
        fun headOf(path: String, marker: String): String {
            val lines = File(src, path).readLines()
            var end = lines.indexOfFirst { it.startsWith(marker) }
            if (end > 0 && lines[end - 1].trim() == "*/") end = (end - 1 downTo 0).first { lines[it].trimStart().startsWith("/**") }
            val kept = lines.take(end)
            val body = kept.filterNot { it.startsWith("import ") }.joinToString("\n")
            return kept.filter { line ->
                if (!line.startsWith("import ")) true
                else Regex("\\b${line.substringAfterLast(" ").substringAfterLast(".")}\\b").containsMatchIn(body)
            }.joinToString("\n")
        }
        // 1. ErrorMapper.kt: its problem types are pure; object ErrorMapper below them maps Media3's errors.
        write("playback/ErrorMapper.ported.kt", headOf("playback/ErrorMapper.kt", "object ErrorMapper"))
        // 2. AppViewModel.kt: the screens' state types (UiState, BrowsePane…) above the Android ViewModel,
        //    and the one constant a screen reads off it.
        val hold = Regex("const val HOLD_FOR_SETTINGS_MS = ([0-9_]+L)").find(File(src, "ui/AppViewModel.kt").readText())!!.groupValues[1]
        write("ui/AppViewModel.ported.kt", headOf("ui/AppViewModel.kt", "class AppViewModel(") + "\n\nconst val HOLD_FOR_SETTINGS_MS = $hold\n")
        write("ui/easymode/Overlays.ported.kt", File(src, "ui/easymode/Overlays.kt").readText()
            .replace("import com.fluxtv.app.ui.AppViewModel\n", "import com.fluxtv.app.ui.HOLD_FOR_SETTINGS_MS\n")
            .replace("AppViewModel.HOLD_FOR_SETTINGS_MS", "HOLD_FOR_SETTINGS_MS"))
        // 3. Coil 2 (Android only) to Coil 3 (multiplatform): the same API under coil3.
        write("ui/components/NetworkImage.ported.kt", File(src, "ui/components/NetworkImage.kt").readText()
            .replace("import androidx.compose.ui.platform.LocalContext\n", "import coil3.compose.LocalPlatformContext\n")
            .replace("import coil.imageLoader\n", "import coil3.SingletonImageLoader\n")
            .replace("import coil.", "import coil3.")
            .replace("LocalContext.current.imageLoader", "SingletonImageLoader.get(LocalPlatformContext.current)"))
        write("ui/easymode/Reconnecting.ported.kt", File(src, "ui/easymode/Reconnecting.kt").readText()
            .replace("import coil.compose.AsyncImage", "import coil3.compose.AsyncImage"))
    }
}

kotlin { jvmToolchain(21) }
sourceSets {
    main {
        kotlin {
            srcDir(app.resolve("main/java")); srcDir(rootDir.resolve("desktop-actuals")); srcDir(file("desktop-actuals"))
            srcDir(portTransforms.map { layout.buildDirectory.dir("generated/ported").get() })
            include((coreFiles + uiFiles).map { "com/fluxtv/app/$it" })
            include("**/*.ported.kt", "android/**", "androidx/**", "com/fluxtv/app/BuildConfig.kt", "com/fluxtv/app/R.kt",
                "com/fluxtv/app/DesktopDeviceKind.kt", "com/fluxtv/app/playback/DesktopNetworkMonitor.kt", "com/fluxtv/app/ui/**/Desktop*.kt")
        }
        // The app's own vector icons (Android vector XML), which Compose for Desktop reads as they are.
        resources { srcDir(app.resolve("main/res")); include("drawable/*.xml") }
    }
    test { kotlin { srcDir(app.resolve("test/java")); include(uiTests.map { "com/fluxtv/app/$it" }) } }
}
dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.foundation)
    implementation(compose.material3)
    implementation(compose.animation)
    implementation("org.jetbrains.compose.material:material-icons-core:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
    implementation("io.coil-kt.coil3:coil-compose:3.0.4")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.0.4")
    implementation("com.google.zxing:core:3.5.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("net.sf.kxml:kxml2:2.3.0")
    implementation("androidx.datastore:datastore-preferences-core:1.1.1")
    testImplementation("junit:junit:4.13.2")
}

/** `gradle :ui-desktop:renderShowcase`: FluxTV's channel list and recovery screen, drawn to PNG files. */
tasks.register<JavaExec>("renderShowcase") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.fluxtv.app.ui.DesktopShowcaseKt")
    args(layout.buildDirectory.dir("showcase").get().asFile.path)
    systemProperty("java.awt.headless", "true")
}
