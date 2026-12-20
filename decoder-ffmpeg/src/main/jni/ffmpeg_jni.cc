/*
 * Copyright (C) 2016 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
#include <android/log.h>
#include <atomic>
#include <jni.h>
#include <math.h>
#include <stdlib.h>

extern "C" {
#ifdef __cplusplus
#define __STDC_CONSTANT_MACROS
#ifdef _STDINT_H
#undef _STDINT_H
#endif
#include <stdint.h>
#endif
#include <libavcodec/avcodec.h>
#include <libavutil/channel_layout.h>
#include <libavutil/error.h>
#include <libavutil/opt.h>
#include <libswresample/swresample.h>
}

#define LOG_TAG "ffmpeg_jni"
#define LOGE(...) \
  ((void)__android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__))
#define LOGD(...) \
  ((void)__android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__))

#define LIBRARY_FUNC(RETURN_TYPE, NAME, ...)                                   \
  extern "C" {                                                                 \
  JNIEXPORT RETURN_TYPE                                                        \
      Java_androidx_media3_decoder_ffmpeg_FfmpegLibrary_##NAME(JNIEnv *env,    \
                                                               jobject thiz,   \
                                                               ##__VA_ARGS__); \
  }                                                                            \
  JNIEXPORT RETURN_TYPE                                                        \
      Java_androidx_media3_decoder_ffmpeg_FfmpegLibrary_##NAME(                \
          JNIEnv *env, jobject thiz, ##__VA_ARGS__)

#define AUDIO_DECODER_FUNC(RETURN_TYPE, NAME, ...)                   \
  extern "C" {                                                       \
  JNIEXPORT RETURN_TYPE                                              \
      Java_androidx_media3_decoder_ffmpeg_FfmpegAudioDecoder_##NAME( \
          JNIEnv *env, jobject thiz, ##__VA_ARGS__);                 \
  }                                                                  \
  JNIEXPORT RETURN_TYPE                                              \
      Java_androidx_media3_decoder_ffmpeg_FfmpegAudioDecoder_##NAME( \
          JNIEnv *env, jobject thiz, ##__VA_ARGS__)

#define ERROR_STRING_BUFFER_LENGTH 256

// Output format corresponding to AudioFormat.ENCODING_PCM_16BIT.
static const AVSampleFormat OUTPUT_FORMAT_PCM_16BIT = AV_SAMPLE_FMT_S16;
// Output format corresponding to AudioFormat.ENCODING_PCM_FLOAT.
static const AVSampleFormat OUTPUT_FORMAT_PCM_FLOAT = AV_SAMPLE_FMT_FLT;

// Per-track constant gain (ReplayGain / Sound Check style) strictly for
// FFmpeg-decoded Dolby (AC-3 / E-AC-3 / JOC) tracks. Each song gets ONE
// constant gain measured across 8 probe windows (preserving 100% of internal
// dynamics with zero pumping), plus a transparent C1-continuous brickwall
// safety net strictly above 0.94 for rare un-sampled transient peaks.
// When the FFmpeg toggle is OFF, FfmpegAudioRenderer is disabled and this code
// is never executed so original files play untouched via the platform decoder.
static constexpr float DEFAULT_DOLBY_STATIC_GAIN = 1.90f;  // +5.6 dB fallback
static constexpr float MIN_DOLBY_STATIC_GAIN = 1.0f;       // 0.0 dB
static constexpr float MAX_DOLBY_STATIC_GAIN = 3.16f;      // +10.0 dB
static constexpr float DOLBY_BRICKWALL_KNEE = 0.94f;
static constexpr float DOLBY_BRICKWALL_CEILING = 0.99f;
static constexpr float DOLBY_BRICKWALL_HEADROOM =
    DOLBY_BRICKWALL_CEILING - DOLBY_BRICKWALL_KNEE;
static constexpr float DOLBY_PROBE_NOISE_GATE_RMS = 0.005f;

struct DecoderOpaqueState {
  SwrContext *swrContext = nullptr;
  std::atomic<float> targetDolbyGain{DEFAULT_DOLBY_STATIC_GAIN};
  float appliedDolbyGain = DEFAULT_DOLBY_STATIC_GAIN;
  bool gainInitialized = false;
};

struct DolbyProbeContext {
  AVCodecContext *codecCtx = nullptr;
  SwrContext *swrCtx = nullptr;
  double sumWindowRmsSq = 0.0;
  int activeWindows = 0;
  float maxPeak = 0.0f;
  int channelCount = 0;
};

static inline bool isDolbyCodec(AVCodecID codecId) {
  return codecId == AV_CODEC_ID_EAC3 || codecId == AV_CODEC_ID_AC3;
}

static inline float clampDolbyGain(float gain) {
  if (!isfinite(gain)) return DEFAULT_DOLBY_STATIC_GAIN;
  if (gain < MIN_DOLBY_STATIC_GAIN) return MIN_DOLBY_STATIC_GAIN;
  if (gain > MAX_DOLBY_STATIC_GAIN) return MAX_DOLBY_STATIC_GAIN;
  return gain;
}

static inline float softBrickwallSample(float x) {
  if (!isfinite(x)) return 0.0f;
  const float absX = fabsf(x);
  if (absX <= DOLBY_BRICKWALL_KNEE) {
    return x;
  }
  const float excess = absX - DOLBY_BRICKWALL_KNEE;
  const float limited =
      DOLBY_BRICKWALL_KNEE +
      DOLBY_BRICKWALL_HEADROOM *
          tanhf(excess / DOLBY_BRICKWALL_HEADROOM);
  return x < 0.0f ? -limited : limited;
}

static void applyConstantDolbyGain(uint8_t *buffer, int sampleCount,
                                   int channelCount, AVSampleFormat format,
                                   DecoderOpaqueState &state) {
  if (sampleCount <= 0 || channelCount <= 0) return;
  if (format != OUTPUT_FORMAT_PCM_FLOAT && format != OUTPUT_FORMAT_PCM_16BIT) {
    return;
  }

  const float target =
      clampDolbyGain(state.targetDolbyGain.load(std::memory_order_relaxed));
  if (!state.gainInitialized) {
    state.appliedDolbyGain = target;
    state.gainInitialized = true;
  }

  const float startGain = state.appliedDolbyGain;
  const bool needsRamp = fabsf(target - startGain) >= 1e-4f;

  if (!needsRamp) {
    const int totalSamples = sampleCount * channelCount;
    if (format == OUTPUT_FORMAT_PCM_FLOAT) {
      float *samples = reinterpret_cast<float *>(buffer);
      for (int i = 0; i < totalSamples; ++i) {
        samples[i] = softBrickwallSample(samples[i] * target);
      }
    } else {
      int16_t *samples = reinterpret_cast<int16_t *>(buffer);
      for (int i = 0; i < totalSamples; ++i) {
        const float normalized = static_cast<float>(samples[i]) / 32768.0f;
        const float limited = softBrickwallSample(normalized * target);
        long rounded = lroundf(limited * 32767.0f);
        if (rounded > 32767L) rounded = 32767L;
        if (rounded < -32768L) rounded = -32768L;
        samples[i] = static_cast<int16_t>(rounded);
      }
    }
    state.appliedDolbyGain = target;
    return;
  }

  // Smooth one-time transition ramp when async track analysis finishes just after play.
  if (format == OUTPUT_FORMAT_PCM_FLOAT) {
    float *samples = reinterpret_cast<float *>(buffer);
    for (int f = 0; f < sampleCount; ++f) {
      const float t =
          (sampleCount > 1)
              ? (static_cast<float>(f + 1) / static_cast<float>(sampleCount))
              : 1.0f;
      const float g = startGain + (target - startGain) * t;
      const int base = f * channelCount;
      for (int c = 0; c < channelCount; ++c) {
        samples[base + c] = softBrickwallSample(samples[base + c] * g);
      }
    }
  } else {
    int16_t *samples = reinterpret_cast<int16_t *>(buffer);
    for (int f = 0; f < sampleCount; ++f) {
      const float t =
          (sampleCount > 1)
              ? (static_cast<float>(f + 1) / static_cast<float>(sampleCount))
              : 1.0f;
      const float g = startGain + (target - startGain) * t;
      const int base = f * channelCount;
      for (int c = 0; c < channelCount; ++c) {
        const float normalized =
            static_cast<float>(samples[base + c]) / 32768.0f;
        const float limited = softBrickwallSample(normalized * g);
        long rounded = lroundf(limited * 32767.0f);
        if (rounded > 32767L) rounded = 32767L;
        if (rounded < -32768L) rounded = -32768L;
        samples[base + c] = static_cast<int16_t>(rounded);
      }
    }
  }
  state.appliedDolbyGain = target;
}

static const int AUDIO_DECODER_ERROR_INVALID_DATA = -1;
static const int AUDIO_DECODER_ERROR_OTHER = -2;

static jmethodID growOutputBufferMethod;

/**
 * Returns the AVCodec with the specified name, or NULL if it is not available.
 */
