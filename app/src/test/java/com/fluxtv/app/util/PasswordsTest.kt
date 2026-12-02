package com.fluxtv.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

class PasswordsTest {

    @Test
    fun anXtreamChannelHidesItsPassword() {
        assertEquals("http://tv.example:8080/live/USER/***/123.ts", hidePassword("http://tv.example:8080/live/USER/PASS/123.ts"))
        assertEquals("http://tv.example:8080/live/USER/***/123.m3u8", hidePassword("http://tv.example:8080/live/USER/PASS/123.m3u8"))
        assertEquals("http://tv.example:8080/live/USER/***/123", hidePassword("http://tv.example:8080/live/USER/PASS/123"))
        assertEquals("https://tv.example/live/USER/***/123.ts?token=abc", hidePassword("https://tv.example/live/USER/PASS/123.ts?token=abc"))
        // In capitals, with a doubled slash, with one slash or none after the scheme (OkHttp opens those too)
        assertEquals("HTTP://TV.EXAMPLE/LIVE/USER/***/123.TS", hidePassword("HTTP://TV.EXAMPLE/LIVE/USER/PASS/123.TS"))
        assertEquals("http://tv.example:8080//live/USER/***/123.ts", hidePassword("http://tv.example:8080//live/USER/PASS/123.ts"))
        assertEquals("http:/tv.example/live/USER/***/123.ts", hidePassword("http:/tv.example/live/USER/PASS/123.ts"))
        assertEquals("http:tv.example/live/USER/***/123.ts", hidePassword("http:tv.example/live/USER/PASS/123.ts"))
        // Escaped, or in other alphabets: the whole segment goes
        assertEquals("http://tv.example/live/us%40er/***/1.ts", hidePassword("http://tv.example/live/us%40er/p%40ss%2F1/1.ts"))
        assertEquals("http://tv.example/live/üser/***/1.ts", hidePassword("http://tv.example/live/üser/pässwört/1.ts"))
    }

    @Test
    fun filmsSeriesAndTheArchiveHideItToo() {
        assertEquals("http://tv.example:8080/movie/USER/***/456.mkv", hidePassword("http://tv.example:8080/movie/USER/PASS/456.mkv"))
        assertEquals("http://tv.example:8080/series/USER/***/789.mkv", hidePassword("http://tv.example:8080/series/USER/PASS/789.mkv"))
        assertEquals(
            "http://tv.example:8080/timeshift/USER/***/120/2026-12-02:20-00/123.ts",
            hidePassword("http://tv.example:8080/timeshift/USER/PASS/120/2026-12-02:20-00/123.ts")
        )
    }

    @Test
    fun theOlderFormWithoutLiveHidesIt() {
        assertEquals("http://tv.example:8080/USER/***/123", hidePassword("http://tv.example:8080/USER/PASS/123"))
        assertEquals("http://tv.example:8080/USER/***/123.ts", hidePassword("http://tv.example:8080/USER/PASS/123.ts"))
        // Numbers for the user name and password, as many providers give them
        assertEquals("http://203.0.113.7:25461/112233/***/4567", hidePassword("http://203.0.113.7:25461/112233/445566/4567"))
    }

    @Test
    fun playlistAndGuideLinksHideTheirPassword() {
        assertEquals(
            "http://tv.example:8080/get.php?username=USER&password=***&type=m3u_plus&output=ts",
            hidePassword("http://tv.example:8080/get.php?username=USER&password=PASS&type=m3u_plus&output=ts")
        )
        assertEquals(
            "http://tv.example:8080/xmltv.php?username=USER&password=***",
            hidePassword("http://tv.example:8080/xmltv.php?username=USER&password=PASS")
        )
        assertEquals("http://tv.example/play.php?user=USER&pass=***&id=1", hidePassword("http://tv.example/play.php?user=USER&pass=PASS&id=1"))
        assertEquals("http://tv.example/a.php?password=***&username=USER", hidePassword("http://tv.example/a.php?password=PASS&username=USER"))
        assertEquals("http://tv.example/a.php?PassWord=***", hidePassword("http://tv.example/a.php?PassWord=PASS"))
        assertEquals("http://tv.example/a.php?password=***#now", hidePassword("http://tv.example/a.php?password=PASS#now"))
        // A password with what a query allows, or what the client escapes for it, is hidden whole
        assertEquals(
            "http://tv.example/get.php?username=USER&password=***",
            hidePassword("http://tv.example/get.php?username=USER&password=a b|c;d/e?f")
        )
    }

