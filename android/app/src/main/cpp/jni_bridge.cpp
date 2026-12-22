#include <jni.h>
#include "audio_engine.h"

/**
 * JNI 桥接层。
 *
 * 遵循方案 B 架构：
 * - Kotlin 预计算事件，经 submitEvent 提交
 * - C++ 回调消费事件、FluidSynth 合成、推进帧计数
 * - Kotlin 读 framesRendered 获取时钟
 *
 * FluidSynth SF2 加载/卸载在渲染线程外完成（UI 线程）。
 * 加载后，渲染线程自动使用 FluidSynth 合成。
 */

static AudioEngine* gEngine = nullptr;

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeStart(JNIEnv*, jobject) {
    if (!gEngine) {
        gEngine = new AudioEngine();
    }
    return gEngine->start() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeStop(JNIEnv*, jobject) {
    if (gEngine) {
        gEngine->stop();
    }
}

JNIEXPORT jlong JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeFramesRendered(JNIEnv*, jobject) {
    return gEngine ? gEngine->framesRendered() : 0;
}

JNIEXPORT jint JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeGetSampleRate(JNIEnv*, jobject) {
    return gEngine ? gEngine->sampleRate() : 0;
}

JNIEXPORT jint JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeGetFramesPerCallback(JNIEnv*, jobject) {
    return gEngine ? gEngine->framesPerCallback() : 0;
}

JNIEXPORT jboolean JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeIsRunning(JNIEnv*, jobject) {
    return (gEngine && gEngine->isRunning()) ? JNI_TRUE : JNI_FALSE;
}

/**
 * 提交事件。参数按 AudioEventData 结构编码：
 * type(0=NoteOn,1=NoteOff,2=Click,3=AllNotesOff), midi, velocity, frameOffset
 */
JNIEXPORT jboolean JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeSubmitEvent(
    JNIEnv*, jobject,
    jint type, jint midi, jint velocity, jint frameOffset) {
    if (!gEngine) return JNI_FALSE;
    AudioEventData event{};
    event.type = static_cast<uint8_t>(type);
    event.midi = static_cast<uint8_t>(midi);
    event.velocity = static_cast<uint8_t>(velocity);
    event.frameOffset = frameOffset;
    return gEngine->submitEvent(event) ? JNI_TRUE : JNI_FALSE;
}

/**
 * 批量提交事件。通过 DirectByteBuffer 传递，每个事件 8 字节。
 */
JNIEXPORT jint JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeSubmitEvents(
    JNIEnv* env, jobject,
    jobject byteBuffer, jint count) {
    if (!gEngine || !byteBuffer || count < 0) return 0;

    auto* data = static_cast<uint8_t*>(env->GetDirectBufferAddress(byteBuffer));
    if (!data || static_cast<int64_t>(count) * 8 > env->GetDirectBufferCapacity(byteBuffer)) return 0;

    int submitted = 0;
    for (int i = 0; i < count; i++) {
        AudioEventData event{};
        event.type = data[0];
        event.midi = data[1];
        event.velocity = data[2];
        event.reserved = 0;
        event.frameOffset = static_cast<int32_t>(
            static_cast<uint32_t>(data[4]) | (static_cast<uint32_t>(data[5]) << 8) |
            (static_cast<uint32_t>(data[6]) << 16) | (static_cast<uint32_t>(data[7]) << 24));
        if (!gEngine->submitEvent(event)) break;
        submitted++;
        data += 8;
    }
    return submitted;
}

JNIEXPORT jint JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeSubmitEventsAt(
    JNIEnv* env, jobject, jobject byteBuffer, jint count, jlong startFrame) {
    if (!gEngine || !byteBuffer || count < 0) return 0;
    auto* data = static_cast<uint8_t*>(env->GetDirectBufferAddress(byteBuffer));
    const auto capacity = env->GetDirectBufferCapacity(byteBuffer);
    if (!data || static_cast<int64_t>(count) * 8 > capacity) return 0;
    int submitted = 0;
    for (int i = 0; i < count; ++i, data += 8) {
        AudioEventData event{};
        event.type = data[0]; event.midi = data[1]; event.velocity = data[2];
        const uint32_t offset = static_cast<uint32_t>(data[4]) | (static_cast<uint32_t>(data[5]) << 8) |
            (static_cast<uint32_t>(data[6]) << 16) | (static_cast<uint32_t>(data[7]) << 24);
        if (!gEngine->submitEventAt(event, startFrame + offset)) break;
        ++submitted;
    }
    return submitted;
}

/**
 * 加载 SoundFont 文件。
 * 必须在引擎 start() 前或 stop() 后调用。
 * @return font ID (>=0) on success, -1 on failure.
 */
JNIEXPORT jint JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeLoadSoundFont(
    JNIEnv* env, jobject,
    jstring path) {
    if (!gEngine) {
        gEngine = new AudioEngine();
    }
    const char* pathStr = env->GetStringUTFChars(path, nullptr);
    if (!pathStr) return -1;
    int result = gEngine->loadSoundFont(pathStr);
    env->ReleaseStringUTFChars(path, pathStr);
    return result;
}

/** 卸载所有 SoundFont。 */
JNIEXPORT void JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeUnloadSoundFonts(JNIEnv*, jobject) {
    if (gEngine) {
        gEngine->unloadSoundFonts();
    }
}

/** FluidSynth 当前活跃音符数。 */
JNIEXPORT jint JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeActiveVoiceCount(JNIEnv*, jobject) {
    return gEngine ? gEngine->activeVoiceCount() : 0;
}

/** 设置合成器模式: 0=FluidSynth(SF2), 1=ModalSynth(SYNTH) */
JNIEXPORT void JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeSetSynthMode(
    JNIEnv*, jobject, jint mode) {
    if (!gEngine) gEngine = new AudioEngine();
    gEngine->setSynthMode(mode);
}

/** 获取当前合成器模式 */
JNIEXPORT jint JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeGetSynthMode(JNIEnv*, jobject) {
    return gEngine ? gEngine->synthMode() : 0;
}

JNIEXPORT void JNICALL
Java_com_gang_piano_data_audio_NativeAudioEngine_nativeDestroy(JNIEnv*, jobject) {
    if (gEngine) {
        gEngine->stop();
        delete gEngine;
        gEngine = nullptr;
    }
}

} // extern "C"
