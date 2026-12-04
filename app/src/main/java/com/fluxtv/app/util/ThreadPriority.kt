package com.fluxtv.app.util

import android.os.Process

/**
 * Runs [block] on this thread at background priority, then gives the thread its own priority back.
 * For heavy work nobody is waiting for (a playlist read again while a channel plays): on a TV box's
 * few cores it gives way to the picture and to the remote.
 *
 * [block] cannot suspend, and that matters: a coroutine that suspends may carry on on another
 * thread, and would leave this one at background priority for whatever runs on it next.
 */
fun <T> atBackgroundPriority(block: () -> T): T {
    val thread = Process.myTid()
    val priority = Process.getThreadPriority(thread)
    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
    try {
        return block()
    } finally {
        Process.setThreadPriority(thread, priority)
    }
}
