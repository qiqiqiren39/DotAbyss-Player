#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include "libvgmstream.h"
#include "libvgmstream_streamfile.h"

static libvgmstream_t* open_track(JNIEnv* env, jstring path, int index, bool repeat) {
    const char* p = (*env)->GetStringUTFChars(env, path, NULL);
    if (!p) return NULL;
    libstreamfile_t* sf = libstreamfile_open_from_stdio(p);
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (!sf) return NULL;
    libvgmstream_config_t config = {0};
    config.ignore_loop = !repeat;
    config.allow_play_forever = repeat;
    config.play_forever = repeat;
    config.force_loop = repeat;
    config.force_sfmt = LIBVGMSTREAM_SFMT_PCM16;
    libvgmstream_t* v = libvgmstream_create(sf, index, &config);
    libstreamfile_close(sf);
    return v;
}

JNIEXPORT jobjectArray JNICALL Java_org_dotabyss_player_Media_names(JNIEnv* env, jclass cls, jstring path) {
    jobjectArray result = NULL;
    int count = 1;
    for (int i = 1; i <= count; ++i) {
        libvgmstream_t* v = open_track(env, path, i, false);
        if (!v) return NULL;
        if (i == 1) {
            count = v->format->subsong_count;
            if (count < 1 || count > 1000) { libvgmstream_free(v); return NULL; }
            result = (*env)->NewObjectArray(env, count, (*env)->FindClass(env, "java/lang/String"), NULL);
        }
        char name[257] = {0};
        for (int k = 0; k < 256 && v->format->stream_name[k]; k++) {
            unsigned char c = v->format->stream_name[k];
            name[k] = c < 128 ? c : ' ';
        }
        libvgmstream_free(v);
        jstring text = (*env)->NewStringUTF(env, name);
        if (!text || !result) return NULL;
        (*env)->SetObjectArrayElement(env, result, i-1, text);
        (*env)->DeleteLocalRef(env, text);
    }
    return result;
}

// Return sample rate, channel count and interleaved signed PCM in native little endian.
JNIEXPORT jbyteArray JNICALL Java_org_dotabyss_player_Media_pcm(JNIEnv* env, jclass cls, jstring path, jint index) {
    libvgmstream_t* v = open_track(env, path, index, false);
    if (!v) return NULL;
    jbyteArray result = NULL;
    int channels = v->format->channels;
    int64_t samples = v->format->play_samples;
    if (channels >= 1 && channels <= 2 && samples > 0 && samples <= (12<<20)/channels) {
        int size = (int)samples * channels * 2;
        int* data = malloc(size + 8);
        if (data && libvgmstream_fill(v, data+2, (int)samples) >= 0 && v->decoder->buf_bytes == size) {
            data[0] = v->format->sample_rate;
            data[1] = channels;
            result = (*env)->NewByteArray(env, size + 8);
            if (result) (*env)->SetByteArrayRegion(env, result, 0, size + 8, (jbyte*)data);
        }
        free(data);
    }
    libvgmstream_free(v);
    return result;
}

// Stream handles stay on one playback worker from open through release.
JNIEXPORT jlong JNICALL Java_org_dotabyss_player_Soundtrack_open(JNIEnv* env, jclass cls, jstring path, jintArray format, jboolean repeat) {
    libvgmstream_t* v = open_track(env, path, 1, repeat);
    if (!v) return 0;
    jint info[] = {v->format->sample_rate, v->format->channels};
    if (info[1] < 1 || info[1] > 2 || (*env)->GetArrayLength(env, format) < 2) {
        libvgmstream_free(v);
        return 0;
    }
    (*env)->SetIntArrayRegion(env, format, 0, 2, info);
    return (jlong)(intptr_t)v;
}

JNIEXPORT jint JNICALL Java_org_dotabyss_player_Soundtrack_read(JNIEnv* env, jclass cls, jlong handle, jbyteArray chunk) {
    libvgmstream_t* v = (libvgmstream_t*)(intptr_t)handle;
    if (!v || v->decoder->done) return 0;
    int size = (*env)->GetArrayLength(env, chunk);
    jbyte* data = (*env)->GetByteArrayElements(env, chunk, NULL);
    if (!data) return 0;
    int rc = libvgmstream_fill(v, data, size / (2 * v->format->channels));
    (*env)->ReleaseByteArrayElements(env, chunk, data, 0);
    return rc < 0 ? 0 : v->decoder->buf_bytes;
}

JNIEXPORT void JNICALL Java_org_dotabyss_player_Soundtrack_release(JNIEnv* env, jclass cls, jlong handle) {
    libvgmstream_free((libvgmstream_t*)(intptr_t)handle);
}
