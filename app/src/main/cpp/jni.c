#include <jni.h>
#include "tinyasr.h"
#define F(n) Java_ir_gooshyar_Native_##n

JNIEXPORT jlong JNICALL F(load)(JNIEnv *e, jobject o, jstring a, jstring v) {
    const char *ap = (*e)->GetStringUTFChars(e, a, 0);
    const char *vp = (*e)->GetStringUTFChars(e, v, 0);
    char err[256];
    tinyasr_models *m = tinyasr_load_file(ap, vp, err, sizeof err);
    if (m) tinyasr_set_threads(m, 2);
    (*e)->ReleaseStringUTFChars(e, a, ap);
    (*e)->ReleaseStringUTFChars(e, v, vp);
    return (jlong)m;
}
JNIEXPORT jlong JNICALL F(start)(JNIEnv *e, jobject o, jlong m) {
    char err[256];
    return (jlong)tinyasr_session_new((tinyasr_models *)m, "fa", 0, 0, 0, err, sizeof err);
}
JNIEXPORT jstring JNICALL F(push)(JNIEnv *e, jobject o, jlong s, jfloatArray pcm, jint n) {
    jfloat *p = (*e)->GetFloatArrayElements(e, pcm, 0);
    const char *r = tinyasr_session_push((tinyasr_session *)s, p, n);
    (*e)->ReleaseFloatArrayElements(e, pcm, p, JNI_ABORT);
    return (*e)->NewStringUTF(e, r ? r : "[]");
}
JNIEXPORT jstring JNICALL F(finish)(JNIEnv *e, jobject o, jlong s) {
    const char *r = tinyasr_session_finish((tinyasr_session *)s);
    jstring out = (*e)->NewStringUTF(e, r ? r : "[]");
    tinyasr_session_free((tinyasr_session *)s);
    return out;
}
