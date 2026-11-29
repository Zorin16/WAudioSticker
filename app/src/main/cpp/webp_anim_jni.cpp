#include <jni.h>
#include <cstdint>
#include <vector>
#include "webp/encode.h"
#include "webp/mux.h"

extern "C" JNIEXPORT jbyteArray JNICALL
Java_com_stiksound_studio_engine_SimpleStickerNativeEncoder_nativeEncodeRgbaFrames(
    JNIEnv* env,
    jobject /* thiz */,
    jint width,
    jint height,
    jobjectArray frameBytesArray,
    jintArray durationsMsArray,
    jint quality
) {
    if (width <= 0 || height <= 0 || frameBytesArray == nullptr || durationsMsArray == nullptr) {
        return nullptr;
    }

    const jsize frameCount = env->GetArrayLength(frameBytesArray);
    if (frameCount <= 0 || env->GetArrayLength(durationsMsArray) != frameCount) {
        return nullptr;
    }

    jint* durations = env->GetIntArrayElements(durationsMsArray, nullptr);
    if (durations == nullptr) {
        return nullptr;
    }

    WebPAnimEncoderOptions encOptions;
    if (!WebPAnimEncoderOptionsInit(&encOptions)) {
        env->ReleaseIntArrayElements(durationsMsArray, durations, JNI_ABORT);
        return nullptr;
    }
    encOptions.anim_params.loop_count = 0;
    encOptions.allow_mixed = 0;
    encOptions.minimize_size = 0;

    WebPAnimEncoder* encoder = WebPAnimEncoderNew(width, height, &encOptions);
    if (encoder == nullptr) {
        env->ReleaseIntArrayElements(durationsMsArray, durations, JNI_ABORT);
        return nullptr;
    }

    WebPConfig config;
    if (!WebPConfigInit(&config)) {
        WebPAnimEncoderDelete(encoder);
        env->ReleaseIntArrayElements(durationsMsArray, durations, JNI_ABORT);
        return nullptr;
    }
    config.lossless = 0;
    config.quality = static_cast<float>(quality);
    config.method = 2;
    config.alpha_quality = quality < 50 ? 60 : 85;
    config.thread_level = 1;

    const int expectedBytes = width * height * 4;
    int timestampMs = 0;
    bool ok = true;

    for (jsize i = 0; i < frameCount; ++i) {
        auto frameArray = static_cast<jbyteArray>(env->GetObjectArrayElement(frameBytesArray, i));
        if (frameArray == nullptr || env->GetArrayLength(frameArray) < expectedBytes) {
            if (frameArray != nullptr) env->DeleteLocalRef(frameArray);
            ok = false;
            break;
        }

        jbyte* rgba = env->GetByteArrayElements(frameArray, nullptr);
        if (rgba == nullptr) {
            env->DeleteLocalRef(frameArray);
            ok = false;
            break;
        }

        WebPPicture pic;
        if (!WebPPictureInit(&pic)) {
            env->ReleaseByteArrayElements(frameArray, rgba, JNI_ABORT);
            env->DeleteLocalRef(frameArray);
            ok = false;
            break;
        }
        pic.width = width;
        pic.height = height;
        pic.use_argb = 1;

        const int imported = WebPPictureImportRGBA(
            &pic,
            reinterpret_cast<const uint8_t*>(rgba),
            width * 4
        );
        env->ReleaseByteArrayElements(frameArray, rgba, JNI_ABORT);
        env->DeleteLocalRef(frameArray);

        if (!imported || !WebPAnimEncoderAdd(encoder, &pic, timestampMs, &config)) {
            WebPPictureFree(&pic);
            ok = false;
            break;
        }
        WebPPictureFree(&pic);

        const int duration = durations[i] < 8 ? 8 : durations[i];
        timestampMs += duration;
    }

    env->ReleaseIntArrayElements(durationsMsArray, durations, JNI_ABORT);

    if (ok && !WebPAnimEncoderAdd(encoder, nullptr, timestampMs, nullptr)) {
        ok = false;
    }

    WebPData webpData;
    WebPDataInit(&webpData);
    if (ok && !WebPAnimEncoderAssemble(encoder, &webpData)) {
        ok = false;
    }
    WebPAnimEncoderDelete(encoder);

    if (!ok || webpData.bytes == nullptr || webpData.size == 0) {
        WebPDataClear(&webpData);
        return nullptr;
    }

    jbyteArray output = env->NewByteArray(static_cast<jsize>(webpData.size));
    if (output != nullptr) {
        env->SetByteArrayRegion(
            output,
            0,
            static_cast<jsize>(webpData.size),
            reinterpret_cast<const jbyte*>(webpData.bytes)
        );
    }
    WebPDataClear(&webpData);
    return output;
}
