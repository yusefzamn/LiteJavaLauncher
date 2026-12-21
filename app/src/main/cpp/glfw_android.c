/*
 * libglfw.so for Android (LWJGL 3 native side). Phase 1:
 *  - real implementations: init, window on the Android Surface, EGL context, swap, time, proc lookup;
 *  - every other glfw* symbol the bundled LWJGL 3 binding asks for is exported as a safe stub.
 * Window data comes from litejava_acquire_window() in liblitejava.so (the same Surface as the game).
 */
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <android/native_window.h>
#include <android/log.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define GLFW_EXPORT __attribute__((visibility("default")))
#define GLFW_TRUE 1
#define GLFW_FALSE 0
#define GLFW_NO_ERROR 0
#define GLFW_CONTEXT_VERSION_MAJOR 0x00022002
#define GLFW_CONTEXT_VERSION_MINOR 0x00022003

extern ANativeWindow *litejava_acquire_window(void);
extern void litejava_release_window(ANativeWindow *window);

typedef struct GLFWwindow {
    ANativeWindow *win;
    EGLSurface surf;
    EGLContext ctx;
    int width;
    int height;
    int should_close;
} GLFWwindow;

static EGLDisplay g_dpy = EGL_NO_DISPLAY;
static EGLConfig g_cfg;
static int g_inited = 0;
static GLFWwindow *g_current = NULL;
static struct timespec g_start;
static int g_major = 3;

/* Low-overhead frame pacing diagnostics; no rendering settings are changed. */
static long long g_last_swap_enter_ns = 0;
static long long g_stats_start_ns = 0;
static unsigned long long g_frame_samples = 0;
static unsigned long long g_frame_sum_ns = 0;
static unsigned long long g_frame_max_ns = 0;
static unsigned long long g_frame_gt100 = 0;
static unsigned long long g_frame_gt200 = 0;
static unsigned long long g_swap_samples = 0;
static unsigned long long g_swap_sum_ns = 0;
static unsigned long long g_swap_max_ns = 0;
static unsigned long long g_swap_gt16 = 0;
static unsigned long long g_swap_gt50 = 0;
static unsigned long long g_swap_gt100 = 0;
static unsigned long long g_swap_failures = 0;
static EGLint g_last_swap_error = EGL_SUCCESS;

static long long monotonic_ns(void) {
    struct timespec now;
    clock_gettime(CLOCK_MONOTONIC, &now);
    return (long long) now.tv_sec * 1000000000LL + now.tv_nsec;
}

static void reset_frame_stats(long long now_ns) {
    g_stats_start_ns = now_ns;
    g_frame_samples = 0;
    g_frame_sum_ns = 0;
    g_frame_max_ns = 0;
    g_frame_gt100 = 0;
    g_frame_gt200 = 0;
    g_swap_samples = 0;
    g_swap_sum_ns = 0;
    g_swap_max_ns = 0;
    g_swap_gt16 = 0;
    g_swap_gt50 = 0;
    g_swap_gt100 = 0;
    g_swap_failures = 0;
    g_last_swap_error = EGL_SUCCESS;
}

static void log_info(const char *msg) {
    __android_log_write(ANDROID_LOG_INFO, "litejava-glfw", msg);
}

GLFW_EXPORT int glfwInit(void) {
    if (g_inited) return GLFW_TRUE;
    g_dpy = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (g_dpy == EGL_NO_DISPLAY) return GLFW_FALSE;
    if (!eglInitialize(g_dpy, NULL, NULL)) return GLFW_FALSE;
    clock_gettime(CLOCK_MONOTONIC, &g_start);
    g_inited = 1;
    log_info("glfwInit ok");
    return GLFW_TRUE;
}

GLFW_EXPORT void glfwTerminate(void) {
    if (!g_inited) return;
    eglTerminate(g_dpy);
    g_inited = 0;
}

GLFW_EXPORT int glfwGetError(const char **description) {
    if (description) *description = NULL;
    return GLFW_NO_ERROR;
}

GLFW_EXPORT void glfwDefaultWindowHints(void) {}

GLFW_EXPORT void glfwWindowHint(int hint, int value) {
    if (hint == GLFW_CONTEXT_VERSION_MAJOR && value > 0) g_major = value;
}

