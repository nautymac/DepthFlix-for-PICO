package com.nauty.p3d.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebTest {
    @Test
    fun addressesAndSearches() {
        assertEquals("https://www.primevideo.com", WebPlayer.addressOf("www.primevideo.com"))
        assertEquals("https://youtu.be/abc", WebPlayer.addressOf("youtu.be/abc"))
        assertEquals("http://192.168.0.2:80/a", WebPlayer.addressOf("http://192.168.0.2:80/a"))
        assertEquals("https://www.google.com/search?q=3d+movie.", WebPlayer.addressOf("3d movie."))
        assertTrue(WebPlayer.addressOf("영화").startsWith("https://www.google.com/search?q=%"))
    }

    @Test
    fun onlyYouTubeAndItsSignInGoToGecko() {
        for (a in listOf("https://www.youtube.com/watch?v=1", "https://youtu.be/1", "https://m.youtube.com", "https://accounts.google.com/x", "https://www.netflix.com/browse"))
            assertTrue(a, WebPlayer.wantsGecko(a))
        for (a in listOf("https://www.primevideo.com/", "https://www.google.com/search?q=youtube.com", "https://notyoutube.com/", "https://x.com/?u=youtube.com"))
            assertTrue(a, !WebPlayer.wantsGecko(a))
    }

    @Test
    fun noVideoIsNoState() {
        assertNull(PlayerJson.state("null", PlayerState()))
        assertNull(PlayerJson.state(null, PlayerState()))
        assertNull(PlayerJson.state("\"oops\"", PlayerState()))
    }

    @Test
    fun titleAndNextStayWhenThePageHidesItsControls() {
        val shown =
            PlayerJson.state(
                """{"t":12.5,"d":100,"paused":false,"prime":true,"awake":true,"title":"A · S1 E1","cap":"hi","skip":"","next":true}""",
                PlayerState())!!
        assertEquals(12.5f, shown.positionSeconds, 0f)
        assertTrue(shown.hasNext)
        val hidden =
            PlayerJson.state("""{"t":13,"d":100,"paused":false,"prime":true,"awake":false,"title":"","cap":"","skip":"","next":false}""", shown)!!
        assertEquals("A · S1 E1", hidden.title)
        assertTrue(hidden.hasNext)
        assertEquals(shown.lasting(), hidden.lasting())
    }

    @Test
    fun aLiveStreamHasNoLength() {
        assertEquals(0f, PlayerJson.state("""{"t":5,"d":null,"paused":false}""", PlayerState())!!.durationSeconds, 0f)
    }

    @Test
    fun choicesWithoutALabelAreLeftOut() {
        val c = PlayerJson.choices("""[{"k":"a","l":"한국어","d":"","s":true},{"k":"b","l":"","d":"","s":false}]""")
        assertEquals(listOf(PlayerChoice("a", "한국어", "", true)), c)
        assertTrue(PlayerJson.choices("nonsense").isEmpty())
    }

    @Test
    fun everyPrimeVideoOpensInTheWebView() {
        for (region in PrimeRegion.entries) assertFalse(region.name, WebPlayer.wantsGecko(region.address))
    }
}
