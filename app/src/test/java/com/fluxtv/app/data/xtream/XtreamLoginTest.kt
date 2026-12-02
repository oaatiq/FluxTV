package com.fluxtv.app.data.xtream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XtreamLoginTest {

    @Test
    fun readsTheAccountInAProvidersLink() {
        val login = XtreamLogin.fromLink("http://provider.example:8080/get.php?username=anna&password=s3cret&type=m3u_plus&output=ts")!!
        assertEquals("http://provider.example:8080", login.serverLabel)
        assertEquals("anna", login.username)
        assertEquals("s3cret", login.password)
        assertEquals("ts", login.output)
    }

    @Test
    fun knowsTheWaysALinkNamesAFormat() {
        fun output(value: String) = XtreamLogin.fromLink("http://p.example/get.php?username=a&password=b&output=$value")!!.output
        assertEquals("ts", output("mpegts"))
        assertEquals("m3u8", output("m3u8"))
        assertEquals("m3u8", output("hls"))
        assertNull(output("rtmp"))
        assertNull(XtreamLogin.fromLink("http://p.example/get.php?username=a&password=b")!!.output)
    }

    @Test
    fun takesThePlayerInterfacesAddressToo() {
        val login = XtreamLogin.fromLink("https://p.example/player_api.php?username=a&password=b")!!
        assertEquals("https://p.example", login.serverLabel)
    }

    @Test
    fun keepsThePathAPanelSitsUnder() {
        val login = XtreamLogin.fromLink("http://p.example/iptv/get.php?username=a&password=b")!!
        assertEquals("http://p.example/iptv", login.serverLabel)
        assertEquals("http://p.example/iptv/live/a/b/7.ts", login.liveUrl("7", "ts"))
        assertEquals("http://p.example/iptv/xmltv.php?username=a&password=b", login.guideUrl())
    }

    @Test
    fun anyOtherLinkIsNotAnAccount() {
        assertNull(XtreamLogin.fromLink("http://p.example/playlist.m3u"))
        assertNull(XtreamLogin.fromLink("http://p.example/get.php?username=a"))
        assertNull(XtreamLogin.fromLink("http://p.example/get.php?username=&password=b"))
        assertNull(XtreamLogin.fromLink("http://p.example/xmltv.php?username=a&password=b"))
        assertNull(XtreamLogin.fromLink("/sdcard/get.php"))
        assertNull(XtreamLogin.fromLink("not a link"))
    }

    @Test
    fun savesTheAccountAsTheLinkItCameFrom() {
        val login = XtreamLogin.fromParts("provider.example:8080", "anna", "s3cret")!!
        assertEquals("http://provider.example:8080/get.php?username=anna&password=s3cret&type=m3u_plus&output=ts", login.link())
        val again = XtreamLogin.fromLink(login.link())!!
        assertTrue(again.sameAccount(login))
        assertEquals("s3cret", again.password)
    }

    @Test
    fun cleansUpATypedServer() {
        assertEquals("http://provider.example:8080", XtreamLogin.fromParts(" provider.example:8080/ ", "a", "b")!!.serverLabel)
        assertEquals("https://provider.example", XtreamLogin.fromParts("https://provider.example/", "a", "b")!!.serverLabel)
        assertEquals("http://provider.example", XtreamLogin.fromParts("HTTP://Provider.Example", "a", "b")!!.serverLabel)
        // The address of the panel's playlist, pasted as the server, is its server.
        assertEquals(
            "http://provider.example:8080",
            XtreamLogin.fromParts("http://provider.example:8080/get.php?username=x&password=y", "a", "b")!!.serverLabel
        )
        assertEquals("http://provider.example:8080", XtreamLogin.fromParts("provider.example:8080/player_api.php", "a", "b")!!.serverLabel)
    }

    @Test
    fun aWholeLinkPastedAsTheServerSignsInOnItsOwn() {
        val login = XtreamLogin.fromParts("http://provider.example:8080/get.php?username=anna&password=s3cret&output=m3u8", "", "")!!
        assertEquals("anna", login.username)
        assertEquals("s3cret", login.password)
        assertEquals("m3u8", login.output)
    }

    @Test
    fun aSignInNeedsAllThree() {
        assertNull(XtreamLogin.fromParts("", "a", "b"))
        assertNull(XtreamLogin.fromParts("provider.example", "", "b"))
        assertNull(XtreamLogin.fromParts("provider.example", "a", " "))
        assertNull(XtreamLogin.fromParts("ftp://provider.example", "a", "b"))
        assertNull(XtreamLogin.fromParts("http://", "a", "b"))
        assertNotNull(XtreamLogin.fromParts("10.0.0.5:25461", " a ", " b "))
        assertEquals("a", XtreamLogin.fromParts("10.0.0.5:25461", " a ", " b ")!!.username)
    }

    @Test
    fun channelAddressesAreGetPhpsOwn() {
        val login = XtreamLogin.fromParts("provider.example:8080", "anna", "s3cret")!!
        assertEquals("http://provider.example:8080/live/anna/s3cret/1234.ts", login.liveUrl("1234", "ts"))
        assertEquals("http://provider.example:8080/live/anna/s3cret/1234.m3u8", login.liveUrl("1234", "m3u8"))
    }

    @Test
    fun onlyWhatAnAddressCannotCarryIsEncoded() {
        val login = XtreamLogin.fromParts("p.example", "an na", "p@ss/w#rd")!!
        assertEquals("http://p.example/live/an%20na/p@ss%2Fw%23rd/5.ts", login.liveUrl("5", "ts"))
        // The link carries them so that the panel reads them back as they were typed.
        val again = XtreamLogin.fromLink(login.link())!!
        assertEquals("an na", again.username)
        assertEquals("p@ss/w#rd", again.password)
    }

    @Test
    fun theSameServerAndUserIsTheSameAccount() {
        val a = XtreamLogin.fromLink("http://p.example:8080/get.php?username=anna&password=1&output=ts")!!
        val b = XtreamLogin.fromParts("p.example:8080/", "anna", "2")!!
        val c = XtreamLogin.fromParts("p.example:8081", "anna", "1")!!
        val d = XtreamLogin.fromParts("p.example:8080", "bob", "1")!!
        assertTrue(a.sameAccount(b))
        assertFalse(a.sameAccount(c))
        assertFalse(a.sameAccount(d))
    }

    @Test
    fun neverShowsThePassword() {
        val login = XtreamLogin.fromParts("p.example", "anna", "s3cret")!!
        assertFalse(login.toString().contains("s3cret"))
    }
}
