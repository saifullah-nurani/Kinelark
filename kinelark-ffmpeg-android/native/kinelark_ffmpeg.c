// The functions behind the Kotlin object Native.

#include "gl_renderer.h"

#include <android/native_window_jni.h>
#include <jni.h>
#include <libavcodec/avcodec.h>
#include <libavutil/channel_layout.h>
#include <libavutil/opt.h>
#include <libswresample/swresample.h>
#include <stdbool.h>
#include <string.h>

#define JNI(type, name) JNIEXPORT type JNICALL Java_io_github_saifullah_nurani_kinelark_ffmpeg_Native_##name

// The same numbers are in FfmpegLibrary.kt.
enum { OK = 0, AGAIN = -1, END = -2, BAD_DATA = -3, FAILED = -4 };

typedef struct {
    AVCodecContext *codec;
    AVPacket *packet;
    AVFrame *frame;
    // The sound of the last packet
    uint8_t *sound;
    unsigned int sound_capacity;
    int sound_size;
    // The resampler, and the kind of sound it was made for
    SwrContext *resampler;
    AVChannelLayout from_layout;
    int from_rate, from_format;
    // What it makes. That stays the same, because the player only asks once.
    int channels, sample_rate;
    // What the file says about the colors
    enum AVColorSpace color_space;
    enum AVColorTransferCharacteristic color_transfer;
    enum AVColorRange color_range;
} Decoder;

static int result_of(int error) {
    if (error >= 0) return OK;
    if (error == AVERROR(EAGAIN)) return AGAIN;
    if (error == AVERROR_EOF) return END;
    // Damaged data is common in downloads. The next key frame repairs the picture.
    return error == AVERROR(ENOMEM) ? FAILED : BAD_DATA;
}

/** The order in which AudioTrack takes the channels. FFmpeg has other defaults for 3, 4 and 7 of them. */
static AVChannelLayout android_layout(int channels) {
    AVChannelLayout layout;
    switch (channels) {
        case 3: return (AVChannelLayout) AV_CHANNEL_LAYOUT_SURROUND;
        case 4: return (AVChannelLayout) AV_CHANNEL_LAYOUT_QUAD;
        case 7: return (AVChannelLayout) AV_CHANNEL_LAYOUT_6POINT1_BACK;
        default: av_channel_layout_default(&layout, channels); return layout;
    }
}

static void close_decoder(Decoder *d) {
    if (!d) return;
    av_freep(&d->sound);
    av_channel_layout_uninit(&d->from_layout);
    swr_free(&d->resampler);
    av_frame_free(&d->frame);
    av_packet_free(&d->packet);
    avcodec_free_context(&d->codec);
    av_free(d);
}

JNI(jstring, version)(JNIEnv *env, jobject self) {
    (void) self;
    return (*env)->NewStringUTF(env, av_version_info());
}

JNI(jboolean, hasDecoder)(JNIEnv *env, jobject self, jstring name) {
    (void) self;
    const char *text = (*env)->GetStringUTFChars(env, name, NULL);
    if (!text) return JNI_FALSE;
    const bool found = avcodec_find_decoder_by_name(text) != NULL;
    (*env)->ReleaseStringUTFChars(env, name, text);
    return found;
}

JNI(jlong, open)(JNIEnv *env, jobject self, jstring name, jbyteArray extra, jint threads, jint channels, jint sample_rate) {
    (void) self;
    const char *text = (*env)->GetStringUTFChars(env, name, NULL);
    if (!text) return 0;
    const AVCodec *codec = avcodec_find_decoder_by_name(text);
    (*env)->ReleaseStringUTFChars(env, name, text);
    Decoder *d = av_mallocz(sizeof *d);
    if (!codec || !d) {
        av_free(d);
        return 0;
    }
    d->color_space = AVCOL_SPC_UNSPECIFIED;
    d->color_transfer = AVCOL_TRC_UNSPECIFIED;
    d->color_range = AVCOL_RANGE_UNSPECIFIED;
    d->codec = avcodec_alloc_context3(codec);
    d->packet = av_packet_alloc();
    d->frame = av_frame_alloc();
    if (!d->codec || !d->packet || !d->frame) goto fail;
    if (extra) {
        const jsize size = (*env)->GetArrayLength(env, extra);
        d->codec->extradata = av_mallocz(size + AV_INPUT_BUFFER_PADDING_SIZE);
        if (!d->codec->extradata) goto fail;
        d->codec->extradata_size = size;
        (*env)->GetByteArrayRegion(env, extra, 0, size, (jbyte *) d->codec->extradata);
    }
    d->codec->pkt_timebase = (AVRational) {1, 1000000};
    d->codec->thread_count = threads;
    if (codec->type == AVMEDIA_TYPE_AUDIO) {
        if (channels > 0) av_channel_layout_default(&d->codec->ch_layout, channels);
        if (sample_rate > 0) d->codec->sample_rate = sample_rate;
        d->codec->request_sample_fmt = AV_SAMPLE_FMT_S16;
    }
    if (avcodec_open2(d->codec, codec, NULL) < 0) goto fail;
    return (jlong) d;
fail:
    close_decoder(d);
    return 0;
}

