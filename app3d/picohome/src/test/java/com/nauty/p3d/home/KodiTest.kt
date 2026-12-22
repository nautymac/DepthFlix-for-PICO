package com.nauty.p3d.home

import org.junit.Assert.assertEquals
import org.junit.Test

class KodiTest {
    @Test fun objectsWithNothingBetweenAreCut() {
        val stream = """{"id":1,"result":"OK"}{"method":"Player.OnPlay","params":{"data":{}}}"""
        assertEquals(
            listOf("""{"id":1,"result":"OK"}""", """{"method":"Player.OnPlay","params":{"data":{}}}"""),
            JsonObjects().feed(stream.toCharArray()),
        )
    }

    @Test fun bracesAndQuotesInsideStringsDoNotCount() {
        val one = """{"result":{"Container.FolderPath":"plugin://a/?x={\"b\":\"}\"}"}}"""
        assertEquals(listOf(one), JsonObjects().feed(one.toCharArray()))
    }

    @Test fun anObjectCanArriveInPieces() {
        val objects = JsonObjects()
        assertEquals(emptyList<String>(), objects.feed("""{"id":2,"res""".toCharArray()))
        assertEquals(listOf("""{"id":2,"result":[]}"""), objects.feed("""ult":[]}  """.toCharArray()))
    }

    @Test fun labelsWrittenForPeopleBecomeNumbers() {
        assertEquals(3840, Kodi.number("3,840"))
        assertEquals(2160, Kodi.number("2160"))
        assertEquals(0, Kodi.number(""))
        assertEquals(0, Kodi.number(null))
    }

    @Test fun qualityNames() {
        assertEquals("4K", Kodi.quality(3840, 2160))
        assertEquals("4K", Kodi.quality(3840, 1600))
        assertEquals("1440p", Kodi.quality(2560, 1440))
        assertEquals("1080p", Kodi.quality(1920, 1080))
        assertEquals("1080p", Kodi.quality(1920, 800))
        assertEquals("720p", Kodi.quality(1280, 720))
        assertEquals("540p", Kodi.quality(960, 540))
    }
}