const AVCodec *getCodecByName(JNIEnv *env, jstring codecName);

/**
 * Allocates and opens a new AVCodecContext for the specified codec, passing the
 * provided extraData as initialization data for the decoder if it is non-NULL.
 * Returns the created context.
 */
AVCodecContext *createContext(JNIEnv *env, const AVCodec *codec,
                              jbyteArray extraData, jboolean outputFloat,
                              jint rawSampleRate, jint rawChannelCount);

struct GrowOutputBufferCallback {
  uint8_t *operator()(int requiredSize) const;

  JNIEnv *env;
  jobject thiz;
  jobject decoderOutputBuffer;
};

/**
 * Decodes the packet into the output buffer, returning the number of bytes
 * written, or a negative AUDIO_DECODER_ERROR constant value in the case of an
 * error.
 */
int decodePacket(AVCodecContext *context, AVPacket *packet,
                 uint8_t *outputBuffer, int outputSize,
                 GrowOutputBufferCallback growBuffer);

/**
 * Transforms ffmpeg AVERROR into a negative AUDIO_DECODER_ERROR constant value.
 */
int transformError(int errorNumber);

/**
 * Outputs a log message describing the avcodec error number.
 */
void logError(const char *functionName, int errorNumber);

/**
 * Releases the specified context.
 */
