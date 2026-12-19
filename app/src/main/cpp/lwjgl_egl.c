#include <stdlib.h>
#include <jni.h>
#include "litejava_egl.h"

static void throw_lwjgl(JNIEnv *env, const char *msg) {
    jclass ex = (*env)->FindClass(env, "org/lwjgl/LWJGLException");
    if (ex != NULL) (*env)->ThrowNew(env, ex, msg);
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nGetWidth(
        JNIEnv *env, jclass cls, jlong display, jlong window) {
    (void)env; (void)cls; (void)display; (void)window;
    return (jint)litejava_egl_get_width();
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nGetHeight(
        JNIEnv *env, jclass cls, jlong display, jlong window) {
    (void)env; (void)cls; (void)display; (void)window;
    return (jint)litejava_egl_get_height();
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nMakeCurrent(
        JNIEnv *env, jclass cls, jobject peer, jobject ctx) {
    (void)cls;
    (void)peer;
    (void)ctx;

    if (!litejava_egl_make_current())
        throw_lwjgl(env, litejava_egl_last_error());
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nReleaseCurrentContext(
        JNIEnv *env, jclass cls, jobject peer) {
    (void)env; (void)cls; (void)peer;
    litejava_egl_release_current();
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nSwapBuffers(
        JNIEnv *env, jclass cls, jobject peer) {
    (void)env; (void)cls; (void)peer;
    litejava_egl_swap_buffers();
}

JNIEXPORT jboolean JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nIsCurrent(
        JNIEnv *env, jclass cls, jobject peer) {
    (void)env; (void)cls; (void)peer;
    return litejava_egl_is_current() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nDestroy(
        JNIEnv *env, jclass cls, jobject peer, jobject ctx) {
    (void)cls;
    (void)peer;
    void *ctx_buf = ctx ? (*env)->GetDirectBufferAddress(env, ctx) : NULL;
    litejava_egl_destroy();
    free(ctx_buf);
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nSetSwapInterval(
        JNIEnv *env, jclass cls, jobject peer, jobject ctx, jint interval) {
    (void)env; (void)cls; (void)peer; (void)ctx;
    litejava_egl_set_swap_interval(interval);
}
