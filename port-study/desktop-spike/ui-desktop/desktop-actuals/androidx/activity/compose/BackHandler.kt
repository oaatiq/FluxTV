package androidx.activity.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState

/**
 * Desktop stand-in for Android's BackHandler: the last one composed and enabled gets Back, as on
 * Android. The window sends Escape (and a remote's or mouse's Back button) to [DesktopBack.press].
 */
@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val current = rememberUpdatedState(onBack)
    val entry = androidx.compose.runtime.remember { DesktopBack.Entry { current.value() } }
    SideEffect { entry.enabled = enabled }
    DisposableEffect(entry) { DesktopBack.stack.add(entry); onDispose { DesktopBack.stack.remove(entry) } }
}

object DesktopBack {
    class Entry(val handle: () -> Unit) { var enabled = true }
    internal val stack = mutableListOf<Entry>()
    /** True when a BackHandler took it; false means Back leaves the screen (the window decides). */
    fun press(): Boolean = stack.lastOrNull { it.enabled }?.let { it.handle(); true } ?: false
}