void releaseContext(AVCodecContext *context);

jint JNI_OnLoad(JavaVM *vm, void *reserved) {
  JNIEnv *env;
  if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) {
    LOGE("JNI_OnLoad: GetEnv failed");
    return -1;
  }
  jclass clazz =
      env->FindClass("androidx/media3/decoder/ffmpeg/FfmpegAudioDecoder");
  if (!clazz) {
    LOGE("JNI_OnLoad: FindClass failed");
    return -1;
  }
  growOutputBufferMethod =
      env->GetMethodID(clazz, "growOutputBuffer",
                       "(Landroidx/media3/decoder/"
                       "SimpleDecoderOutputBuffer;I)Ljava/nio/ByteBuffer;");
  if (!growOutputBufferMethod) {
    LOGE("JNI_OnLoad: GetMethodID failed");
    return -1;
  }
  return JNI_VERSION_1_6;
}

LIBRARY_FUNC(jstring, ffmpegGetVersion) {
  return env->NewStringUTF(LIBAVCODEC_IDENT);
}

LIBRARY_FUNC(jint, ffmpegGetInputBufferPaddingSize) {
  return (jint)AV_INPUT_BUFFER_PADDING_SIZE;
}

LIBRARY_FUNC(jboolean, ffmpegHasDecoder, jstring codecName) {
  return getCodecByName(env, codecName) != NULL;
}

LIBRARY_FUNC(jlong, ffmpegProbeCreate, jstring codecName) {
  const AVCodec *codec = getCodecByName(env, codecName);
  if (!codec) {
    return 0L;
  }
  AVCodecContext *codecCtx = avcodec_alloc_context3(codec);
  if (!codecCtx) {
    return 0L;
  }
  codecCtx->request_sample_fmt = OUTPUT_FORMAT_PCM_FLOAT;
  if (isDolbyCodec(codecCtx->codec_id) && codecCtx->priv_data) {
    av_opt_set_double(codecCtx->priv_data, "drc_scale", 0.0, 0);
  }
  codecCtx->err_recognition = AV_EF_IGNORE_ERR;
  if (avcodec_open2(codecCtx, codec, NULL) < 0) {
    avcodec_free_context(&codecCtx);
    return 0L;
  }
  DolbyProbeContext *probe = new DolbyProbeContext();
  probe->codecCtx = codecCtx;
  return (jlong)probe;
}

