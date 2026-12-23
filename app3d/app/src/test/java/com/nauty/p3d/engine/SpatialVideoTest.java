package com.nauty.p3d.engine;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** FFmpeg 의 시험 영상(multiview.mov, pico-mv-hevc.mp4)에서 떼어 온 stsd 상자로 본다. */
public class SpatialVideoTest {

    private static final String APPLE =
            "000001b7737473640000000000000001000001a768766331000000000000000100000000000000000000020000000200" +
            "078004380048000000480000000000000001044845564300000000000000000000000000000000000000000000000000" +
            "00000018ffff0000009f68766343010160000000b000000000007bf000fcfdf8f800000b04a00001003840010c11ffff" +
            "016000000300b0000003000003007b15c15b0020002824c197060200000300bf8000000300007b8d07800440a01e5c52" +
            "bf48a100010024420101016000000300b0000003000003007ba003c0801107cb8815ee45954d4040404020a200010007" +
            "4401c02cbc14c9a7000100094e01b004040a8020800000002b6c68764301f000fccb02a10001000a42090e822e458aa0" +
            "0501a20001000944094802cbc14da80500000012636f6c726e636c630001000100010000006576657875000000456579" +
            "65730000000d7374726900000000030000001863616d7300000010626c696e0000000000004b2800000018636d667900" +
            "0000106461646a00000000000000c80000001870726f6a0000001070726a6900000000726563740000000c68666f7600" +
            "00f7a800000000";
    private static final String PICO =
            "0000015a7374736400000000000000010000014a68766331000000000000000100000000000000000000000000000000" +
            "080006000048000000480000000000000001000000000000000000000000000000000000000000000000000000000000" +
            "00000018ffff0000009968766343010160000000b0000000000099f000fcfdf8f800000303a00001003640010c11ffff" +
            "016000000300b0000003000003009993056f99200028245970602000000300f880000003000998d08000600a00c97d20" +
            "a100010028420101016000000300b00000030000030099a001002006016593b9326bbe9a82830281768509a020a20001" +
            "000d4401c4e30f09c180c7b48a0140000000346c68764301f000fcc302a10001000e42090e85b9326bbe802ed0a13404" +
            "a20001000e4409484a430f09c180c7b48a014000000013636f6c726e636c780005000100060000000014627472740000" +
            "0000019f9ff8019f9ff8";

    @Test public void findsTheSecondLayersSettings() {
        for (String stsd : new String[] {APPLE, PICO}) {
            byte[] nals = parse(stsd);
            assertEquals(2, startCodes(nals));   // SPS 와 PPS, 둘 다 1번 층
            assertArrayEquals(new byte[] {0, 0, 0, 1, 0x42, 0x09}, Arrays.copyOf(nals, 6));
        }
    }

    @Test public void ordinaryHevcIsLeftAlone() {
        assertNull(parse(APPLE.replace("6c687643", "66726565")));   // lhvC -> free
    }

    @Test public void brokenBoxesDoNotCrash() {
        byte[] whole = bytes(APPLE);
        for (int n = 16; n < whole.length; n++) SpatialVideo.parse(Arrays.copyOf(whole, n), n);
        for (int i = 16; i < whole.length; i++) {
            byte[] bad = whole.clone();
            bad[i] = (byte) 0xFF;
            SpatialVideo.parse(bad, bad.length);
        }
    }

    @Test public void trackIsGivenBothLayers() {
        Format hevc = new Format.Builder().setSampleMimeType(MimeTypes.VIDEO_H265)
                .setInitializationData(Collections.singletonList(new byte[] {1, 2})).build();
        byte[] second = parse(APPLE);
        Format f = SpatialVideo.layered(hevc, second);
        assertEquals(SpatialVideo.MIME, f.sampleMimeType);
        assertEquals(1, f.initializationData.size());
        assertEquals(2 + second.length, f.initializationData.get(0).length);
    }

    private static byte[] parse(String hex) {
        byte[] b = bytes(hex);
        return SpatialVideo.parse(b, b.length);
    }

    private static int startCodes(byte[] b) {
        int n = 0;
        for (int i = 0; i + 4 <= b.length; i++) {
            if (b[i] == 0 && b[i + 1] == 0 && b[i + 2] == 0 && b[i + 3] == 1) n++;
        }
        return n;
    }

    private static byte[] bytes(String hex) {
        assertNotNull(hex);
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
