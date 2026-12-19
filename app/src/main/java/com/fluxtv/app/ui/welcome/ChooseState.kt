package com.fluxtv.app.ui.welcome

import com.fluxtv.app.setup.AddStatus

/**
 * What the TV's choice screen makes of the last add: the demo has no form of its own, so when the
 * download of the demo channels failed, the screen says why under the cards and OK waits on the
 * demo card to try again. Any other state has its own place — loading and All set take the whole
 * screen, and a refused sign-in or link comes back in its form.
 */
internal sealed interface ChooseState {
    /** Nothing to say about the last add: OK starts on the sign-in card. */
    data object Choose : ChooseState

    /** The demo channels could not be added: [message] says why, and OK waits on the demo card. */
    data class Failed(val message: String) : ChooseState
}

internal fun chooseState(status: AddStatus?): ChooseState = when (status) {
    is AddStatus.Failed -> ChooseState.Failed(status.message)
    else -> ChooseState.Choose
}
