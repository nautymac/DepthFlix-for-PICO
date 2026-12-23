// OpenJOC(Apache-2.0)의 C 인터페이스를 AtmosAudioDecoder 에 잇는다.
// E-AC-3 JOC 를 7.1.4 로 풀어 16비트 정수로 낸다.
#include <jni.h>
#include <math.h>
#include <android/log.h>

#include "openjoc.h"

#define ATMOS(RETURN, NAME, ...)                                                             \
  extern "C" JNIEXPORT RETURN                                                                \
      Java_androidx_media3_decoder_ffmpeg_AtmosAudioDecoder_##NAME(JNIEnv *env, jclass clazz, \
                                                                   ##__VA_ARGS__)

static const int CHANNELS = 12;
// 액세스 유닛 하나는 최대 1536 표본이다.
static const int FRAME_BYTES = 1536 * CHANNELS * 2;

static openjoc_stream_decoder *decoderOf(jlong handle) {
  return reinterpret_cast<openjoc_stream_decoder *>(handle);
}

static jint failed(openjoc_stream_decoder *decoder, openjoc_status status) {
  const char *why = openjoc_stream_decoder_last_error(decoder);
  __android_log_print(ANDROID_LOG_WARN, "P3D", "애트모스 디코더: %d %s", status, why ? why : "");
  return -static_cast<jint>(status);
}

ATMOS(jboolean, nativeIsAtmos, jobject data, jint size) {
  openjoc_classifier *classifier = nullptr;
  if (openjoc_classifier_create(&classifier) != OPENJOC_STATUS_OK) return JNI_FALSE;
  openjoc_classification kind = OPENJOC_CLASSIFICATION_UNKNOWN;
  openjoc_classifier_send_chunk(classifier,
                                static_cast<uint8_t *>(env->GetDirectBufferAddress(data)), size,
                                &kind);
  // 뒤따르는 유닛이 있어야 끝을 알 수 있으므로, 하나만 볼 때는 여기서 닫아 준다.
  if (kind == OPENJOC_CLASSIFICATION_UNKNOWN) openjoc_classifier_finish(classifier, &kind);
  openjoc_classifier_destroy(classifier);
  return kind == OPENJOC_CLASSIFICATION_CONFIRMED_JOC;
}

ATMOS(jlong, nativeCreate) {
  openjoc_decoder_config config = {};
  if (openjoc_decoder_config_init_v1_7(&config) != OPENJOC_STATUS_OK) return 0;
  config.render_mode = OPENJOC_RENDER_SPEAKER;
  config.speaker_layout = "7.1.4";  // FL FR FC LFE BL BR SL SR TFL TFR TBL TBR = 안드로이드의 순서
  openjoc_stream_decoder *decoder = nullptr;
  openjoc_status status = openjoc_stream_decoder_create(&config, &decoder);
  if (status != OPENJOC_STATUS_OK) {
    __android_log_print(ANDROID_LOG_WARN, "P3D", "애트모스 디코더를 못 만들었다: %d", status);
    return 0;
  }
  return reinterpret_cast<jlong>(decoder);
}

/**
 * 한 덩이를 넣고 나온 소리를 전부 output 에 담는다.
 *
 * @param pts      이 덩이의 시각(1/48000초). 이어지는 덩이면 Long.MIN_VALUE
 * @param outPts   나온 소리의 시각. 디코더의 지연은 이미 빠져 있다
 * @return 담은 바이트 수, 실패하면 음수(openjoc_status)
 */
ATMOS(jint, nativeDecode, jlong handle, jobject input, jint size, jlong pts, jobject output,
      jlongArray outPts) {
  openjoc_stream_decoder *decoder = decoderOf(handle);
  openjoc_status status = openjoc_stream_decoder_send_chunk(
      decoder, static_cast<uint8_t *>(env->GetDirectBufferAddress(input)), size, pts, 0);
  if (status != OPENJOC_STATUS_OK && status != OPENJOC_STATUS_NEED_MORE_INPUT &&
      status != OPENJOC_STATUS_FRAME_AVAILABLE && status != OPENJOC_STATUS_OUTPUT_PENDING) {
    return failed(decoder, status);
  }

  int16_t *out = static_cast<int16_t *>(env->GetDirectBufferAddress(output));
  const jlong capacity = env->GetDirectBufferCapacity(output);
  jint written = 0;
  while (capacity - written >= FRAME_BYTES) {
    openjoc_pcm_frame frame = {};
    openjoc_pcm_frame_init(&frame);
    status = openjoc_stream_decoder_receive_frame(decoder, &frame);
    if (status == OPENJOC_STATUS_NEED_MORE_INPUT) break;
    if (status != OPENJOC_STATUS_FRAME_AVAILABLE) return failed(decoder, status);
    const size_t values = frame.sample_count * frame.channel_count;
    if (frame.channel_count != CHANNELS || frame.sample_rate != 48000 ||
        values * 2 > static_cast<size_t>(capacity - written)) {
      return -OPENJOC_STATUS_FORMAT_CHANGED;
    }
    if (written == 0) {
      jlong at = frame.pts_samples;
      env->SetLongArrayRegion(outPts, 0, 1, &at);
    }
    for (size_t i = 0; i < values; i++) {
      out[i] = static_cast<int16_t>(lrintf(fmaxf(-32768.f, fminf(32767.f, frame.data[i] * 32768.f))));
    }
    out += values;
    written += values * 2;
  }
  return written;
}

ATMOS(void, nativeFlush, jlong handle) { openjoc_stream_decoder_flush(decoderOf(handle)); }

ATMOS(void, nativeRelease, jlong handle) { openjoc_stream_decoder_destroy(decoderOf(handle)); }
