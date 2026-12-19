plugins {
    // Kotlin is compiled by the Android plugin itself (built-in Kotlin, Android Gradle plugin 9).
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

/** A Gradle property (`-Pname=…`, or gradle.properties) or else an environment variable, if either is set. */
fun setting(property: String, environment: String): String? =
    (providers.gradleProperty(property).orNull ?: providers.environmentVariable(environment).orNull)
        ?.trim()?.takeIf { it.isNotEmpty() }

/**
 * The number of commits up to this one. Each commit on main adds one, so a later build always has a
 * larger version code than an earlier one, which is how a TV tells that a build is newer than its own
 * (Settings → Updates) and what Android requires of an update. Null where git cannot say (a source
 * archive, or a shallow clone, whose count is far too low: fetch the whole history to build a release).
 */
fun commitCount(): Int? = try {
    providers.exec {
        commandLine("git", "rev-list", "--count", "HEAD")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim().toIntOrNull()
} catch (_: Exception) {
    null
}

// -PversionCode / FLUXTV_VERSION_CODE come first, so a release can be numbered by hand if ever needed.
val fluxVersionCode: Int = setting("versionCode", "FLUXTV_VERSION_CODE")?.toIntOrNull() ?: commitCount() ?: 1
val fluxVersionName: String = setting("versionName", "FLUXTV_VERSION_NAME")
    ?: "${providers.gradleProperty("fluxtv.versionName").orNull ?: "1.0"}.$fluxVersionCode"

/**
 * Where FluxTV looks for a newer build: a small JSON file describing the latest release (see
 * tools/make_update_manifest.py). GitHub always serves the newest release's copy at this address.
 * Settings → Updates can point a TV elsewhere.
 */
val fluxUpdateUrl: String = setting("fluxtv.updateUrl", "FLUXTV_UPDATE_URL")
    ?: "https://github.com/oaatiq/FluxTV/releases/latest/download/update.json"

/**
 * The key releases are signed with. Android installs an update only when it is signed with the same
 * key as the FluxTV already on the TV, so every build meant to update TVs must use the key their
 * FluxTV was signed with: for TVs set up so far, the debug key of the machine that built it
 * (~/.android/debug.keystore, whose password and alias are the defaults below). Without a keystore
 * set, release builds keep using this machine's debug key, as before.
 */
val releaseKeystore: String? = setting("fluxtv.keystore", "FLUXTV_KEYSTORE")

/**
 * The Google Play edition: the `play` build type, `./gradlew :app:bundlePlay` (play/README.md).
 *
 * Google Play already lists another company's "FluxTV" under com.fluxtv.app, so this edition has a
 * name and package of its own, MotionTV, and installs beside a FluxTV rather than over it; the FluxTV
 * that TVs already run (GitHub releases) is not touched by it. It is FluxTV without what an app from
 * Google Play may not do or would have to justify to Google: updating itself (Google Play updates it),
 * the Shizuku helper, and the foreground service that listens for the TV to wake (special use). Its
 * sample playlist is a short list of openly licensed test streams. It targets the API level Google
 * Play requires of phone apps; the other builds keep `targetSdk` below. On a phone or tablet, it
 * keeps playing in a picture-in-picture window when the person leaves it (PICTURE_IN_PICTURE), and
 * Back shrinks the picture into a small player over the channel list (MINI_PLAYER).
 */
val playApplicationId = "io.github.oaatiq.motiontv"
val playAppName = "MotionTV"
val playTargetSdk = 36
val playSamplePlaylist = "https://raw.githubusercontent.com/oaatiq/FluxTV/main/play/demo-playlist.m3u"

/**
 * The key the Google Play edition is signed with for uploading to Google Play (its upload key; Google
 * signs what it delivers with a key of its own). Without one set, it is the release key above.
 */
val uploadKeystore: String? = setting("fluxtv.uploadKeystore", "FLUXTV_UPLOAD_KEYSTORE")

/**
 * Added to the Google Play edition's package for a build to try on a phone that already has MotionTV
 * from Google Play (`-Pfluxtv.playApplicationIdSuffix=.test`): Google signs what Google Play delivers
 * with a key of its own, so a build from here cannot update that MotionTV, but one with a package of
 * its own installs beside it. Never for a bundle uploaded to Google Play.
 */
val playApplicationIdSuffix: String = setting("fluxtv.playApplicationIdSuffix", "FLUXTV_PLAY_APPLICATION_ID_SUFFIX") ?: ""

android {
    namespace = "com.fluxtv.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.fluxtv.app"
        minSdk = 24
        // Android 12 and newer install an app's own update without asking only while it targets a
        // recent version (two below the Android on the TV: 34 is enough up to Android 16, Android
        // 17 needs 35): keep this up to date, or updates there ask for a confirmation again
        // (README → Updates).
        targetSdk = 34
        versionCode = fluxVersionCode
        versionName = fluxVersionName
        buildConfigField("String", "UPDATE_URL", "\"$fluxUpdateUrl\"")
        // What the Google Play edition (`play` below) does differently; these are FluxTV's.
        buildConfigField("String", "APP_NAME", "\"FluxTV\"")
        buildConfigField("boolean", "SELF_UPDATE", "true")
        buildConfigField("boolean", "WAKE_SERVICE", "true")
        buildConfigField("boolean", "SHIZUKU", "true")
        buildConfigField("String", "SAMPLE_PLAYLIST_URL", "\"https://iptv-org.github.io/iptv/index.m3u\"")
        buildConfigField("String", "SAMPLE_PLAYLIST_NAME", "\"IPTV-Org Sample\"")
        // Picture-in-picture on phones and tablets (PictureInPicture.kt): MotionTV's, whose manifest
        // (src/play) declares it; FluxTV stops the channel on leaving, as it always has.
        buildConfigField("boolean", "PICTURE_IN_PICTURE", "false")
        // The small player on phones and tablets (TouchEasyModeScreen): MotionTV's. In FluxTV, Back on
        // the picture leaves the app, as it always has.
        buildConfigField("boolean", "MINI_PLAYER", "false")
        // Preferences → When MotionTV opens (StartChannel.kt): a chosen channel rather than the last
        // one. MotionTV's; FluxTV opens on the last channel, as it always has.
        buildConfigField("boolean", "CHOSEN_START_CHANNEL", "false")
        // Settings closes when the TV goes into standby, so that it wakes on a channel
        // (AppViewModel.closeSettingsForStandby). MotionTV's; FluxTV wakes where it was left.
        buildConfigField("boolean", "CLOSE_SETTINGS_ON_STANDBY", "false")
        // Larger channel buttons, channel rows and category chips on phones and tablets, with the
        // search in a Find chip (TouchEasyModeScreen's TouchSize). MotionTV's; FluxTV's are as they were.
        buildConfigField("boolean", "LARGE_TOUCH_CONTROLS", "false")
        // Previous and Next on phones and tablets name the channel they go to (ChannelSteps.kt).
        // MotionTV's; FluxTV's say Previous and Next alone, as they did.
        buildConfigField("boolean", "NAMED_CHANNEL_BUTTONS", "false")
        // ◀ on the TV picture goes back to the channel watched before (AppViewModel.previousChannel),
        // unsaid. FluxTV's, as it was; in MotionTV ◀ there only shows the channel's banner, so that
        // ◀ never changes the channel. A remote's own last-channel key goes back in both.
        buildConfigField("boolean", "LEFT_TO_LAST_CHANNEL", "true")
        // Diagnostics times how long each channel takes to show its picture, and says what is typical
        // (FluxPlayerController.onRenderedFirstFrame). MotionTV's; FluxTV's Diagnostics are as they were.
        buildConfigField("boolean", "PICTURE_TIMING", "false")
        // Diagnostics shows the last start step by step: each request to the provider until it
        // answered with video (redirects, new connections), then the first picture and playing
        // (playback/StartSteps.kt). MotionTV's; FluxTV's Diagnostics are as they were.
        buildConfigField("boolean", "START_STEPS", "false")
        // The first run opens on a quick setup of its own rather than on Settings → Playlists: the
        // phone's QR code at once on a TV, one box for whatever the provider sent on the phone page and
        // on a phone, then TV by itself (ui/welcome/WelcomeScreen.kt). MotionTV's; FluxTV's first run
        // is as it was.
        buildConfigField("boolean", "QUICK_SETUP", "false")
        // Whether Settings → Match TV refresh rate starts on, until the Viewer changes it (MainActivity,
        // FrameRateController). FluxTV's does. MotionTV's starts off: many TVs go dark for a second or
        // more to switch, which after a zap to a channel of another frame rate reads as a slow zap,
        // and zapping is what MotionTV is judged on.
        buildConfigField("boolean", "FRAME_RATE_MATCHING_DEFAULT", "true")
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = setting("fluxtv.keystorePassword", "FLUXTV_KEYSTORE_PASSWORD") ?: "android"
                keyAlias = setting("fluxtv.keyAlias", "FLUXTV_KEY_ALIAS") ?: "androiddebugkey"
                keyPassword = setting("fluxtv.keyPassword", "FLUXTV_KEY_PASSWORD") ?: storePassword
            }
        }
        if (uploadKeystore != null) {
            create("upload") {
                storeFile = file(uploadKeystore)
                storePassword = setting("fluxtv.uploadKeystorePassword", "FLUXTV_UPLOAD_KEYSTORE_PASSWORD")
                keyAlias = setting("fluxtv.uploadKeyAlias", "FLUXTV_UPLOAD_KEY_ALIAS") ?: "upload"
                keyPassword = setting("fluxtv.uploadKeyPassword", "FLUXTV_UPLOAD_KEY_PASSWORD") ?: storePassword
            }
        }
    }

    testOptions {
        // The update logic's tests run on the build machine; Android calls there return defaults.
        unitTests.isReturnDefaultValues = true
    }

    lint {
        // Code that the oldest Android here (minSdk) does not have stops every release build, whose
        // own lint run looks at fatal problems alone. It closes the app there with an Error that a
        // "catch (_: Exception)" does not catch, and neither the compiler nor the tests notice:
        // java.nio.file.Files, which Android 7 lacks, was in 2.1 and 2.2 each time anything was saved.
        fatal += "NewApi"
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            // Sideloaded personal build: signed with the debug key so `assembleRelease` produces an APK
            // that updates an existing debug install in place (keeps settings). Release is about 40%
            // faster to draw than debug on the MiTV and is compiled ahead of time when installed.
            // A keystore set as above (FLUXTV_KEYSTORE) signs it instead; it must hold the same key.
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            // R8 shrinks and optimizes the release build; Compose expects it in a release build and is
            // slower without it. proguard-rules.pro keeps what Android or Shizuku create by name.
            // Test a release build on the TV after changing those rules (see README → Build).
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        // The Google Play edition (see playApplicationId above): a release build, whose own manifest
        // and resources are in src/play. Google Play refuses a bundle signed with a debug key, which
        // is what this falls back to when no key is set, for a build to try on a device.
        create("play") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.findByName("upload")
                ?: signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            buildConfigField("String", "APP_NAME", "\"$playAppName\"")
            buildConfigField("boolean", "SELF_UPDATE", "false")
            buildConfigField("boolean", "WAKE_SERVICE", "false")
            buildConfigField("boolean", "SHIZUKU", "false")
            buildConfigField("String", "SAMPLE_PLAYLIST_URL", "\"$playSamplePlaylist\"")
            buildConfigField("String", "SAMPLE_PLAYLIST_NAME", "\"$playAppName demo\"")
            buildConfigField("boolean", "PICTURE_IN_PICTURE", "true")
            buildConfigField("boolean", "MINI_PLAYER", "true")
            buildConfigField("boolean", "CHOSEN_START_CHANNEL", "true")
            buildConfigField("boolean", "CLOSE_SETTINGS_ON_STANDBY", "true")
            buildConfigField("boolean", "LARGE_TOUCH_CONTROLS", "true")
            buildConfigField("boolean", "NAMED_CHANNEL_BUTTONS", "true")
            buildConfigField("boolean", "LEFT_TO_LAST_CHANNEL", "false")
            buildConfigField("boolean", "PICTURE_TIMING", "true")
            buildConfigField("boolean", "START_STEPS", "true")
            buildConfigField("boolean", "QUICK_SETUP", "true")
            buildConfigField("boolean", "FRAME_RATE_MATCHING_DEFAULT", "false")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        // Bytecode for Java 17, as compileOptions above (the default; said here to keep it so).
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        optIn.add("androidx.media3.common.util.UnstableApi")
    }
}