static int choose_config(void) {
    static const EGLint attrs[] = {
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8,
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_NONE
    };
    EGLint count = 0;
    if (!eglChooseConfig(g_dpy, attrs, &g_cfg, 1, &count) || count < 1) return 0;
    return 1;
}

GLFW_EXPORT GLFWwindow *glfwCreateWindow(int width, int height, const char *title,
                                         void *monitor, GLFWwindow *share) {
    (void) title; (void) monitor; (void) share;
    if (!g_inited && !glfwInit()) return NULL;
    if (!choose_config()) return NULL;
    ANativeWindow *win = litejava_acquire_window();
    if (win == NULL) {
        log_info("glfwCreateWindow: no Surface yet");
        return NULL;
    }
    EGLSurface surf = eglCreateWindowSurface(g_dpy, g_cfg, (EGLNativeWindowType) win, NULL);
    if (surf == EGL_NO_SURFACE) { litejava_release_window(win); return NULL; }

    eglBindAPI(EGL_OPENGL_ES_API);
    EGLint ctx_attrs[] = {EGL_CONTEXT_CLIENT_VERSION, g_major > 0 ? g_major : 3, EGL_NONE};
    EGLContext ctx = eglCreateContext(g_dpy, g_cfg, EGL_NO_CONTEXT, ctx_attrs);
    if (ctx == EGL_NO_CONTEXT) {
        ctx_attrs[1] = 2;
        ctx = eglCreateContext(g_dpy, g_cfg, EGL_NO_CONTEXT, ctx_attrs);
    }
    if (ctx == EGL_NO_CONTEXT) {
        eglDestroySurface(g_dpy, surf);
        litejava_release_window(win);
        return NULL;
    }
    GLFWwindow *w = calloc(1, sizeof(GLFWwindow));
    if (!w) return NULL;
    w->win = win;
    w->surf = surf;
    w->ctx = ctx;
    w->width = ANativeWindow_getWidth(win);
    w->height = ANativeWindow_getHeight(win);
    __android_log_print(ANDROID_LOG_INFO, "litejava-glfw",
                        "GLFW_WINDOW request=%dx%d native_window=%dx%d format=%d",
                        width, height, w->width, w->height, ANativeWindow_getFormat(win));
    log_info("glfwCreateWindow ok");
    return w;
}

