package com.nauty.p3d.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvServiceTest {
    @Test fun tvClientsTakePriority() {
        val expected = mapOf(
            TvService.DISNEY to "com.disney.disneyplus",
            TvService.PRIME to "com.amazon.amazonvideo.livingroom",
            TvService.NETFLIX to "com.netflix.ninja",
        )
        for ((service, pkg) in expected) {
            assertEquals(pkg to true, service.resolve({ it }, { error("Unexpected mobile lookup") }))
        }
    }

    @Test fun onlyNetflixFallsBackToMobile() {
        assertEquals("com.netflix.mediaclient" to false, TvService.NETFLIX.resolve({ null }, { it }))
        assertNull(TvService.DISNEY.resolve({ null }, { it }))
        assertNull(TvService.PRIME.resolve({ null }, { it }))
    }

    @Test fun missingClientsHaveNoRoute() {
        for (service in TvService.entries) assertNull(service.resolve<String>({ null }, { null }))
    }
}