tasks.withType(Test::class.java).configureEach {
    // The unit tests run Robolectric 4.14, whose ASM cannot read class files of Java 25 — the JDK a
    // build here can be started on (gradle-daemon-jvm.properties). A JDK 21 runs them wherever the
    // build itself runs; installed alongside JDK 25, or fetched by the toolchain if it is not.
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

androidComponents {
    // The Google Play edition's own package and target API level (a build type cannot set either).
    beforeVariants(selector().withBuildType("play")) { variant ->
        // Since Android Gradle plugin 9 an app's target API level is GeneratesApkBuilder's; the
        // VariantBuilder one is hidden and hides it.
        (variant as com.android.build.api.variant.GeneratesApkBuilder).targetSdk = playTargetSdk
    }
    onVariants(selector().withBuildType("play")) { variant ->
        variant.applicationId.set(playApplicationId + playApplicationIdSuffix)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.foundation)
    implementation("androidx.compose.animation:animation")
    implementation(libs.androidx.tv.material)
    // Icons for the touch controls on phones and tablets. tv-material already brings this library in;
    // it is named here because FluxTV uses it directly.
    implementation(libs.androidx.material.icons.core)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    // DASH (.mpd) channels are common in public playlists, the sample one included; without this
    // module Media3 cannot open them at all.
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.media3.datasource.okhttp)
    // Sound in AC-3, E-AC-3, MP2 or DTS on a TV with no decoder of its own for it (picture, no
    // sound). Adds about 1.4 MB of native code per processor type to the APK.
    implementation(libs.jellyfin.media3.ffmpeg.decoder)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    // Draws the QR code a phone scans to send a playlist to the TV (Settings → Playlists).
    implementation(libs.zxing.core)

    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.kotlinx.coroutines.test)
}
