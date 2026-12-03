package com.fluxtv.app.data.settings

import com.fluxtv.app.data.xtream.AccountProblem
import com.fluxtv.app.data.xtream.SignIn
import com.fluxtv.app.data.xtream.XtreamAccount
import kotlinx.serialization.Serializable

/**
 * What the provider last said about an account (a playlist signed in to with a user name and
 * password), kept with its playlist so that Settings → Playlists can say when each subscription ends
 * without asking every provider each time it opens. It is asked again when the playlist's screen
 * opens, when the playlist is put in use, and each time the playlist in use is refreshed.
 *
 * [checkedAtMs]: when the provider said it. [endsAtMs]: when the subscription ends, or ended; null
 * when the provider gives no end date. [problem]: what stops the account ([ENDED], [STOPPED],
 * [WRONG_LOGIN]); null when nothing does.
 */
@Serializable
data class AccountNote(
    val checkedAtMs: Long,
    val endsAtMs: Long? = null,
    val problem: String? = null
) {
    companion object {
        const val ENDED = "ended"
        const val STOPPED = "stopped"
        const val WRONG_LOGIN = "wrong_login"

        /** The provider let FluxTV in: the account works, until [XtreamAccount.expiresAtMs] if it ends. */
        fun of(account: XtreamAccount, nowMs: Long): AccountNote = AccountNote(nowMs, account.expiresAtMs)

        /**
         * The provider refused the account, or could not be asked. Null for what says nothing new about
         * the subscription (a server that did not answer, an account without live channels): the last
         * note stands.
         */
        fun of(problem: AccountProblem, nowMs: Long): AccountNote? = when (problem) {
            AccountProblem.WrongLogin -> AccountNote(nowMs, problem = WRONG_LOGIN)
            is AccountProblem.Ended -> AccountNote(nowMs, problem.endedAtMs, ENDED)
            is AccountProblem.Stopped -> AccountNote(nowMs, problem = STOPPED)
            AccountProblem.Unreachable, AccountProblem.NoLiveChannels -> null
        }

        /** How a sign-in went, as a note; null when the server said nothing about the account. */
        fun of(signIn: SignIn, nowMs: Long): AccountNote? = when (signIn) {
            is SignIn.Accepted -> of(signIn.account, nowMs)
            is SignIn.Refused -> of(signIn.problem, nowMs)
            is SignIn.Unreachable, is SignIn.NoInterface -> null
        }
    }
}
