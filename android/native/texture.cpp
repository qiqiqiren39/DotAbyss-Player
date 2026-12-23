#include <jni.h>
#include "astc.h"

extern "C" JNIEXPORT jintArray JNICALL Java_org_dotabyss_player_Media_astc(
        JNIEnv* env, jclass, jbyteArray bytes, jint w, jint h, jint block) {
    if (w <= 0 || h <= 0 || w > 4096 || h > 4096 || block < 4 || block > 12) return nullptr;
    int size = ((w+block-1)/block)*((h+block-1)/block)*16;
    if (env->GetArrayLength(bytes) != size) return nullptr;
    auto result = env->NewIntArray(w*h);
    if (!result) return nullptr;
    auto src = env->GetByteArrayElements(bytes, nullptr);
    if (!src) return nullptr;
    auto out = env->GetIntArrayElements(result, nullptr);
    if (out) {
        decode_astc(reinterpret_cast<uint8_t*>(src), w, h, block, block, reinterpret_cast<uint32_t*>(out));
        env->ReleaseIntArrayElements(result, out, 0);
    }
    env->ReleaseByteArrayElements(bytes, src, JNI_ABORT);
    return result;
}

#include "unitycrunch.h"
#include "etc.h"

extern "C" JNIEXPORT jintArray JNICALL Java_org_dotabyss_player_Media_crunched(
        JNIEnv* env, jclass, jbyteArray bytes, jint w, jint h, jboolean alpha) {
    const int size = env->GetArrayLength(bytes);
    if (size < 64 || w <= 0 || h <= 0 || w > 4096 || h > 4096) return nullptr;
    auto raw = env->GetByteArrayElements(bytes, nullptr);
    if (!raw) return nullptr;
    auto src = reinterpret_cast<uint8_t*>(raw);
    void* data = nullptr;
    uint32_t length = 0;
    bool ok = (src[12]*256+src[13] == w && src[14]*256+src[15] == h && src[17] == 1)
        && unity_crunch_unpack_level(src, size, 0, &data, &length);
    env->ReleaseByteArrayElements(bytes, raw, JNI_ABORT);
    auto blocks = static_cast<uint8_t*>(data);
    jintArray result = nullptr;
    if (ok && length == ((w+3)/4)*((h+3)/4)*(alpha ? 16 : 8)) {
        result = env->NewIntArray(w*h);
        auto out = result ? env->GetIntArrayElements(result, nullptr) : nullptr;
        if (out) {
            (alpha ? decode_etc2a8 : decode_etc1)(blocks, w, h, reinterpret_cast<uint32_t*>(out));
            env->ReleaseIntArrayElements(result, out, 0);
        }
    }
    delete[] blocks;
    return result;
}
