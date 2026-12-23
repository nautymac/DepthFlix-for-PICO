package androidx.media3.decoder.ffmpeg;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.Log;
import androidx.media3.common.util.Util;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.SimpleDecoder;
import androidx.media3.decoder.SimpleDecoderOutputBuffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * E-AC-3 디코더. 돌비 애트모스(JOC)가 실려 있으면 위쪽 스피커까지 있는 7.1.4 로 풀고, 아니면
 * FFmpeg 에 그대로 맡긴다.
 *
 * <p>mkv 처럼 컨테이너가 애트모스라고 적어 주지 않는 파일이 많아 첫 데이터를 보고 정한다. 한 번
 * 정하면 채널 수를 바꿀 수 없으므로, 애트모스로 정한 뒤에 풀지 못하는 구간은 FFmpeg 이 낸 바탕
 * 채널을 7.1.4 의 제자리에 넣어 소리가 끊기지 않게 한다.
 */
/* package */ final class AtmosAudioDecoder
    extends SimpleDecoder<DecoderInputBuffer, SimpleDecoderOutputBuffer, FfmpegDecoderException> {

  static final int CHANNELS = 12;
  private static final int SAMPLE_RATE = 48000;
  private static final int OUTPUT_BUFFER_SIZE = 4 * 1536 * CHANNELS * 2;
  /** 이만큼 잇달아 실패하면 다음 탐색까지 FFmpeg 만 쓴다. */
  private static final int GIVE_UP_AFTER = 8;

  private static final boolean AVAILABLE = load();

  private final FfmpegAudioDecoder ffmpeg;
  private final SimpleDecoderOutputBuffer bed = new SimpleDecoderOutputBuffer(buffer -> {});
  private final boolean declared;
  private final long[] pts = new long[1];

  private boolean decided;
  private volatile boolean atmos;
  private long handle;
  private boolean restart = true;
  private boolean bedRestart;
  private int failures;

  AtmosAudioDecoder(Format format, int buffers, int inputBufferSize) throws FfmpegDecoderException {
    super(new DecoderInputBuffer[buffers], new SimpleDecoderOutputBuffer[buffers]);
    ffmpeg = new FfmpegAudioDecoder(format, 1, 1, inputBufferSize, /* outputFloat= */ false);
    declared = MimeTypes.AUDIO_E_AC3_JOC.equals(format.sampleMimeType);
    setInitialInputBufferSize(inputBufferSize);
  }

  static boolean isAvailable() {
    return AVAILABLE && FfmpegLibrary.isAvailable();
  }

  private static boolean load() {
    try {
      System.loadLibrary("atmosJNI");
      return true;
    } catch (UnsatisfiedLinkError e) {
      return false;
    }
  }

  @Override
  public String getName() {
    return atmos ? "openjoc" : ffmpeg.getName();
  }

  @Override
  protected DecoderInputBuffer createInputBuffer() {
    // 상위 생성자가 부르므로 ffmpeg 은 아직 없다. 그쪽과 같은 버퍼여야 그대로 넘길 수 있다.
    return new DecoderInputBuffer(
        DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT, FfmpegLibrary.getInputBufferPaddingSize());
  }

  @Override
  protected SimpleDecoderOutputBuffer createOutputBuffer() {
    return new SimpleDecoderOutputBuffer(this::releaseOutputBuffer);
  }

  @Override
  protected FfmpegDecoderException createUnexpectedDecodeException(Throwable error) {
    return new FfmpegDecoderException("Unexpected decode error", error);
  }

  @Override
  @Nullable
  protected FfmpegDecoderException decode(
      DecoderInputBuffer in, SimpleDecoderOutputBuffer out, boolean reset) {
    ByteBuffer data = Util.castNonNull(in.data);
    if (!decided) {
      decided = true;
      if (declared || nativeIsAtmos(data, data.limit())) handle = nativeCreate();
      atmos = handle != 0;
      Log.i("P3D", "E-AC-3 소리: " + (atmos ? "애트모스 7.1.4" : "애트모스 아님"));
    }
    if (!atmos) return ffmpeg.decode(in, out, reset);

    if (reset) {
      restart();
      failures = 0;
      bedRestart = true;
    }
    if (failures < GIVE_UP_AFTER) {
      ByteBuffer pcm = out.init(in.timeUs, OUTPUT_BUFFER_SIZE);
      long at = restart ? in.timeUs * SAMPLE_RATE / C.MICROS_PER_SECOND : Long.MIN_VALUE;
      int size = nativeDecode(handle, data, data.limit(), at, pcm, pts);
      if (size >= 0) {
        restart = false;
        failures = 0;
        bedRestart = true;
        // 유닛의 끝은 다음 것이 와야 알 수 있어 첫 번째에는 나오는 것이 없다.
        out.shouldBeSkipped = size == 0;
        if (size > 0) out.timeUs = pts[0] * C.MICROS_PER_SECOND / SAMPLE_RATE;
        pcm.position(0);
        pcm.limit(size);
        return null;
      }
      failures++;
      restart();
    }
    return decodeBed(in, out);
  }

  private void restart() {
    nativeFlush(handle);
    restart = true;
  }

  @Nullable
  private FfmpegDecoderException decodeBed(DecoderInputBuffer in, SimpleDecoderOutputBuffer out) {
    bed.clear();
    FfmpegDecoderException error = ffmpeg.decode(in, bed, bedRestart);
    bedRestart = false;
    if (error != null) return error;
    if (bed.shouldBeSkipped) {
      out.shouldBeSkipped = true;
      return null;
    }
    ByteBuffer from = Util.castNonNull(bed.data);
    int channels = ffmpeg.getChannelCount();
    ByteBuffer to = out.init(in.timeUs, from.limit() / channels * CHANNELS);
    spread(from, channels, to);
    return null;
  }

  /** 바탕 채널을 7.1.4 의 제자리에 넣는다. 나머지는 소리가 없다. */
  static void spread(ByteBuffer from, int channels, ByteBuffer to) {
    int[] place = places(channels);
    from.order(ByteOrder.nativeOrder());
    to.order(ByteOrder.nativeOrder());
    int frames = from.limit() / 2 / channels;
    for (int i = 0; i < frames; i++) {
      for (int c = 0; c < CHANNELS; c++) to.putShort((i * CHANNELS + c) * 2, (short) 0);
      for (int c = 0; c < channels; c++) {
        to.putShort((i * CHANNELS + place[c]) * 2, from.getShort((i * channels + c) * 2));
      }
    }
    to.position(0);
    to.limit(frames * CHANNELS * 2);
  }

  /** FFmpeg 이 내는 순서의 각 채널이 7.1.4 (FL FR FC LFE BL BR SL SR …) 에서 갖는 자리. */
  private static int[] places(int channels) {
    switch (channels) {
      case 1: return new int[] {2};
      case 4: return new int[] {0, 1, 6, 7};
      case 5: return new int[] {0, 1, 2, 6, 7};
      case 6: return new int[] {0, 1, 2, 3, 6, 7};
      default: return new int[] {0, 1, 2, 3, 4, 5, 6, 7};
    }
  }

  @Override
  public void release() {
    super.release();
    ffmpeg.release();
    if (handle != 0) nativeRelease(handle);
    handle = 0;
  }

  int getChannelCount() {
    return atmos ? CHANNELS : ffmpeg.getChannelCount();
  }

  int getSampleRate() {
    return atmos ? SAMPLE_RATE : ffmpeg.getSampleRate();
  }

  private static native boolean nativeIsAtmos(ByteBuffer data, int size);

  private static native long nativeCreate();

  private static native int nativeDecode(
      long handle, ByteBuffer input, int size, long pts, ByteBuffer output, long[] outPts);

  private static native void nativeFlush(long handle);

  private static native void nativeRelease(long handle);
}
