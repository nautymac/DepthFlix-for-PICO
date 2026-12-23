package androidx.media3.decoder.ffmpeg;

import static org.junit.Assert.assertEquals;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Test;

/** 애트모스를 풀지 못하는 구간에 바탕 채널이 7.1.4 의 제자리로 가는가. */
public class AtmosAudioDecoderTest {

  // FL FR FC LFE BL BR SL SR TFL TFR TBL TBR
  @Test public void fivePointOneGoesToSides() {
    check(new int[] {1, 2, 3, 4, 5, 6}, new int[] {1, 2, 3, 4, 0, 0, 5, 6, 0, 0, 0, 0});
  }

  @Test public void sevenPointOneKeepsItsOrder() {
    check(new int[] {1, 2, 3, 4, 5, 6, 7, 8}, new int[] {1, 2, 3, 4, 5, 6, 7, 8, 0, 0, 0, 0});
  }

  @Test public void stereoStaysInFront() {
    check(new int[] {1, 2}, new int[] {1, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
  }

  private static void check(int[] in, int[] want) {
    int frames = 3;
    ByteBuffer from = ByteBuffer.allocateDirect(in.length * 2 * frames).order(ByteOrder.nativeOrder());
    for (int f = 0; f < frames; f++) for (int v : in) from.putShort((short) (v + 100 * f));
    from.flip();
    ByteBuffer to = ByteBuffer.allocateDirect(24 * frames).order(ByteOrder.nativeOrder());
    for (int i = 0; i < 12 * frames; i++) to.putShort(i * 2, (short) 77);
    AtmosAudioDecoder.spread(from, in.length, to);
    assertEquals(24 * frames, to.limit());
    for (int f = 0; f < frames; f++) {
      for (int c = 0; c < 12; c++) {
        assertEquals(want[c] == 0 ? 0 : want[c] + 100 * f, to.getShort((f * 12 + c) * 2));
      }
    }
  }
}
