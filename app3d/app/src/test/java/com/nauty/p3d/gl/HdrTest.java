package com.nauty.p3d.gl;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class HdrTest {
    private static byte[] info(int mastering, int cll) {
        byte[] b = new byte[25];
        b[17] = (byte) mastering; b[18] = (byte) (mastering >> 8);
        b[21] = (byte) cll;       b[22] = (byte) (cll >> 8);
        return b;
    }

    @Test public void pqOfKnownLevels() {
        assertEquals(0.5081f, Hdr.pq(100f), 0.001f);
        assertEquals(0.5807f, Hdr.pq(203f), 0.001f);
        assertEquals(0.7518f, Hdr.pq(1000f), 0.001f);
        assertEquals(1f, Hdr.pq(10000f), 0.001f);
        assertEquals(0f, Hdr.pq(0f), 0.001f);
    }

    @Test public void theBrightestSpotWrittenInTheVideo() {
        assertEquals(720f, Hdr.peakNit(info(4000, 720)), 0f);
        assertEquals(4000f, Hdr.peakNit(info(4000, 0)), 0f);
    }

    @Test public void withoutItTheUsualOne() {
        assertEquals(Hdr.USUAL_PEAK_NIT, Hdr.peakNit(null), 0f);
        assertEquals(Hdr.USUAL_PEAK_NIT, Hdr.peakNit(new byte[25]), 0f);
        assertEquals(Hdr.USUAL_PEAK_NIT, Hdr.peakNit(new byte[3]), 0f);
    }

    @Test public void neverDimmerThanTheScreen() {
        assertEquals(Hdr.SCREEN_NIT, Hdr.peakNit(info(0, 90)), 0f);
    }

    @Test public void subtitlesAtReferenceWhite() {
        assertEquals(0.5807f, Hdr.subtitleWhite(Hdr.PQ), 0.001f);
        assertEquals(0.75f, Hdr.subtitleWhite(Hdr.HLG), 0f);
    }

    @Test public void dolbyDecoderGivesItsOwnSignal() {
        assertEquals(Hdr.DOLBY, Hdr.decodedAs("c2.dolby.decoder.hevc", 6, 3));
        assertEquals(Hdr.DOLBY, Hdr.decodedAs("c2.dolby.decoder.hevc", 6, 0));
        assertEquals(Hdr.NONE, Hdr.decodedAs("c2.dolby.decoder.hevc", 1, 3));
    }

    @Test public void otherDecodersGiveTheBaseLayer() {
        assertEquals(Hdr.PQ, Hdr.decodedAs("c2.qti.hevc.decoder", 6, 6));
        assertEquals(Hdr.HLG, Hdr.decodedAs("c2.qti.hevc.decoder", 6, 7));
        assertEquals(Hdr.NONE, Hdr.decodedAs("c2.qti.hevc.decoder", 1, 3));
        assertEquals(Hdr.PQ, Hdr.decodedAs("c2.dolby.decoder.hevc", 6, 6));
        assertEquals(Hdr.NONE, Hdr.decodedAs(null, 0, 0));
    }
}
