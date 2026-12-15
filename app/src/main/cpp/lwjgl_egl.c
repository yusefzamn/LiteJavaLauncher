#include <EGL/egl.h>
#include <android/native_window.h>
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>

/* The window is published by liblitejava through LITEJAVA_WINDOW (same process). */
static ANativeWindow *current_window(void) {
    const char *s = getenv("LITEJAVA_WINDOW");
    return s ? (ANativeWindow *)(uintptr_t)strtoull(s, NULL, 16) : NULL;
}

static EGLDisplay g_dpy = EGL_NO_DISPLAY;
static EGLSurface g_surf = EGL_NO_SURFACE;
static EGLContext g_ctx = EGL_NO_CONTEXT;

static int ensure_egl(void) {
    if (g_ctx != EGL_NO_CONTEXT) return 1;
    ANativeWindow *win = current_window();
    if (win == NULL) return 0;
    g_dpy = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (g_dpy == EGL_NO_DISPLAY || !eglInitialize(g_dpy, NULL, NULL)) return 0;
    static const EGLint cfg_attr[] = {
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 24,
        EGL_NONE
    };
    EGLConfig cfg = NULL;
    EGLint n = 0;
    if (!eglChooseConfig(g_dpy, cfg_attr, &cfg, 1, &n) || n < 1) return 0;
    g_surf = eglCreateWindowSurface(g_dpy, cfg, (EGLNativeWindowType)win, NULL);
    if (g_surf == EGL_NO_SURFACE) return 0;
    static const EGLint ctx_attr[] = { EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE };
    g_ctx = eglCreateContext(g_dpy, cfg, EGL_NO_CONTEXT, ctx_attr);
    return g_ctx != EGL_NO_CONTEXT;
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nGetWidth(void) {
    ANativeWindow *w = current_window();
    return w ? (jint)ANativeWindow_getWidth(w) : 0;
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nGetHeight(void) {
    ANativeWindow *w = current_window();
    return w ? (jint)ANativeWindow_getHeight(w) : 0;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nMakeCurrent(void) {
    if (ensure_egl()) eglMakeCurrent(g_dpy, g_surf, g_surf, g_ctx);
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nReleaseCurrentContext(void) {
    if (g_dpy != EGL_NO_DISPLAY) eglMakeCurrent(g_dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nSwapBuffers(void) {
    if (g_dpy != EGL_NO_DISPLAY && g_surf != EGL_NO_SURFACE) eglSwapBuffers(g_dpy, g_surf);
}

JNIEXPORT jboolean JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nIsCurrent(void) {
    return (g_ctx != EGL_NO_CONTEXT && eglGetCurrentContext() == g_ctx) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nDestroy(void) {
    if (g_ctx != EGL_NO_CONTEXT) {
        eglDestroyContext(g_dpy, g_ctx);
        g_ctx = EGL_NO_CONTEXT;
    }
    if (g_surf != EGL_NO_SURFACE) {
        eglDestroySurface(g_dpy, g_surf);
        g_surf = EGL_NO_SURFACE;
    }
}