LIBRARY_FUNC(void, ffmpegProbeFlush, jlong jProbe) {
  DolbyProbeContext *probe = (DolbyProbeContext *)jProbe;
  if (!probe || !probe->codecCtx) return;
  avcodec_flush_buffers(probe->codecCtx);
}

LIBRARY_FUNC(void, ffmpegProbeFeedPacket, jlong jProbe, jobject inputData,
             jint inputSize) {
  DolbyProbeContext *probe = (DolbyProbeContext *)jProbe;
  if (!probe || !probe->codecCtx || !inputData || inputSize <= 0) return;

  uint8_t *inputBuffer = (uint8_t *)env->GetDirectBufferAddress(inputData);
  if (!inputBuffer) return;

  AVPacket *packet = av_packet_alloc();
  if (!packet) return;
  packet->data = inputBuffer;
  packet->size = inputSize;

  int ret = avcodec_send_packet(probe->codecCtx, packet);
  av_packet_free(&packet);
  if (ret < 0) return;

  while (true) {
    AVFrame *frame = av_frame_alloc();
    if (!frame) break;
    ret = avcodec_receive_frame(probe->codecCtx, frame);
    if (ret != 0) {
      av_frame_free(&frame);
      break;
    }

    const int channels = probe->codecCtx->ch_layout.nb_channels;
    const int sampleRate = probe->codecCtx->sample_rate;
    const int samples = frame->nb_samples;
    if (channels <= 0 || samples <= 0) {
      av_frame_free(&frame);
      continue;
    }

    if (!probe->swrCtx) {
      ret = swr_alloc_set_opts2(&probe->swrCtx, &probe->codecCtx->ch_layout,
                                OUTPUT_FORMAT_PCM_FLOAT, sampleRate,
                                &probe->codecCtx->ch_layout,
                                probe->codecCtx->sample_fmt, sampleRate, 0,
                                NULL);
      if (ret < 0 || swr_init(probe->swrCtx) < 0) {
        if (probe->swrCtx) swr_free(&probe->swrCtx);
        av_frame_free(&frame);
        break;
      }
    }

    const int outSamplesCap = swr_get_out_samples(probe->swrCtx, samples);
    const int totalCap = outSamplesCap * channels;
    if (totalCap <= 0) {
      av_frame_free(&frame);
      continue;
    }

    float *floatBuf = (float *)av_malloc(sizeof(float) * totalCap);
    if (!floatBuf) {
      av_frame_free(&frame);
      break;
    }

    uint8_t *outPtr = reinterpret_cast<uint8_t *>(floatBuf);
    const int converted =
        swr_convert(probe->swrCtx, &outPtr, outSamplesCap,
                    (const uint8_t **)frame->data, samples);
    av_frame_free(&frame);

    if (converted > 0) {
      const int total = converted * channels;
      double sumSq = 0.0;
      float framePeak = 0.0f;
      for (int i = 0; i < total; ++i) {
        float s = floatBuf[i];
        if (!isfinite(s)) continue;
        const float absS = fabsf(s);
        if (absS > framePeak) framePeak = absS;
        sumSq += static_cast<double>(s) * static_cast<double>(s);
      }
      if (framePeak > probe->maxPeak) {
        probe->maxPeak = framePeak;
      }
      const float frameRms =
          sqrtf(static_cast<float>(sumSq / static_cast<double>(total)));
      if (isfinite(frameRms) && frameRms >= DOLBY_PROBE_NOISE_GATE_RMS) {
        probe->sumWindowRmsSq +=
            static_cast<double>(frameRms) * static_cast<double>(frameRms);
        probe->activeWindows++;
        probe->channelCount = channels;
      }
    }
    av_free(floatBuf);
  }
}