GLFW_EXPORT void glfwDestroyWindow(GLFWwindow *w) {
    if (!w) return;
    if (g_current == w) eglMakeCurrent(g_dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(g_dpy, w->ctx);
    eglDestroySurface(g_dpy, w->surf);
    litejava_release_window(w->win);
    if (g_current == w) g_current = NULL;
    free(w);
}

GLFW_EXPORT void glfwShowWindow(GLFWwindow *w) { (void) w; }

GLFW_EXPORT void glfwGetFramebufferSize(GLFWwindow *w, int *width, int *height) {
    if (!w) return;
    if (width) *width = w->width;
    if (height) *height = w->height;
}

GLFW_EXPORT void glfwGetWindowSize(GLFWwindow *w, int *width, int *height) {
    glfwGetFramebufferSize(w, width, height);
}

GLFW_EXPORT void glfwMakeContextCurrent(GLFWwindow *w) {
    if (!w) {
        eglMakeCurrent(g_dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        g_current = NULL;
        return;
    }
    if (eglMakeCurrent(g_dpy, w->surf, w->surf, w->ctx)) g_current = w;
}

GLFW_EXPORT GLFWwindow *glfwGetCurrentContext(void) {
    return g_current;
}

GLFW_EXPORT void glfwSwapBuffers(GLFWwindow *w) {
    if (!w) return;

    long long frame_enter_ns = monotonic_ns();
    if (g_last_swap_enter_ns != 0) {
        unsigned long long frame_ns =
            (unsigned long long) (frame_enter_ns - g_last_swap_enter_ns);
        g_frame_samples++;
        g_frame_sum_ns += frame_ns;
        if (frame_ns > g_frame_max_ns) g_frame_max_ns = frame_ns;
        if (frame_ns > 100000000ULL) g_frame_gt100++;
        if (frame_ns > 200000000ULL) g_frame_gt200++;
    }
    g_last_swap_enter_ns = frame_enter_ns;
    if (g_stats_start_ns == 0) reset_frame_stats(frame_enter_ns);

    long long swap_start_ns = monotonic_ns();
    EGLBoolean swap_ok = eglSwapBuffers(g_dpy, w->surf);
    unsigned long long swap_ns =
        (unsigned long long) (monotonic_ns() - swap_start_ns);

    g_swap_samples++;
    g_swap_sum_ns += swap_ns;
    if (swap_ns > g_swap_max_ns) g_swap_max_ns = swap_ns;
    if (swap_ns > 16000000ULL) g_swap_gt16++;
    if (swap_ns > 50000000ULL) g_swap_gt50++;
    if (swap_ns > 100000000ULL) g_swap_gt100++;
    if (!swap_ok) {
        g_swap_failures++;
        g_last_swap_error = eglGetError();
    }

    if (frame_enter_ns - g_stats_start_ns >= 5000000000LL) {
        double frame_avg_ms = g_frame_samples
            ? (double) g_frame_sum_ns / (double) g_frame_samples / 1000000.0 : 0.0;
        double swap_avg_ms = g_swap_samples
            ? (double) g_swap_sum_ns / (double) g_swap_samples / 1000000.0 : 0.0;
        __android_log_print(
            ANDROID_LOG_INFO, "litejava-glfw",
            "LITEJAVA_PERF window=%dx%d frames=%llu "
            "frame_avg_ms=%.2f frame_max_ms=%.2f frame_gt100=%llu frame_gt200=%llu "
            "swap_avg_ms=%.2f swap_max_ms=%.2f swap_gt16=%llu swap_gt50=%llu "
            "swap_gt100=%llu swap_fail=%llu egl_error=0x%x",
            w->width, w->height,
            g_frame_samples + 1,
            frame_avg_ms, (double) g_frame_max_ns / 1000000.0,
            g_frame_gt100, g_frame_gt200,
            swap_avg_ms, (double) g_swap_max_ns / 1000000.0,
            g_swap_gt16, g_swap_gt50, g_swap_gt100,
            g_swap_failures, g_last_swap_error);
        reset_frame_stats(frame_enter_ns);
    }
}

GLFW_EXPORT void glfwSwapInterval(int interval) {
    eglSwapInterval(g_dpy, interval);
}

GLFW_EXPORT void *glfwGetProcAddress(const char *name) {
    return (void *) eglGetProcAddress(name);
}

GLFW_EXPORT void glfwPollEvents(void) {
    /* Input arrives through CallbackBridge in phase 2. */
}

GLFW_EXPORT double glfwGetTime(void) {
    struct timespec now;
    clock_gettime(CLOCK_MONOTONIC, &now);
    return (double) (now.tv_sec - g_start.tv_sec) + (double) (now.tv_nsec - g_start.tv_nsec) / 1e9;
}

GLFW_EXPORT int glfwWindowShouldClose(GLFWwindow *w) {
    return w ? w->should_close : 0;
}

GLFW_EXPORT void glfwSetWindowShouldClose(GLFWwindow *w, int value) {
    if (w) w->should_close = value;
}

/* ---- Phase 2 and unused entry points: exported so the binding resolves them; they do nothing yet. ---- */
GLFW_EXPORT void *glfwCreateCursor(void) { return NULL; }
GLFW_EXPORT void *glfwCreateStandardCursor(void) { return NULL; }
GLFW_EXPORT void *glfwDestroyCursor(void) { return NULL; }
GLFW_EXPORT void *glfwExtensionSupported(void) { return NULL; }
GLFW_EXPORT void *glfwFocusWindow(void) { return NULL; }
GLFW_EXPORT void *glfwGetClipboardString(void) { return NULL; }
GLFW_EXPORT void *glfwGetCursorPos(void) { return NULL; }
GLFW_EXPORT void *glfwGetGamepadName(void) { return NULL; }
GLFW_EXPORT void *glfwGetGamepadState(void) { return NULL; }
GLFW_EXPORT void *glfwGetGammaRamp(void) { return NULL; }
GLFW_EXPORT void *glfwGetInputMode(void) { return NULL; }
GLFW_EXPORT void *glfwGetJoystickAxes(void) { return NULL; }
GLFW_EXPORT void *glfwGetJoystickButtons(void) { return NULL; }
GLFW_EXPORT void *glfwGetJoystickGUID(void) { return NULL; }
GLFW_EXPORT void *glfwGetJoystickHats(void) { return NULL; }
GLFW_EXPORT void *glfwGetJoystickName(void) { return NULL; }
GLFW_EXPORT void *glfwGetJoystickUserPointer(void) { return NULL; }
GLFW_EXPORT void *glfwGetKey(void) { return NULL; }
GLFW_EXPORT void *glfwGetKeyName(void) { return NULL; }
GLFW_EXPORT void *glfwGetKeyScancode(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitorContentScale(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitorName(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitorPhysicalSize(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitorPos(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitorUserPointer(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitorWorkarea(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitors(void) { return NULL; }
GLFW_EXPORT void *glfwGetMouseButton(void) { return NULL; }
GLFW_EXPORT void *glfwGetPlatform(void) { return NULL; }
GLFW_EXPORT void *glfwGetPrimaryMonitor(void) { return NULL; }
GLFW_EXPORT void *glfwGetTimerFrequency(void) { return NULL; }
GLFW_EXPORT void *glfwGetTimerValue(void) { return NULL; }
GLFW_EXPORT void *glfwGetVersion(void) { return NULL; }
GLFW_EXPORT void *glfwGetVersionString(void) { return NULL; }
GLFW_EXPORT void *glfwGetVideoMode(void) { return NULL; }
GLFW_EXPORT void *glfwGetVideoModes(void) { return NULL; }
GLFW_EXPORT void *glfwGetWindowAttrib(void) { return NULL; }
GLFW_EXPORT void *glfwGetWindowContentScale(void) { return NULL; }
GLFW_EXPORT void *glfwGetWindowFrameSize(void) { return NULL; }
GLFW_EXPORT void *glfwGetWindowMonitor(void) { return NULL; }
GLFW_EXPORT void *glfwGetWindowOpacity(void) { return NULL; }
GLFW_EXPORT void *glfwGetWindowPos(void) { return NULL; }
GLFW_EXPORT void *glfwGetWindowUserPointer(void) { return NULL; }
GLFW_EXPORT void *glfwHideWindow(void) { return NULL; }
GLFW_EXPORT void *glfwIconifyWindow(void) { return NULL; }
GLFW_EXPORT void *glfwInitAllocator(void) { return NULL; }
GLFW_EXPORT void *glfwInitHint(void) { return NULL; }
GLFW_EXPORT void *glfwJoystickIsGamepad(void) { return NULL; }
GLFW_EXPORT void *glfwJoystickPresent(void) { return NULL; }
GLFW_EXPORT void *glfwMaximizeWindow(void) { return NULL; }
GLFW_EXPORT void *glfwPlatformSupported(void) { return NULL; }
GLFW_EXPORT void *glfwPostEmptyEvent(void) { return NULL; }
GLFW_EXPORT void *glfwRawMouseMotionSupported(void) { return NULL; }
GLFW_EXPORT void *glfwRequestWindowAttention(void) { return NULL; }
GLFW_EXPORT void *glfwRestoreWindow(void) { return NULL; }
GLFW_EXPORT void *glfwSetCharCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetCharModsCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetClipboardString(void) { return NULL; }
GLFW_EXPORT void *glfwSetCursor(void) { return NULL; }
GLFW_EXPORT void *glfwSetCursorEnterCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetCursorPos(void) { return NULL; }
GLFW_EXPORT void *glfwSetCursorPosCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetDropCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetErrorCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetFramebufferSizeCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetGamma(void) { return NULL; }
GLFW_EXPORT void *glfwSetGammaRamp(void) { return NULL; }
GLFW_EXPORT void *glfwSetInputMode(void) { return NULL; }
GLFW_EXPORT void *glfwSetJoystickCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetJoystickUserPointer(void) { return NULL; }
GLFW_EXPORT void *glfwSetKeyCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetMonitorCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetMonitorUserPointer(void) { return NULL; }
GLFW_EXPORT void *glfwSetMouseButtonCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetScrollCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetTime(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowAspectRatio(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowAttrib(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowCloseCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowFocusCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowIcon(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowIconifyCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowMaximizeCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowMonitor(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowOpacity(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowPos(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowPosCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowRefreshCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowSize(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowSizeCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowSizeLimits(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowTitle(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowUserPointer(void) { return NULL; }
GLFW_EXPORT void *glfwUpdateGamepadMappings(void) { return NULL; }
GLFW_EXPORT void *glfwWaitEvents(void) { return NULL; }
GLFW_EXPORT void *glfwWaitEventsTimeout(void) { return NULL; }
GLFW_EXPORT void *glfwWindowHintString(void) { return NULL; }
