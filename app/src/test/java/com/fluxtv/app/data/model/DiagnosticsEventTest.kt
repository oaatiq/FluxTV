package com.fluxtv.app.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticsEventTest {

    @Test
    fun anEventKeepsNoPassword() {
        // A playlist entry without a name is named after its address, so the name can hold one too.
        val event = DiagnosticsEvent(
            timestampMs = 1_764_700_000_000L,
            channelName = "http://tv.example:8080/live/USER/PASS/1.ts",
            category = "error",
            message = "ERROR_CODE_IO_UNSPECIFIED: IOException: http://USER:PASS@tv.example/x failed"
        )
        assertEquals(
            DiagnosticsEvent(
                timestampMs = 1_764_700_000_000L,
                channelName = "http://tv.example:8080/live/USER/***/1.ts",
                category = "error",
                message = "ERROR_CODE_IO_UNSPECIFIED: IOException: http://USER:***@tv.example/x failed"
            ),
            event.withPasswordsHidden()
        )
    }

    @Test
    fun anEventWithoutOneStaysAsItIs() {
        val events = listOf(
            DiagnosticsEvent(1L, "BBC One", "startup", "Preparing BBC One (https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8)"),
            DiagnosticsEvent(2L, null, "boot", "FluxTV on screen"),
            DiagnosticsEvent(3L, "BBC One", "startup", "Preparing BBC One (http://tv.example/live/USER/***/1.ts)")
        )
        for (event in events) assertEquals(event, event.withPasswordsHidden())
    }
}