LIBRARY_FUNC(jfloatArray, ffmpegProbeFinishAndRelease, jlong jProbe) {
  jfloat results[3] = {0.0f, 0.0f, 0.0f};
  DolbyProbeContext *probe = (DolbyProbeContext *)jProbe;
  if (probe) {
    if (probe->activeWindows > 0) {
      results[0] = sqrtf(static_cast<float>(
          probe->sumWindowRmsSq / static_cast<double>(probe->activeWindows)));
    }
    results[1] = probe->maxPeak;
    results[2] = static_cast<float>(probe->channelCount);
    if (probe->swrCtx) {
      swr_free(&probe->swrCtx);
    }
    if (probe->codecCtx) {
      avcodec_free_context(&probe->codecCtx);
    }
    delete probe;
  }
  jfloatArray out = env->NewFloatArray(3);
  if (out) {
    env->SetFloatArrayRegion(out, 0, 3, results);
  }
  return out;
}

AUDIO_DECODER_FUNC(void, ffmpegSetDolbyGain, jlong jContext, jfloat gain) {
  AVCodecContext *context = (AVCodecContext *)jContext;
  if (!context || !context->opaque) return;
  DecoderOpaqueState *opaqueState =
      static_cast<DecoderOpaqueState *>(context->opaque);
  opaqueState->targetDolbyGain.store(clampDolbyGain(gain),
                                     std::memory_order_relaxed);
}

AUDIO_DECODER_FUNC(jlong, ffmpegInitialize, jstring codecName,
                   jbyteArray extraData, jboolean outputFloat,
                   jint rawSampleRate, jint rawChannelCount) {
  const AVCodec *codec = getCodecByName(env, codecName);
  if (!codec) {
    LOGE("Codec not found.");
    return 0L;
  }
  return (jlong)createContext(env, codec, extraData, outputFloat, rawSampleRate,
                              rawChannelCount);
}

AUDIO_DECODER_FUNC(jint, ffmpegDecode, jlong context, jobject inputData,
                   jint inputSize, jobject decoderOutputBuffer,
                   jobject outputData, jint outputSize) {
  if (!context) {
    LOGE("Context must be non-NULL.");
    return -1;
  }
  if (!inputData || !decoderOutputBuffer || !outputData) {
    LOGE("Input and output buffers must be non-NULL.");
    return -1;
  }
  if (inputSize < 0) {
    LOGE("Invalid input buffer size: %d.", inputSize);
    return -1;
  }
  if (outputSize < 0) {
    LOGE("Invalid output buffer length: %d", outputSize);
    return -1;
  }
  uint8_t *inputBuffer = (uint8_t *)env->GetDirectBufferAddress(inputData);
  uint8_t *outputBuffer = (uint8_t *)env->GetDirectBufferAddress(outputData);
  AVPacket *packet = av_packet_alloc();
  if (!packet) {
    LOGE("Failed to allocate packet.");
    return -1;
  }
  packet->data = inputBuffer;
  packet->size = inputSize;
  const int ret =
      decodePacket((AVCodecContext *)context, packet, outputBuffer, outputSize,
                   GrowOutputBufferCallback{env, thiz, decoderOutputBuffer});
  av_packet_free(&packet);
  return ret;
}

uint8_t *GrowOutputBufferCallback::operator()(int requiredSize) const {
  jobject newOutputData = env->CallObjectMethod(
      thiz, growOutputBufferMethod, decoderOutputBuffer, requiredSize);
  if (env->ExceptionCheck()) {
    LOGE("growOutputBuffer() failed");
    env->ExceptionDescribe();
    return nullptr;
  }
  return static_cast<uint8_t *>(env->GetDirectBufferAddress(newOutputData));
}

AUDIO_DECODER_FUNC(jint, ffmpegGetChannelCount, jlong context) {
  if (!context) {
    LOGE("Context must be non-NULL.");
    return -1;
  }
  return ((AVCodecContext *)context)->ch_layout.nb_channels;
}

AUDIO_DECODER_FUNC(jint, ffmpegGetSampleRate, jlong context) {
  if (!context) {
    LOGE("Context must be non-NULL.");
    return -1;
  }
  return ((AVCodecContext *)context)->sample_rate;
}