    @Test
    fun aPasswordBeforeTheServerIsHidden() {
        assertEquals("http://USER:***@tv.example:8080/live.m3u8", hidePassword("http://USER:PASS@tv.example:8080/live.m3u8"))
        assertEquals("rtsp://admin:***@192.168.1.10:554/stream1", hidePassword("rtsp://admin:secret@192.168.1.10:554/stream1"))
        assertEquals("http://USER:***@tv.example?x=1", hidePassword("http://USER:PASS@tv.example?x=1"))
        // An "@" in the password: the last one ends it
        assertEquals("http://USER:***@tv.example/x.m3u8", hidePassword("http://USER:p@ss@tv.example/x.m3u8"))
    }

    @Test
    fun everyPasswordInOneAddressIsHidden() {
        assertEquals(
            "http://USER:***@tv.example/live/USER/***/1.ts?token=abc&password=***",
            hidePassword("http://USER:PASS@tv.example/live/USER/PASS/1.ts?token=abc&password=PASS")
        )
    }

    @Test
    fun kodiHeadersAfterTheAddressStay() {
        assertEquals(
            "http://tv.example:8080/live/USER/***/1.ts|User-Agent=VLC%2F3.0&Referer=http%3A%2F%2Ftv.example%2F",
            hidePassword("http://tv.example:8080/live/USER/PASS/1.ts|User-Agent=VLC%2F3.0&Referer=http%3A%2F%2Ftv.example%2F")
        )
        assertEquals("http://tv.example:8080/USER/***/123|User-Agent=VLC", hidePassword("http://tv.example:8080/USER/PASS/123|User-Agent=VLC"))
    }

    @Test
    fun addressesWithoutAPasswordStayAsTheyAre() {
        val unchanged = listOf(
            // The demo playlist's streams, the sample playlists, the update manifest
            "https://demo.unified-streaming.com/k8s/live/stable/live.isml/.m3u8",
            "https://livesim2.dashif.org/livesim2/testpic_2s/Manifest.mpd",
            "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
            "https://dash.akamaized.net/akamai/bbb_30fps/bbb_30fps.mpd",
            "https://cph-p2p-msl.akamaized.net/hls/live/2000341/test/master.m3u8",
            "https://raw.githubusercontent.com/oaatiq/FluxTV/main/play/demo-playlist.m3u",
            "https://iptv-org.github.io/iptv/index.m3u",
            "https://github.com/oaatiq/FluxTV/releases/latest/download/update.json",
            "http://192.168.1.20:8000/update.json",
            // /live/ paths that are not Xtream's: nothing follows what would be the password
            "http://tv.example/live/channel1/index.m3u8",
            "https://tv.example/live/news",
            // Kodi's headers, an empty password, a user name alone, names that only contain "pass"
            "http://tv.example/stream.m3u8|User-Agent=VLC%2F3.0&Referer=http%3A%2F%2Ftv.example%2F",
            "http://tv.example:8080/get.php?username=USER&password=&type=m3u_plus",
            "http://USER:@tv.example/x.m3u8",
            "http://USER@tv.example/x.m3u8",
            "http://tv.example/x.php?bypass=1&passkey=abc&username=pass&compass=north",
            "udp://@239.0.0.1:1234",
            "http://tv.example:8080/",
            "http://tv.example",
            // Files and documents on the TV, whatever the shape of their path
            "file:///storage/emulated/0/tv.m3u",
            "file:/storage/emulated/0/tv.m3u",
            "content://media/external/file/1234",
            "/storage/emulated/0/Download/tv.m3u",
            "/storage/emulated/0",
            // Not an address at all
            "BBC One",
            "",
        )
        for (address in unchanged) assertEquals(address, hidePassword(address))
    }

