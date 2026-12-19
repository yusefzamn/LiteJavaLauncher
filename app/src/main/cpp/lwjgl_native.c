#include <jni.h>
#include <stdint.h>
#include <string.h>

#define LWJGL_REQUIRED_JNI_VERSION 19

JNIEXPORT jint JNICALL
Java_org_lwjgl_DefaultSysImplementation_getJNIVersion(JNIEnv *env, jobject self) {
    (void)env;
    (void)self;
    return LWJGL_REQUIRED_JNI_VERSION;
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_BufferUtils_getBufferAddress(JNIEnv *env, jclass cls, jobject buffer) {
    (void)cls;
    return (jlong)(intptr_t)(*env)->GetDirectBufferAddress(env, buffer);
}

JNIEXPORT void JNICALL
Java_org_lwjgl_BufferUtils_zeroBuffer0(JNIEnv *env, jclass cls, jobject buffer, jlong offset, jlong size) {
    (void)cls;
    char *base = (char *)(*env)->GetDirectBufferAddress(env, buffer);
    if (base != NULL && size > 0) memset(base + offset, 0, (size_t)size);
}
