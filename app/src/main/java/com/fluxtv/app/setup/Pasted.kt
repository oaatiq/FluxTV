package com.fluxtv.app.setup

import com.fluxtv.app.data.xtream.FoundSignIn
import com.fluxtv.app.data.xtream.ProviderMessage
import com.fluxtv.app.data.xtream.XtreamLogin
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * What someone pasted while setting up (MotionTV's quick setup: the phone page, and the paste box on a
 * phone or tablet), read for what to do with it, so that they never have to say first whether their
 * provider sent a link or a login. Whatever they copied will do: the provider's whole message, with
 * its greetings and emoji, or the link alone (see [ProviderMessage]).
 *
 * Nothing is added by reading: the person still presses Send or Add.
 */
sealed interface Pasted {

    /**
     * A playlist link, added as it is. [account]: a provider's account link (get.php), which brings
     * films and series as well as live TV.
     */
    class Link(val link: String, val account: Boolean) : Pasted {
        // Never the link itself: it can carry a user name and password.
        override fun toString(): String = "Pasted.Link(${link.toHttpUrlOrNull()?.host}, account=$account)"
    }

    /** All three of a provider's sign-in, added as the account's link ([XtreamLogin.link]). */
    class SignIn(val login: XtreamLogin) : Pasted {
        override fun toString(): String = "Pasted.SignIn($login)"
    }

    /** Some of a sign-in, but not all three: what was found fills the sign-in, and the rest is asked for. */
    class Partial(val found: FoundSignIn) : Pasted {
        override fun toString(): String = "Pasted.Partial($found)"
    }

    companion object {
        /**
         * What [text] holds, or null when it holds nothing to add: no link, and none of a sign-in.
         *
         * A provider's account link comes first, as it is (it keeps the stream format it asks for);
         * then a whole sign-in, which brings films and series where a plain link would not ("Got
         * both? Choose a login"); then a playlist link; then whatever part of a sign-in was found.
         * An address with nothing after its port is a server, not a playlist: it is part of a sign-in.
         */
        fun read(text: String): Pasted? {
            if (text.isBlank()) return null
            val links = ProviderMessage.allLinks(text)
            links.firstOrNull { XtreamLogin.fromLink(it) != null }?.let { return Link(it, account = true) }
            val found = ProviderMessage.signIn(text)
            if (found != null && found.complete) {
                XtreamLogin.fromParts(found.server!!, found.username!!, found.password!!)?.let { return SignIn(it) }
            }
            links.firstOrNull { isPlaylist(it, found) }?.let { return Link(it, account = false) }
            if (found != null) return Partial(found)
            return links.firstOrNull()?.let { Link(it, account = false) }
        }

        /**
         * Whether [link] names a playlist rather than a server: it has a path or a query, and it is
         * not the server the sign-in in the same text was found at.
         */
        private fun isPlaylist(link: String, found: FoundSignIn?): Boolean {
            val url = link.toHttpUrlOrNull() ?: return false
            if (url.encodedPath == "/" && url.query == null) return false
            val server = found?.server ?: return true
            return XtreamLogin.parseServer(link) != XtreamLogin.parseServer(server)
        }
    }
}
