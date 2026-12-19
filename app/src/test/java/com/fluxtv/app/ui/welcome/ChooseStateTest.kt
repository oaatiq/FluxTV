package com.fluxtv.app.ui.welcome

import com.fluxtv.app.setup.AddStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the TV's choice screen says about the last add, and where OK waits to retry it. */
class ChooseStateTest {

    @Test
    fun aFailedDemoAddIsSaidOnTheChoiceScreen() {
        assertEquals(ChooseState.Failed("Could not reach the server."), chooseState(AddStatus.Failed("Could not reach the server.")))
    }

    @Test
    fun everyOtherAddStateHasItsOwnPlace() {
        assertEquals(ChooseState.Choose, chooseState(null))
        assertEquals(ChooseState.Choose, chooseState(AddStatus.Checking))
        assertEquals(
            ChooseState.Choose,
            chooseState(AddStatus.Added("p1", "Demo", 12, inUse = true))
        )
        assertEquals(ChooseState.Choose, chooseState(AddStatus.AlreadySaved("p1", "Demo")))
    }
}
