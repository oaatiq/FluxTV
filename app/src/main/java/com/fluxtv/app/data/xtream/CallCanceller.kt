package com.fluxtv.app.data.xtream

import okhttp3.Call

/**
 * Cancels the requests made for one read of the catalogue (a category, a search, a page) once nobody
 * wants it any more: another category or search asked for, Back, or Movies left.
 *
 * The reads are blocking, and cancelling the coroutine that waits for one does not stop it: a search
 * read on through the provider's whole catalogue, tens of megabytes, after the next one had started,
 * and moving through categories left one download running for each. A request cancelled here stops
 * at once: its read fails, and what it gives is not used.
 */
class CallCanceller {
    private val calls = ArrayList<Call>()
    private var cancelled = false

    /** [call], to be cancelled with the rest; cancelled at once if they already are. */
    @Synchronized
    fun register(call: Call): Call {
        if (cancelled) call.cancel() else calls.add(call)
        return call
    }

    @Synchronized
    fun cancelAll() {
        cancelled = true
        calls.forEach { it.cancel() }
        calls.clear()
    }
}
