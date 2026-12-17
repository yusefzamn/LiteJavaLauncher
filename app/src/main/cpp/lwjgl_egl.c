#include <stdio.h>
#include <EGL/egl.h>
#include <android/log.h>
#include <android/native_window.h>
#include <dlfcn.h>
#include <jni.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>

#define TAG "litejava-egl"
/* stderr is redirected to jvm.log by jvm_bridge.c, so these lines show up there. */
#define LOG(fmt, ...)                                                       \
    do {                                                                    \
        fprintf(stderr, "[litejava-egl] " fmt "\n", ##__VA_ARGS__);         \
        fflush(stderr);                                                     \
        __android_log_print(ANDROID_LOG_INFO, TAG, fmt, ##__VA_ARGS__);     \
    } while (0)

/* The window is published by liblitejava through LITEJAVA_WINDOW (same process). */
static ANativeWindow *current_window(void) {
    const char *s = getenv("LITEJAVA_WINDOW");
    return s ? (ANativeWindow *)(uintptr_t)strtoull(s, NULL, 16) : NULL;
}

static EGLDisplay g_dpy = EGL_NO_DISPLAY;
static EGLConfig g_cfg = NULL;
static EGLSurface g_surf = EGL_NO_SURFACE;
static EGLContext g_ctx = EGL_NO_CONTEXT;
static ANativeWindow *g_surf_win = NULL;
static char g_msg[200];

static const char *egl_error_name(EGLint e) {
    switch (e) {
        case EGL_SUCCESS: return "EGL_SUCCESS";
        case EGL_NOT_INITIALIZED: return "EGL_NOT_INITIALIZED";
        case EGL_BAD_ACCESS: return "EGL_BAD_ACCESS";
        case EGL_BAD_ALLOC: return "EGL_BAD_ALLOC";
        case EGL_BAD_ATTRIBUTE: return "EGL_BAD_ATTRIBUTE";
        case EGL_BAD_CONFIG: return "EGL_BAD_CONFIG";
        case EGL_BAD_CONTEXT: return "EGL_BAD_CONTEXT";
        case EGL_BAD_CURRENT_SURFACE: return "EGL_BAD_CURRENT_SURFACE";
        case EGL_BAD_DISPLAY: return "EGL_BAD_DISPLAY";
        case EGL_BAD_MATCH: return "EGL_BAD_MATCH";
        case EGL_BAD_NATIVE_PIXMAP: return "EGL_BAD_NATIVE_PIXMAP";
        case EGL_BAD_NATIVE_WINDOW: return "EGL_BAD_NATIVE_WINDOW";
        case EGL_BAD_PARAMETER: return "EGL_BAD_PARAMETER";
        case EGL_BAD_SURFACE: return "EGL_BAD_SURFACE";
        case EGL_CONTEXT_LOST: return "EGL_CONTEXT_LOST";
        default: return "unknown";
    }
}

/* Records and logs a failure (with the EGL error code); always returns 0. */
static int fail(const char *what) {
    EGLint e = eglGetError();
    snprintf(g_msg, sizeof g_msg, "%s (%s 0x%x)", what, egl_error_name(e), (unsigned)e);
    LOG("%s", g_msg);
    return 0;
}

static void throw_lwjgl(JNIEnv *env, const char *msg) {
    jclass ex = (*env)->FindClass(env, "org/lwjgl/LWJGLException");
    if (ex != NULL) (*env)->ThrowNew(env, ex, msg);
}

/* Tries progressively simpler pixel formats until the device accepts one. */
static int choose_config(void) {
    static const struct { EGLint r, g, b, a, depth, stencil; } tries[] = {
        {8, 8, 8, 8, 24, 8}, {8, 8, 8, 8, 24, 0}, {8, 8, 8, 8, 16, 0},
        {8, 8, 8, 0, 24, 8}, {8, 8, 8, 0, 24, 0}, {8, 8, 8, 0, 16, 0},
        {5, 6, 5, 0, 16, 0},
    };
    for (size_t i = 0; i < sizeof tries / sizeof tries[0]; i++) {
        const EGLint attr[] = {
            EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL_RED_SIZE, tries[i].r,
            EGL_GREEN_SIZE, tries[i].g,
            EGL_BLUE_SIZE, tries[i].b,
            EGL_ALPHA_SIZE, tries[i].a,
            EGL_DEPTH_SIZE, tries[i].depth,
            EGL_STENCIL_SIZE, tries[i].stencil,
            EGL_NONE
        };
        EGLConfig cfg = NULL;
        EGLint n = 0;
        if (eglChooseConfig(g_dpy, attr, &cfg, 1, &n) && n >= 1) {
            g_cfg = cfg;
            LOG("EGL config chosen: rgba=%d%d%d%d depth=%d stencil=%d",
                tries[i].r, tries[i].g, tries[i].b, tries[i].a, tries[i].depth, tries[i].stencil);
            return 1;
        }
    }
    return fail("eglChooseConfig found no usable config");
}

static int make_surface(ANativeWindow *win) {
    if (g_surf != EGL_NO_SURFACE) {
        eglMakeCurrent(g_dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        eglDestroySurface(g_dpy, g_surf);
        g_surf = EGL_NO_SURFACE;
        g_surf_win = NULL;
    }
    /* The window buffers must use the format the EGL config expects. */
    EGLint format = 0;
    if (eglGetConfigAttrib(g_dpy, g_cfg, EGL_NATIVE_VISUAL_ID, &format)) {
        ANativeWindow_setBuffersGeometry(win, 0, 0, format);
    }
    g_surf = eglCreateWindowSurface(g_dpy, g_cfg, (EGLNativeWindowType)win, NULL);
    if (g_surf == EGL_NO_SURFACE) return fail("eglCreateWindowSurface failed");
    g_surf_win = win;
    EGLint w = 0, h = 0;
    eglQuerySurface(g_dpy, g_surf, EGL_WIDTH, &w);
    eglQuerySurface(g_dpy, g_surf, EGL_HEIGHT, &h);
    LOG("EGL surface created: %dx%d", w, h);
    return 1;
}

/* Returns 1 when display, config, context and surface are all ready; otherwise 0 with g_msg set. */
static int ensure_egl(void) {
    ANativeWindow *win = current_window();
    if (win == NULL) {
        snprintf(g_msg, sizeof g_msg, "no ANativeWindow: LITEJAVA_WINDOW is not set");
        LOG("%s", g_msg);
        return 0;
    }
    if (g_dpy == EGL_NO_DISPLAY) {
        g_dpy = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (g_dpy == EGL_NO_DISPLAY) return fail("eglGetDisplay failed");
        EGLint major = 0, minor = 0;
        if (!eglInitialize(g_dpy, &major, &minor)) {
            g_dpy = EGL_NO_DISPLAY;
            return fail("eglInitialize failed");
        }
        const char *vendor = eglQueryString(g_dpy, EGL_VENDOR);
        LOG("EGL %d.%d initialized, vendor=%s", major, minor, vendor ? vendor : "?");
    }
    if (g_cfg == NULL && !choose_config()) return 0;
    if (g_ctx == EGL_NO_CONTEXT) {
        static const EGLint ctx_attr[] = { EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE };
        g_ctx = eglCreateContext(g_dpy, g_cfg, EGL_NO_CONTEXT, ctx_attr);
        if (g_ctx == EGL_NO_CONTEXT) return fail("eglCreateContext failed");
        LOG("EGL ES2 context created");
    }
    if ((g_surf == EGL_NO_SURFACE || g_surf_win != win) && !make_surface(win)) return 0;
    return 1;
}

static const char *str_or_q(const unsigned char *s) {
    return s ? (const char *)s : "?";
}

/* Logs which GLES driver is really behind the context (once). */
static void log_gl_info(void) {
    static int done = 0;
    if (done) return;
    void *lib = dlopen("libGLESv2.so", RTLD_NOW | RTLD_LOCAL);
    if (lib == NULL) return;
    typedef const unsigned char *(*get_string_fn)(unsigned int);
    get_string_fn get_string = (get_string_fn)dlsym(lib, "glGetString");
    if (get_string == NULL) return;
    LOG("GLES vendor=%s | renderer=%s | version=%s",
        str_or_q(get_string(0x1F00)), str_or_q(get_string(0x1F01)), str_or_q(get_string(0x1F02)));
    done = 1;
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nGetWidth(void) {
    ANativeWindow *w = current_window();
    if (w == NULL) return 0;
    int width = ANativeWindow_getWidth(w);
    fprintf(stderr, "[LiteJava] window size %dx%d\n", width, ANativeWindow_getHeight(w));
    fflush(stderr);
    return (jint)width;
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nGetHeight(void) {
    ANativeWindow *w = current_window();
    return w ? (jint)ANativeWindow_getHeight(w) : 0;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nMakeCurrent(JNIEnv *env, jclass cls,
                                                              jobject peer, jobject ctx) {
    (void)cls;
    (void)peer;
    (void)ctx;
    int ok = ensure_egl();
    if (ok && !eglMakeCurrent(g_dpy, g_surf, g_surf, g_ctx)) ok = fail("eglMakeCurrent failed");
    if (!ok) {
        throw_lwjgl(env, g_msg);
        return;
    }
    log_gl_info();
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nReleaseCurrentContext(void) {
    if (g_dpy != EGL_NO_DISPLAY) eglMakeCurrent(g_dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nSwapBuffers(void) {
    static int errors = 0;
    if (g_dpy == EGL_NO_DISPLAY) return;
    /* When the Android surface was destroyed and recreated, the old EGL surface is dead
       (EGL_BAD_SURFACE). Rebuild it for the current window before swapping. */
    ANativeWindow *win = current_window();
    if (win == NULL) return;
    if (g_surf == EGL_NO_SURFACE || g_surf_win != win) {
        if (!make_surface(win)) return;
        eglMakeCurrent(g_dpy, g_surf, g_surf, g_ctx);
    }
    if (!eglSwapBuffers(g_dpy, g_surf) && errors < 5) {
        errors++;
        fail("eglSwapBuffers failed");
    }
}

JNIEXPORT jboolean JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nIsCurrent(void) {
    return (g_ctx != EGL_NO_CONTEXT && eglGetCurrentContext() == g_ctx) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nDestroy(void) {
    if (g_dpy != EGL_NO_DISPLAY) eglMakeCurrent(g_dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    if (g_ctx != EGL_NO_CONTEXT) {
        eglDestroyContext(g_dpy, g_ctx);
        g_ctx = EGL_NO_CONTEXT;
    }
    if (g_surf != EGL_NO_SURFACE) {
        eglDestroySurface(g_dpy, g_surf);
        g_surf = EGL_NO_SURFACE;
    }
    g_surf_win = NULL;
}

static void log_egl_surface(ANativeWindow *win, EGLSurface s) {
    fprintf(stderr, "[litejava-egl] window %dx%d surface=%p error=0x%x\n",
            ANativeWindow_getWidth(win), ANativeWindow_getHeight(win), (void *)s, (unsigned)eglGetError());
    fflush(stderr);
}

/* LWJGL calls this for Display.setVSyncEnabled. Vsync on a slow GPU halves the frame rate
   and repeats frames, so the game can run uncapped unless vsync is requested. */
JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nSetSwapInterval(JNIEnv *env, jclass cls, jint interval) {
    (void)env; (void)cls;
    if (g_dpy != EGL_NO_DISPLAY) eglSwapInterval(g_dpy, interval);
}
