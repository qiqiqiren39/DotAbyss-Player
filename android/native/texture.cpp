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