/** Sets the colors for videos that do not name them. The numbers are those of C.ColorSpace, C.ColorTransfer and C.ColorRange. */
JNI(void, setColors)(JNIEnv *env, jobject self, jlong handle, jint space, jint transfer, jint range) {
    (void) env, (void) self;
    Decoder *d = (Decoder *) handle;
    d->color_space = space == 1 ? AVCOL_SPC_BT709 : space == 2 ? AVCOL_SPC_SMPTE170M : space == 6 ? AVCOL_SPC_BT2020_NCL : AVCOL_SPC_UNSPECIFIED;
    d->color_transfer = transfer == 6 ? AVCOL_TRC_SMPTE2084 : transfer == 7 ? AVCOL_TRC_ARIB_STD_B67 : AVCOL_TRC_UNSPECIFIED;
    d->color_range = range == 1 ? AVCOL_RANGE_JPEG : range == 2 ? AVCOL_RANGE_MPEG : AVCOL_RANGE_UNSPECIFIED;
}

/** Without data it tells the decoder that nothing follows. */
JNI(jint, send)(JNIEnv *env, jobject self, jlong handle, jobject data, jint size, jlong time_us) {
    (void) self;
    Decoder *d = (Decoder *) handle;
    if (!data) return result_of(avcodec_send_packet(d->codec, NULL));
    const uint8_t *bytes = (*env)->GetDirectBufferAddress(env, data);
    if (!bytes) return FAILED;
    // FFmpeg reads a little beyond the end, so the data needs a copy with room behind it.
    int error = av_new_packet(d->packet, size);
    if (error < 0) return FAILED;
    memcpy(d->packet->data, bytes, size);
    d->packet->pts = time_us;
    error = avcodec_send_packet(d->codec, d->packet);
    av_packet_unref(d->packet);
    return result_of(error);
}

/**
 * Puts the frame, its time, width and height into [out]. Then come the width that the video itself asks for when its
 * pixels are not square, and 1 for a B-frame, which is shown before others that were decoded first.
 */
JNI(jint, receiveFrame)(JNIEnv *env, jobject self, jlong handle, jlongArray out) {
    (void) self;
    Decoder *d = (Decoder *) handle;
    const int error = avcodec_receive_frame(d->codec, d->frame);
    if (error < 0) return result_of(error);
    if (!gl_renderer_supports(d->frame->format)) {
        av_frame_unref(d->frame);
        return FAILED;
    }
    AVFrame *frame = av_frame_alloc();
    if (!frame) return FAILED;
    av_frame_move_ref(frame, d->frame);
    if (frame->colorspace == AVCOL_SPC_UNSPECIFIED) frame->colorspace = d->color_space;
    if (frame->color_trc == AVCOL_TRC_UNSPECIFIED) frame->color_trc = d->color_transfer;
    if (frame->color_range == AVCOL_RANGE_UNSPECIFIED) frame->color_range = d->color_range;
    const AVRational shape = frame->sample_aspect_ratio;
    const bool has_shape = shape.num > 0 && shape.den > 0;
    const jlong values[6] = {
        (jlong) frame, frame->pts != AV_NOPTS_VALUE ? frame->pts : frame->best_effort_timestamp, frame->width, frame->height,
        has_shape ? av_rescale(frame->width, shape.num, shape.den) : frame->width, frame->pict_type == AV_PICTURE_TYPE_B,
    };
    (*env)->SetLongArrayRegion(env, out, 0, 6, values);
    return OK;
}

JNI(void, freeFrame)(JNIEnv *env, jobject self, jlong handle) {
    (void) env, (void) self;
    AVFrame *frame = (AVFrame *) handle;
    av_frame_free(&frame);
}

