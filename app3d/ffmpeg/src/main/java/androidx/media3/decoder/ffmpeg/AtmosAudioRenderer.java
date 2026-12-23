package androidx.media3.decoder.ffmpeg;

import android.annotation.TargetApi;
import android.content.Context;
import android.media.AudioManager;
import android.media.Spatializer;
import android.os.Handler;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.common.util.Util;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.exoplayer.audio.AudioRendererEventListener;
import androidx.media3.exoplayer.audio.AudioSink;
import androidx.media3.exoplayer.audio.DecoderAudioRenderer;

/**
 * 돌비 애트모스(E-AC-3 JOC)를 위쪽 스피커까지 풀어 내보낸다 ({@link AtmosAudioDecoder}).
 *
 * <p>위쪽 소리를 들려줄 수 있는 기기에서만 나선다. 아니면 {@link FfmpegAudioRenderer} 가 지금까지처럼
 * 바탕 채널을 맡는다. 두 귀용 소리로 바꾸는 일은 기기의 공간 음향이 한다.
 */
@UnstableApi
public final class AtmosAudioRenderer extends DecoderAudioRenderer<AtmosAudioDecoder> {

  private static final int NUM_BUFFERS = 16;
  /** E-AC-3 액세스 유닛은 보통 이보다 작다. 모자라면 늘어난다. */
  private static final int INPUT_BUFFER_SIZE = 960 * 6;

  private final boolean height;

  public AtmosAudioRenderer(Context context, @Nullable Handler handler,
      @Nullable AudioRendererEventListener listener, AudioSink sink) {
    super(handler, listener, sink);
    height = AtmosAudioDecoder.isAvailable() && playsHeight(context);
  }

  /**
   * 이 기기가 여러 채널을 공간 음향으로 들려주는가. 이 채널 구성을 받는지는 묻지 않는다 — PICO OS 는
   * canBeSpatialized 에 늘 아니라고 하면서 실제로는 공간 음향으로 내보낸다. 정말 못 받는 기기라면
   * 시스템이 열두 채널을 두 채널로 섞어 주므로 빠지는 소리는 없다.
   */
  public static boolean playsHeight(Context context) {
    return Util.SDK_INT >= 32 && Api32.isSpatial(context);
  }

  @TargetApi(32)
  private static final class Api32 {
    static boolean isSpatial(Context context) {
      AudioManager audio = context.getSystemService(AudioManager.class);
      Spatializer spatializer = audio == null ? null : audio.getSpatializer();
      return spatializer != null && spatializer.isAvailable() && spatializer.isEnabled();
    }
  }

  @Override
  public String getName() {
    return "AtmosAudioRenderer";
  }

  @Override
  protected @C.FormatSupport int supportsFormatInternal(Format format) {
    if (!MimeTypes.AUDIO_E_AC3.equals(format.sampleMimeType)
        && !MimeTypes.AUDIO_E_AC3_JOC.equals(format.sampleMimeType)) {
      return C.FORMAT_UNSUPPORTED_TYPE;
    }
    if (!height || !sinkSupportsFormat(
        Util.getPcmFormat(C.ENCODING_PCM_16BIT, AtmosAudioDecoder.CHANNELS, 48000))) {
      return C.FORMAT_UNSUPPORTED_SUBTYPE;
    }
    return format.cryptoType == C.CRYPTO_TYPE_NONE ? C.FORMAT_HANDLED : C.FORMAT_UNSUPPORTED_DRM;
  }

  @Override
  protected AtmosAudioDecoder createDecoder(Format format, @Nullable CryptoConfig cryptoConfig)
      throws FfmpegDecoderException {
    return new AtmosAudioDecoder(format, NUM_BUFFERS,
        format.maxInputSize != Format.NO_VALUE ? format.maxInputSize : INPUT_BUFFER_SIZE);
  }

  @Override
  protected Format getOutputFormat(AtmosAudioDecoder decoder) {
    return Util.getPcmFormat(
        C.ENCODING_PCM_16BIT, decoder.getChannelCount(), decoder.getSampleRate());
  }
}
