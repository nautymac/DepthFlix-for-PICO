package com.nauty.p3d.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageMediaTest {
    @Test
    fun handlesJsonFromBothEngines() {
        val media = PageMedia(true, .05f, 0f, .4f, 1f)
        assertEquals(media, PageMedia.parse("\"video,0.05,0,0.4,1\""))
        assertEquals(media, PageMedia.parse("video,0.05,0,0.4,1"))
        assertFalse(PageMedia.parse("\"img,0,0,1,1\"")!!.video)
    }

    @Test
    fun rejectsInvalidOrMissingRegions() {
        for (raw in listOf(null, "", "null", "\"\"", "text,0,0,1,1", "video,0,0,NaN,1",
                "img,0,0,1,0", "img,0,0,.9", "img,-.1,0,.9,1", "img,0,.2,1,1", "img,0,0,x,1,1")) {
            assertNull(raw, PageMedia.parse(raw))
        }
    }

    @Test
    fun followsChangesOfKindAndAllFourEdges() {
        val media = PageMedia(false, .1f, .2f, .5f, .6f)
        assertTrue(media.samePlace(media.copy(left = .1001f)))
        assertFalse(media.samePlace(media.copy(video = true)))
        assertFalse(media.samePlace(media.copy(left = .11f)))
        assertFalse(media.samePlace(media.copy(top = .19f)))
        assertFalse(media.samePlace(media.copy(width = .48f)))
        assertFalse(media.samePlace(media.copy(height = .5f)))
    }
}
