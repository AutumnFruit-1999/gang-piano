#define TSF_IMPLEMENTATION
#include "tsf.h"

#include <jni.h>
#include <android/log.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#define TAG "SoundFontSynth"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

static tsf* g_tsf = NULL;
static pthread_mutex_t g_mutex = PTHREAD_MUTEX_INITIALIZER;
static int g_piano_preset = 0;

/* ---------- load / close ---------- */

JNIEXPORT jboolean JNICALL
Java_com_gang_piano_ui_playback_SoundFontSynth_nativeLoadFile(
        JNIEnv* env, jobject thiz, jstring path, jint sampleRate) {
    pthread_mutex_lock(&g_mutex);
    if (g_tsf) { tsf_close(g_tsf); g_tsf = NULL; }

    const char* cpath = (*env)->GetStringUTFChars(env, path, NULL);
    LOGI("Loading SF2: %s", cpath);
    g_tsf = tsf_load_filename(cpath);
    (*env)->ReleaseStringUTFChars(env, path, cpath);

    if (!g_tsf) {
        LOGE("Failed to load SF2 file");
        pthread_mutex_unlock(&g_mutex);
        return JNI_FALSE;
    }

    tsf_set_output(g_tsf, TSF_STEREO_INTERLEAVED, sampleRate, 0.0f);
    tsf_set_max_voices(g_tsf, 64);

    /* Find Grand Piano preset (bank 0, program 0) */
    g_piano_preset = tsf_get_presetindex(g_tsf, 0, 0);
    if (g_piano_preset < 0) g_piano_preset = 0;

    int count = tsf_get_presetcount(g_tsf);
    LOGI("SF2 loaded: %d presets, piano preset index=%d, sampleRate=%d",
         count, g_piano_preset, sampleRate);

    for (int i = 0; i < count && i < 10; i++) {
        LOGI("  preset[%d] = %s", i, tsf_get_presetname(g_tsf, i));
    }

    pthread_mutex_unlock(&g_mutex);
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_gang_piano_ui_playback_SoundFontSynth_nativeLoadMemory(
        JNIEnv* env, jobject thiz, jbyteArray data, jint sampleRate) {
    pthread_mutex_lock(&g_mutex);
    if (g_tsf) { tsf_close(g_tsf); g_tsf = NULL; }

    jsize len = (*env)->GetArrayLength(env, data);
    jbyte* buf = (*env)->GetByteArrayElements(env, data, NULL);

    LOGI("Loading SF2 from memory: %d bytes", len);
    g_tsf = tsf_load_memory(buf, len);
    (*env)->ReleaseByteArrayElements(env, data, buf, JNI_ABORT);

    if (!g_tsf) {
        LOGE("Failed to load SF2 from memory");
        pthread_mutex_unlock(&g_mutex);
        return JNI_FALSE;
    }

    tsf_set_output(g_tsf, TSF_STEREO_INTERLEAVED, sampleRate, 0.0f);
    tsf_set_max_voices(g_tsf, 64);

    g_piano_preset = tsf_get_presetindex(g_tsf, 0, 0);
    if (g_piano_preset < 0) g_piano_preset = 0;

    LOGI("SF2 loaded from memory: %d presets, piano=%d", tsf_get_presetcount(g_tsf), g_piano_preset);
    pthread_mutex_unlock(&g_mutex);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_gang_piano_ui_playback_SoundFontSynth_nativeClose(
        JNIEnv* env, jobject thiz) {
    pthread_mutex_lock(&g_mutex);
    if (g_tsf) {
        tsf_close(g_tsf);
        g_tsf = NULL;
        LOGI("SF2 closed");
    }
    pthread_mutex_unlock(&g_mutex);
}

/* ---------- note on / off ---------- */

JNIEXPORT void JNICALL
Java_com_gang_piano_ui_playback_SoundFontSynth_nativeNoteOn(
        JNIEnv* env, jobject thiz, jint key, jfloat velocity) {
    pthread_mutex_lock(&g_mutex);
    if (g_tsf) {
        tsf_note_on(g_tsf, g_piano_preset, key, velocity);
    }
    pthread_mutex_unlock(&g_mutex);
}

JNIEXPORT void JNICALL
Java_com_gang_piano_ui_playback_SoundFontSynth_nativeNoteOff(
        JNIEnv* env, jobject thiz, jint key) {
    pthread_mutex_lock(&g_mutex);
    if (g_tsf) {
        tsf_note_off(g_tsf, g_piano_preset, key);
    }
    pthread_mutex_unlock(&g_mutex);
}

JNIEXPORT void JNICALL
Java_com_gang_piano_ui_playback_SoundFontSynth_nativeAllNotesOff(
        JNIEnv* env, jobject thiz) {
    pthread_mutex_lock(&g_mutex);
    if (g_tsf) {
        tsf_note_off_all(g_tsf);
    }
    pthread_mutex_unlock(&g_mutex);
}

/* ---------- render ---------- */

JNIEXPORT void JNICALL
Java_com_gang_piano_ui_playback_SoundFontSynth_nativeRender(
        JNIEnv* env, jobject thiz, jshortArray buffer, jint frames) {
    pthread_mutex_lock(&g_mutex);
    if (!g_tsf) {
        pthread_mutex_unlock(&g_mutex);
        return;
    }

    jshort* buf = (*env)->GetShortArrayElements(env, buffer, NULL);
    memset(buf, 0, frames * 2 * sizeof(short));
    tsf_render_short(g_tsf, buf, frames, 0);
    (*env)->ReleaseShortArrayElements(env, buffer, buf, 0);
    pthread_mutex_unlock(&g_mutex);
}

JNIEXPORT jint JNICALL
Java_com_gang_piano_ui_playback_SoundFontSynth_nativeActiveVoices(
        JNIEnv* env, jobject thiz) {
    int count = 0;
    pthread_mutex_lock(&g_mutex);
    if (g_tsf) count = tsf_active_voice_count(g_tsf);
    pthread_mutex_unlock(&g_mutex);
    return count;
}

/* ---------- volume ---------- */

JNIEXPORT void JNICALL
Java_com_gang_piano_ui_playback_SoundFontSynth_nativeSetVolume(
        JNIEnv* env, jobject thiz, jfloat gain) {
    pthread_mutex_lock(&g_mutex);
    if (g_tsf) tsf_set_volume(g_tsf, gain);
    pthread_mutex_unlock(&g_mutex);
}