AUDIO_DECODER_FUNC(jlong, ffmpegReset, jlong jContext, jbyteArray extraData) {
  AVCodecContext *context = (AVCodecContext *)jContext;
  if (!context) {
    LOGE("Tried to reset without a context.");
    return 0L;
  }

  AVCodecID codecId = context->codec_id;
  if (codecId == AV_CODEC_ID_TRUEHD) {
    // Release and recreate the context if the codec is TrueHD.
    // TODO: Figure out why flushing doesn't work for this codec.
    releaseContext(context);
    const AVCodec *codec = avcodec_find_decoder(codecId);
    if (!codec) {
      LOGE("Unexpected error finding codec %d.", codecId);
      return 0L;
    }
    jboolean outputFloat =
        (jboolean)(context->request_sample_fmt == OUTPUT_FORMAT_PCM_FLOAT);
    return (jlong)createContext(env, codec, extraData, outputFloat,
                                /* rawSampleRate= */ -1,
                                /* rawChannelCount= */ -1);
  }

  avcodec_flush_buffers(context);
  return (jlong)context;
}

AUDIO_DECODER_FUNC(void, ffmpegRelease, jlong context) {
  if (context) {
    releaseContext((AVCodecContext *)context);
  }
}

const AVCodec *getCodecByName(JNIEnv *env, jstring codecName) {
  if (!codecName) {
    return NULL;
  }
  const char *codecNameChars = env->GetStringUTFChars(codecName, NULL);
  const AVCodec *codec = avcodec_find_decoder_by_name(codecNameChars);
  env->ReleaseStringUTFChars(codecName, codecNameChars);
  return codec;
}

AVCodecContext *createContext(JNIEnv *env, const AVCodec *codec,
                              jbyteArray extraData, jboolean outputFloat,
                              jint rawSampleRate, jint rawChannelCount) {
  AVCodecContext *context = avcodec_alloc_context3(codec);
  if (!context) {
    LOGE("Failed to allocate context.");
    return NULL;
  }
  context->request_sample_fmt =
      outputFloat ? OUTPUT_FORMAT_PCM_FLOAT : OUTPUT_FORMAT_PCM_16BIT;
  if (extraData) {
    jsize size = env->GetArrayLength(extraData);
    context->extradata_size = size;
    context->extradata =
        (uint8_t *)av_malloc(size + AV_INPUT_BUFFER_PADDING_SIZE);
    if (!context->extradata) {
      LOGE("Failed to allocate extradata.");
      releaseContext(context);
      return NULL;
    }
    env->GetByteArrayRegion(extraData, 0, size, (jbyte *)context->extradata);
  }
  if (context->codec_id == AV_CODEC_ID_PCM_MULAW ||
      context->codec_id == AV_CODEC_ID_PCM_ALAW) {
    context->sample_rate = rawSampleRate;
    av_channel_layout_default(&context->ch_layout, rawChannelCount);
  }
  if (isDolbyCodec(context->codec_id) && context->priv_data) {
    // Disable Dolby DRC attenuation so quiet tracks retain full headroom.
    av_opt_set_double(context->priv_data, "drc_scale", 0.0, 0);
  }
  context->err_recognition = AV_EF_IGNORE_ERR;
  int result = avcodec_open2(context, codec, NULL);
  if (result < 0) {
    logError("avcodec_open2", result);
    releaseContext(context);
    return NULL;
  }
  context->opaque = new DecoderOpaqueState();
  return context;
}

