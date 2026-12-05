package android.os

/** Desktop stand-in: thread priorities are advisory there, so these do nothing. */
object Process {
    const val THREAD_PRIORITY_BACKGROUND = 10
    @JvmStatic fun myTid(): Int = Thread.currentThread().id.toInt()
    @JvmStatic fun getThreadPriority(tid: Int): Int = 0
    @JvmStatic fun setThreadPriority(priority: Int) = Unit
    @JvmStatic fun setThreadPriority(tid: Int, priority: Int) = Unit
}
