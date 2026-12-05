package androidx.compose.ui.platform

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import java.io.File

/** Desktop stand-in for Android's LocalContext: the app's folder in the user's home. */
val LocalContext = staticCompositionLocalOf { Context(File(System.getProperty("user.home"), ".fluxtv").apply { mkdirs() }) }