int decodePacket(AVCodecContext *context, AVPacket *packet,
                 uint8_t *outputBuffer, int outputSize,
                 GrowOutputBufferCallback growBuffer) {
  int result = 0;
  // Queue input data.
  result = avcodec_send_packet(context, packet);
  if (result) {
    logError("avcodec_send_packet", result);
    return transformError(result);
  }

  // Dequeue output data until it runs out.
  int outSize = 0;
  while (true) {
    AVFrame *frame = av_frame_alloc();
    if (!frame) {
      LOGE("Failed to allocate output frame.");
      return AUDIO_DECODER_ERROR_INVALID_DATA;
    }
    result = avcodec_receive_frame(context, frame);
    if (result) {
      av_frame_free(&frame);
      if (result == AVERROR(EAGAIN)) {
        break;
      }
      logError("avcodec_receive_frame", result);
      return transformError(result);
    }

    // Resample output.
    AVSampleFormat sampleFormat = context->sample_fmt;
    int channelCount = context->ch_layout.nb_channels;
    int sampleRate = context->sample_rate;
    int sampleCount = frame->nb_samples;
    int dataSize = av_samples_get_buffer_size(NULL, channelCount, sampleCount,
                                              sampleFormat, 1);
    DecoderOpaqueState *opaqueState =
        static_cast<DecoderOpaqueState *>(context->opaque);
    if (!opaqueState) {
      opaqueState = new DecoderOpaqueState();
      context->opaque = opaqueState;
    }
    SwrContext *resampleContext = opaqueState->swrContext;
    if (!resampleContext) {
      result =
          swr_alloc_set_opts2(&resampleContext,             // ps
                              &context->ch_layout,          // out_ch_layout
                              context->request_sample_fmt,  // out_sample_fmt
                              sampleRate,                   // out_sample_rate
                              &context->ch_layout,          // in_ch_layout
                              sampleFormat,                 // in_sample_fmt
                              sampleRate,                   // in_sample_rate
                              0,                            // log_offset
                              NULL                          // log_ctx
          );
      if (result < 0) {
        logError("swr_alloc_set_opts2", result);
        av_frame_free(&frame);
        return transformError(result);
      }
      result = swr_init(resampleContext);
      if (result < 0) {
        logError("swr_init", result);
        av_frame_free(&frame);
        return transformError(result);
      }
      opaqueState->swrContext = resampleContext;
    }

    int outSampleSize = av_get_bytes_per_sample(context->request_sample_fmt);
    int outSamples = swr_get_out_samples(resampleContext, sampleCount);
    int bufferOutSize = outSampleSize * channelCount * outSamples;
    if (outSize + bufferOutSize > outputSize) {
      LOGD(
          "Output buffer size (%d) too small for output data (%d), "
          "reallocating buffer.",
          outputSize, outSize + bufferOutSize);
      outputSize = outSize + bufferOutSize;
      outputBuffer = growBuffer(outputSize);
      if (!outputBuffer) {
        LOGE("Failed to reallocate output buffer.");
        av_frame_free(&frame);
        return AUDIO_DECODER_ERROR_OTHER;
      }
    }
    result = swr_convert(resampleContext, &outputBuffer, bufferOutSize,
                         (const uint8_t **)frame->data, frame->nb_samples);
    av_frame_free(&frame);
    if (result < 0) {
      logError("swr_convert", result);
      return AUDIO_DECODER_ERROR_INVALID_DATA;
    }
    int available = swr_get_out_samples(resampleContext, 0);
    if (available != 0) {
      LOGE("Expected no samples remaining after resampling, but found %d.",
           available);
      return AUDIO_DECODER_ERROR_INVALID_DATA;
    }
    if (isDolbyCodec(context->codec_id) && result > 0) {
      applyConstantDolbyGain(outputBuffer, result, channelCount,
                             context->request_sample_fmt, *opaqueState);
    }
    outputBuffer += bufferOutSize;
    outSize += bufferOutSize;
  }
  return outSize;
}

int transformError(int errorNumber) {
  return errorNumber == AVERROR_INVALIDDATA ? AUDIO_DECODER_ERROR_INVALID_DATA
                                            : AUDIO_DECODER_ERROR_OTHER;
}

void logError(const char *functionName, int errorNumber) {
  char *buffer = (char *)malloc(ERROR_STRING_BUFFER_LENGTH * sizeof(char));
  av_strerror(errorNumber, buffer, ERROR_STRING_BUFFER_LENGTH);
  LOGE("Error in %s: %s", functionName, buffer);
  free(buffer);
}

void releaseContext(AVCodecContext *context) {
  if (!context) {
    return;
  }
  if (context->opaque) {
    DecoderOpaqueState *opaqueState =
        static_cast<DecoderOpaqueState *>(context->opaque);
    if (opaqueState->swrContext) {
      swr_free(&opaqueState->swrContext);
    }
    delete opaqueState;
    context->opaque = NULL;
  }
  avcodec_free_context(&context);
}
