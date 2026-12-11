package com.fluxtv.app.ui

import com.fluxtv.app.AppName
import com.fluxtv.app.data.repository.RefreshOutcome
import com.fluxtv.app.data.xtream.AccountProblem
import com.fluxtv.app.data.xtream.XtreamAccount
import com.fluxtv.app.data.xtream.XtreamLogin
import com.fluxtv.app.thisDevice
import java.text.DateFormat
import java.util.Date

/**
 * How the account of the playlist open in Settings stands, for a playlist that is an account with a
 * provider (a server, user name and password: see [XtreamLogin]). Asked for each time that screen
 * opens, since a subscription can end, or be renewed, at any time.
 */
sealed interface AccountCheck {
    val playlistId: String

    data class Checking(override val playlistId: String) : AccountCheck

    /** [text]: how it stands, in plain words. [ok]: nothing in it stops the channels from playing. */
    data class Known(override val playlistId: String, val text: String, val ok: Boolean) : AccountCheck
}

/** Whether a saved playlist is an account with a provider, signed in to with a user name and password. */
fun isAccountLink(url: String, type: String): Boolean = type != "file" && XtreamLogin.fromLink(url) != null

/**
 * Why [link] cannot be a playlist at all, said at once rather than after trying to open it, or null
 * when it can. A playlist is read from a web address (http:// or https://), or, when it was typed
 * here ([fromPhone] false), from a file on this device: [type] "file", or a path, file: or content:.
 * A phone sending to this one can only send a web address.
 */
fun linkProblem(link: String, type: String, fromPhone: Boolean): String? {
    val web = link.startsWith("http://", ignoreCase = true) || link.startsWith("https://", ignoreCase = true)
    val local = type == "file" || link.startsWith("/") ||
        link.startsWith("file:", ignoreCase = true) || link.startsWith("content:", ignoreCase = true)
    return if (web || (local && !fromPhone)) null
    else "That is not a playlist link: a playlist link starts with http:// or https://."
}

/** What is wrong with an account, in plain words, for Settings and the phone page alike. */
fun accountProblemText(problem: AccountProblem): String = when (problem) {
    AccountProblem.WrongLogin ->
        "The provider did not accept this user name and password. Check them, and that the subscription has not ended."
    is AccountProblem.Ended -> problem.endedAtMs?.let { "The subscription ended on ${longDate(it)}. Renew it with the provider." }
        ?: "The subscription has ended. Renew it with the provider."
    is AccountProblem.Stopped -> "The provider has stopped this account (it says “${problem.status}”). Contact the provider."
    AccountProblem.Unreachable ->
        "The $thisDevice could not reach the provider's server. Check the server address, and that the $thisDevice is " +
            "connected to the internet."
    AccountProblem.NoLiveChannels -> "The sign-in works, but this account has no live TV channels."
}

/**
 * Why an account's channels would not load when the provider's server said nothing about the account
 * itself: its player interface failed or is missing, and so did its playlist (get.php).
 */
fun signInProblemText(outcome: RefreshOutcome.Failed): String {
    outcome.account?.let { return accountProblemText(it) }
    val code = outcome.httpCode
    return when {
        outcome.tooLarge -> "The account's channel list is too large for this $thisDevice's memory."
        code == 401 || code == 403 ->
            "The provider refused the sign-in. Check the user name and password, and that the subscription is active."
        code == 404 || code == 410 ->
            "There is no TV service at this server address. Check the address, with the port number if the " +
                "provider gave one (such as :8080)."
        code != null -> "The provider's server did not send the channels (error $code). Try again later."
        outcome.noChannels -> accountProblemText(AccountProblem.NoLiveChannels)
        else -> accountProblemText(AccountProblem.Unreachable)
    }
}

/**
 * What the playlist reload a refused channel asks for ([outcome]) says about why the provider refuses
 * it, for the reconnecting screen in place of its guess ("Another TV may be using the same
 * subscription, or the subscription has ended"); null when it says nothing more: a playlist that is
 * not an account, or a server that said nothing about the account.
 *
 * The provider's answer to a channel (403, mostly) is the same for an ended subscription, every
 * screen in use and a network it does not serve; its sign-in, done again by the reload, tells them
 * apart.
 */
fun refusalHint(outcome: RefreshOutcome): String? = when (outcome) {
    is RefreshOutcome.Failed -> when (val problem = outcome.account) {
        AccountProblem.WrongLogin -> "The provider no longer accepts this account's user name and password."
        is AccountProblem.Ended, is AccountProblem.Stopped -> accountProblemText(problem)
        AccountProblem.Unreachable, AccountProblem.NoLiveChannels, null -> null
    }
    is RefreshOutcome.Success -> outcome.account?.let { refusalHint(it) }
}

/**
 * Why a channel is refused, by how [account] stands, signed in to just after.
 *
 * A sign-in that works rules out a subscription that has ended, been stopped or lost its password,
 * and, when the provider counts the screens in use, one with none free, which is said as the
 * provider's report (FluxTV sets no limit of its own). It proves nothing else: a
 * screen free with the channel still refused leaves this channel alone (not in the package, or
 * blocked by itself), an address gone out of date, a fault at the provider and a network it does not
 * serve (a VPN, another country), and no answer to a channel tells them apart. So those are said
 * only as what may be the cause, none put first. A full count is said as such; it is counted a
 * moment after the refusal, and can include this TV's last channel for a little longer, which
 * FluxTV's next try gets past.
 *
 * Each is kept short ([REFUSAL_HINT_MAX]): the screen gives it as many lines as it needs, and on a
 * small phone with large text scrolls to them, but small print is read at a glance or not at all.
 */
internal fun refusalHint(account: XtreamAccount): String {
    if (!account.status.equals("Active", ignoreCase = true)) {
        return "The provider says this account is “${account.status}”. Contact the provider."
    }
    val max = account.maxConnections
    val active = account.activeConnections
    val others = "this channel alone, an outdated address, a provider fault or this network (VPN, country)"
    return when {
        max != null && active != null && active >= max ->
            if (max == 1) "The subscription allows one screen at a time, and the provider reports it in use. $AppName keeps trying."
            else "The provider reports all $max screens the subscription allows in use. $AppName keeps trying."
        max != null && active != null ->
            "The subscription is active, with a screen free. ${others.replaceFirstChar { it.uppercase() }} may be the cause."
        else -> "The subscription is active. Another device, $others may be the cause."
    }
}

/** The longest a refusal hint is let be (see [refusalHint]). */
internal const val REFUSAL_HINT_MAX = 160

/**
 * How an account stands, in a line or two for Settings: "Subscription active until 12 March 2027. Up
 * to 2 screens at once (1 in use now)."
 */
fun accountText(account: XtreamAccount): String = buildString {
    val until = account.expiresAtMs?.let { longDate(it) }
    val kind = if (account.trial) "Trial subscription" else "Subscription"
    if (account.status.equals("Active", ignoreCase = true)) {
        append(if (until != null) "$kind active until $until." else "$kind active, with no end date.")
    } else {
        // A word FluxTV does not know: the provider's own, as it is.
        append("The provider says this account is “${account.status}”.")
        if (until != null) append(" It ends on $until.")
    }
    account.maxConnections?.let { max ->
        append(if (max == 1) " One screen at a time" else " Up to $max screens at once")
        account.activeConnections?.let { append(" ($it in use now)") }
        append(".")
    }
}

/** "12 March 2027", in the TV's language and way of writing dates. */
private fun longDate(ms: Long): String = DateFormat.getDateInstance(DateFormat.LONG).format(Date(ms))