    @Test
    fun hidingTwiceChangesNothingMore() {
        val addresses = listOf(
            "http://tv.example:8080/live/USER/PASS/123.ts",
            "http://tv.example:8080/USER/PASS/123",
            "http://tv.example:8080/get.php?username=USER&password=PASS",
            "http://USER:PASS@tv.example/x.m3u8",
        )
        for (address in addresses) {
            val once = hidePassword(address)
            assertEquals(once, hidePassword(once))
            assertEquals(once, hidePasswordsIn(once))
        }
        // The history's startup line: its address hidden where it is written, then the whole line as
        // it is kept. The bracket after a password that ends the address must survive both.
        val line = "Preparing BBC One (${hidePassword("http://tv.example/get.php?username=USER&password=PASS")})"
        assertEquals("Preparing BBC One (http://tv.example/get.php?username=USER&password=***)", hidePasswordsIn(line))
    }

    @Test
    fun everyAddressInTextIsHidden() {
        assertEquals(
            "Preparing BBC One (http://tv.example:8080/live/USER/***/123.ts)",
            hidePasswordsIn("Preparing BBC One (http://tv.example:8080/live/USER/PASS/123.ts)")
        )
        // A channel named after its address (a playlist entry without a name), in the older form
        assertEquals(
            "Preparing http://tv.example:8080/USER/***/123 (http://tv.example:8080/USER/***/123)",
            hidePasswordsIn("Preparing http://tv.example:8080/USER/PASS/123 (http://tv.example:8080/USER/PASS/123)")
        )
        assertEquals(
            "Recovery attempt 1 for http://tv.example:8080/USER/***/123: prolonged buffering",
            hidePasswordsIn("Recovery attempt 1 for http://tv.example:8080/USER/PASS/123: prolonged buffering")
        )
        // An error's text, an address in quotes, two in one line
        assertEquals(
            "ERROR_CODE_IO_UNSPECIFIED: IOException: 'http://USER:***@tv.example/x.m3u8' failed",
            hidePasswordsIn("ERROR_CODE_IO_UNSPECIFIED: IOException: 'http://USER:PASS@tv.example/x.m3u8' failed")
        )
        assertEquals(
            "From http://tv.example/get.php?username=USER&password=*** to https://tv.example/live/USER/***/1.m3u8.",
            hidePasswordsIn("From http://tv.example/get.php?username=USER&password=PASS to https://tv.example/live/USER/PASS/1.m3u8.")
        )
        // A password last keeps the bracket closed after it, and one that ends in a bracket is hidden whole
        assertEquals(
            "Guide (http://tv.example/xmltv.php?username=USER&password=***).",
            hidePasswordsIn("Guide (http://tv.example/xmltv.php?username=USER&password=PASS).")
        )
        assertEquals("(http://tv.example/xmltv.php?password=***)", hidePasswordsIn("(http://tv.example/xmltv.php?password=PA)SS)"))
        // Text without an address, or with one that holds no password, stays as it is
        assertEquals("Ready in 840 ms", hidePasswordsIn("Ready in 840 ms"))
        assertEquals(
            "Preparing Big Buck Bunny (https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8)",
            hidePasswordsIn("Preparing Big Buck Bunny (https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8)")
        )
    }

    @Test
    fun oddInputNeverThrows() {
        val odd = listOf(
            "", " ", ":", "://", "http:", "http://", "http:///", "http://@", "http://:@", "http://u:p@", "http://?", "http://#",
            "?password=", "&pass=x", "http://h/live/", "http://h/live//", "http://h//", "a://b", "1http://x", "x://",
            "http://h/live/u/p", "(http://)", "'http://h'", "(", "http://h/\u0000/p/1", "\u0000http://h/live/u/p/1.ts",
            "http://h/" + "a/".repeat(10_000) + "1", "http://h/" + "1".repeat(10_000) + "x", "a".repeat(10_000) + "://",
        )
        for (input in odd) {
            hidePassword(input)
            hidePasswordsIn(input)
        }
        assertEquals(
            "http://h/x?" + "&".repeat(10_000) + "password=***",
            hidePassword("http://h/x?" + "&".repeat(10_000) + "password=p")
        )
    }
}