/** Makes a resampler for the sound of [f]. The first one also decides how everything after it sounds. */
static bool create_resampler(Decoder *d, const AVFrame *f) {
    if (!d->channels) {
        d->channels = f->ch_layout.nb_channels;
        d->sample_rate = f->sample_rate;
    }
    d->from_rate = f->sample_rate;
    d->from_format = f->format;
    if (av_channel_layout_copy(&d->from_layout, &f->ch_layout) < 0) return false;
    const AVChannelLayout to = android_layout(d->channels), usual = android_layout(f->ch_layout.nb_channels);
    const AVChannelLayout *from = f->ch_layout.order == AV_CHANNEL_ORDER_UNSPEC ? &usual : &f->ch_layout;
    swr_free(&d->resampler);
    return swr_alloc_set_opts2(&d->resampler, &to, AV_SAMPLE_FMT_S16, d->sample_rate, from, f->format, f->sample_rate, 0, NULL) >= 0 &&
           swr_init(d->resampler) >= 0;
}

/** Fills [d->sound] with 16-bit PCM. */
static bool convert_sound(Decoder *d, const AVFrame *f) {
    // Films often start with a logo in stereo, and advertisements on television change the channels, too.
    const bool is_same = d->resampler && d->from_rate == f->sample_rate && d->from_format == f->format &&
                         av_channel_layout_compare(&d->from_layout, &f->ch_layout) == 0;
    if (!is_same && !create_resampler(d, f)) {
        swr_free(&d->resampler);
        return false;
    }
    const int capacity = swr_get_out_samples(d->resampler, f->nb_samples);
    if (capacity <= 0) return false;
    av_fast_malloc(&d->sound, &d->sound_capacity, (size_t) capacity * d->channels * 2);
    if (!d->sound) return false;
    const int samples = swr_convert(d->resampler, &d->sound, capacity, (const uint8_t **) f->extended_data, f->nb_samples);
    d->sound_size = samples * d->channels * 2;
    return samples >= 0;
}

/** Decodes the next piece of sound. Returns its size in bytes, which can be 0, or an error. */
JNI(jint, receiveSound)(JNIEnv *env, jobject self, jlong handle) {
    (void) env, (void) self;
    Decoder *d = (Decoder *) handle;
    const int error = avcodec_receive_frame(d->codec, d->frame);
    if (error < 0) return result_of(error);
    const bool is_ok = convert_sound(d, d->frame);
    av_frame_unref(d->frame);
    return is_ok ? d->sound_size : FAILED;
}

/** Copies what receiveSound decoded. The buffer must have room for it behind [offset]. */
JNI(jboolean, copySound)(JNIEnv *env, jobject self, jlong handle, jobject out, jint offset) {
    (void) self;
    const Decoder *d = (const Decoder *) handle;
    uint8_t *target = (*env)->GetDirectBufferAddress(env, out);
    if (!target || (*env)->GetDirectBufferCapacity(env, out) < (jlong) offset + d->sound_size) return JNI_FALSE;
    memcpy(target + offset, d->sound, d->sound_size);
    return JNI_TRUE;
}

JNI(jint, channels)(JNIEnv *env, jobject self, jlong handle) {
    (void) env, (void) self;
    return ((Decoder *) handle)->channels;
}

JNI(jint, sampleRate)(JNIEnv *env, jobject self, jlong handle) {
    (void) env, (void) self;
    return ((Decoder *) handle)->sample_rate;
}

JNI(void, flush)(JNIEnv *env, jobject self, jlong handle) {
    (void) env, (void) self;
    avcodec_flush_buffers(((Decoder *) handle)->codec);
}

JNI(void, close)(JNIEnv *env, jobject self, jlong handle) {
    (void) env, (void) self;
    close_decoder((Decoder *) handle);
}

JNI(jlong, createOutput)(JNIEnv *env, jobject self, jobject surface) {
    (void) self;
    ANativeWindow *window = ANativeWindow_fromSurface(env, surface);
    if (!window) return 0;
    GlRenderer *renderer = gl_renderer_create(window);
    ANativeWindow_release(window);
    return (jlong) renderer;
}

JNI(jboolean, draw)(JNIEnv *env, jobject self, jlong output, jlong frame, jint quarters) {
    (void) env, (void) self;
    return gl_renderer_draw((GlRenderer *) output, (const AVFrame *) frame, quarters);
}

JNI(void, destroyOutput)(JNIEnv *env, jobject self, jlong output) {
    (void) env, (void) self;
    gl_renderer_destroy((GlRenderer *) output);
}
