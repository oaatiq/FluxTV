package com.fluxtv.app.ui.components

import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent as AwtKeyEvent

/**
 * Desktop stand-ins for the three fields FluxTV reads off Android's KeyEvent (nativeKeyEvent).
 * On a desktop the native event is AWT's, which has no repeat count: a key that is pressed again
 * before it was let go is a repeat, which is what Android counts.
 */
internal object DesktopKeys {
    private val downAt = HashMap<Int, Long>()
    init {
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher { e ->
            synchronized(downAt) { if (e.id == AwtKeyEvent.KEY_RELEASED) downAt.remove(e.keyCode) }
            false
        }
    }
    fun repeatCount(e: AwtKeyEvent): Int = synchronized(downAt) {
        if (e.id != AwtKeyEvent.KEY_PRESSED) return 0
        val first = downAt.getOrPut(e.keyCode) { e.`when` }
        if (first == e.`when`) 0 else 1
    }
}

internal val Any.repeatCount: Int get() = (this as? AwtKeyEvent)?.let { DesktopKeys.repeatCount(it) } ?: 0
internal val Any.eventTime: Long get() = (this as? AwtKeyEvent)?.`when` ?: System.currentTimeMillis()
internal val Any.unicodeChar: Int get() = (this as? AwtKeyEvent)?.keyChar?.takeIf { it != AwtKeyEvent.CHAR_UNDEFINED }?.code ?: 0
