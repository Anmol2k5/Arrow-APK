// One worker owns the model and session. No native pointer crosses JNI.
#include <jni.h>
#include <string.h>
#include "tinyasr.h"

#define JNI(name) Java_dev_arrow_apk_TinySpeech_##name
static tinyasr_models *model;
static tinyasr_session *session;

JNIEXPORT void JNICALL JNI(releaseNative)(JNIEnv *env, jclass cls) {
    if (session) tinyasr_session_free(session);
    if (model) tinyasr_free(model);
    session = NULL;
    model = NULL;
}

JNIEXPORT jboolean JNICALL JNI(begin)(JNIEnv *env, jclass cls, jstring path, jstring vad, jboolean hindi) {
    if (session || model || !path || !vad) return JNI_FALSE;
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    if (!p) return JNI_FALSE;
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    if (v) {
        model = tinyasr_load_file(p, v, NULL, 0);
        (*env)->ReleaseStringUTFChars(env, vad, v);
    }
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (!model) return JNI_FALSE;
    tinyasr_set_threads(model, 2);
    session = tinyasr_session_new(model, hindi ? "hi" : "en", NULL, 2, 1, NULL, 0);
    if (!session) JNI(releaseNative)(env, cls);
    return session != NULL;
}

JNIEXPORT jbyteArray JNICALL JNI(decode)(JNIEnv *env, jclass cls, jshortArray samples) {
    if (!session) return NULL;
    const char *events;
    if (samples) {
        jsize n = (*env)->GetArrayLength(env, samples);
        if (n <= 0 || n > 1600) return NULL;
        jshort pcm[1600];
        float x[1600];
        (*env)->GetShortArrayRegion(env, samples, 0, n, pcm);
        if ((*env)->ExceptionCheck(env)) return NULL;
        for (int i = 0; i < n; i++) x[i] = pcm[i] / 32768.0f;
        events = tinyasr_session_push(session, x, n);
    } else {
        events = tinyasr_session_finish(session);
    }
    if (!events) return NULL;
    size_t len = strlen(events);
    if (len > 65536) return NULL;
    jbyteArray result = (*env)->NewByteArray(env, len);
    if (result) (*env)->SetByteArrayRegion(env, result, 0, len, (const jbyte *)events);
    return result;
}

#include "tinylid.h"
#include <stdlib.h>

JNIEXPORT jint JNICALL JNI(identify)(JNIEnv *env, jclass cls, jbyteArray lid, jbyteArray vad, jshortArray input, jint n) {
    if (!lid || !vad || !input || n < 16000 || n > 96000 || n > (*env)->GetArrayLength(env, input)) return -1;
    jbyte *data = (*env)->GetByteArrayElements(env, lid, NULL);
    if (!data) return -1;
    TinylidModel *id = tinylid_load((uint8_t *)data, (*env)->GetArrayLength(env, lid));
    (*env)->ReleaseByteArrayElements(env, lid, data, JNI_ABORT);
    if (!id) return -1;
    int result = -1;
    data = (*env)->GetByteArrayElements(env, vad, NULL);
    if (data) {
        int ok = tinylid_set_vad(id, (uint8_t *)data, (*env)->GetArrayLength(env, vad));
        (*env)->ReleaseByteArrayElements(env, vad, data, JNI_ABORT);
        float *x = ok == 0 ? malloc(n * sizeof(float)) : NULL;
        if (x) {
            jshort *pcm = (*env)->GetShortArrayElements(env, input, NULL);
            if (pcm) {
                for (int i = 0; i < n; i++) x[i] = pcm[i] / 32768.0f;
                (*env)->ReleaseShortArrayElements(env, input, pcm, JNI_ABORT);
                char lang[16] = {0};
                float probability = 0;
                int found = tinylid_detect(id, x, n, "en,hi", lang, sizeof(lang), &probability);
                if (found == 1) result = !strcmp(lang,"hi") ? 2 : !strcmp(lang,"en") ? 1 : -1;
                // A forced choice can have little evidence for either candidate.
                if (found == 1 && !(probability >= 0.5f)) result = -2;
                if (found == 0) result = 0;
            }
            free(x);
        }
    }
    tinylid_free(id);
    return result;
}
