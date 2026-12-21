package com.nauty.p3d.home

import org.junit.Assert.assertEquals
import org.junit.Test

class WebFavoritesTest {
    @Test
    fun oneAddressWrittenInSeveralWays() {
        val a = WebFavorites.same("https://www.instagram.com/reel/abc/")
        assertEquals(a, WebFavorites.same("instagram.com/reel/abc"))
        assertEquals(a, WebFavorites.same("http://Instagram.com/reel/abc"))
    }

    @Test
    fun namesAreTheSiteAndTheFirstStep() {
        assertEquals("instagram.com", WebFavorites.nameOf("https://www.instagram.com/"))
        assertEquals("instagram.com/reel", WebFavorites.nameOf("https://www.instagram.com/reel/abc/?igsh=x"))
        assertEquals("vimeo.com", WebFavorites.nameOf("vimeo.com"))
    }
}
