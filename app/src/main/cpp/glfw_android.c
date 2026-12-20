/*
 * libglfw.so for Android (LWJGL 3 native side). Phase 1:
 *  - real implementations: init, window on the Android Surface, EGL context, swap, time, proc lookup;
 *  - every other glfw* symbol the bundled LWJGL 3 binding asks for is exported as a safe stub.
 * Window data comes from litejava_acquire_window() in liblitejava.so (the same Surface as the game).
 */
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <android/native_window.h>
#include <android/log.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <dlfcn.h>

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
static int g_config_client_version = 3;

static void log_info(const char *msg) {
    __android_log_write(ANDROID_LOG_INFO, "litejava-glfw", msg);
}

static void log_egl_error(const char *operation) {
    EGLint error = eglGetError();
    __android_log_print(ANDROID_LOG_ERROR, "litejava-glfw",
                        "%s failed: EGL error=0x%04x", operation,
                        (unsigned) error);
}

GLFW_EXPORT int glfwInit(void) {
    if (g_inited) return GLFW_TRUE;
    log_info("glfwInit: calling eglGetDisplay");
    g_dpy = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (g_dpy == EGL_NO_DISPLAY) {
        log_egl_error("eglGetDisplay");
        return GLFW_FALSE;
    }
    EGLint major = 0, minor = 0;
    if (!eglInitialize(g_dpy, &major, &minor)) {
        log_egl_error("eglInitialize");
        return GLFW_FALSE;
    }
    __android_log_print(ANDROID_LOG_INFO, "litejava-glfw",
                        "EGL initialized: version=%d.%d display=%p",
                        major, minor, (void *) g_dpy);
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
    /* Try a normal GLES3 framebuffer first, then less restrictive GLES3
     * attributes. Only use an ES2 config as a diagnostic last resort. */
    static const EGLint es3_full[] = {
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8,
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_NONE
    };
    static const EGLint es3_minimal[] = {
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 16, EGL_STENCIL_SIZE, 0,
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_NONE
    };
    static const EGLint es2_fallback[] = {
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 16, EGL_STENCIL_SIZE, 0,
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
        EGL_NONE
    };
    const EGLint *candidates[] = { es3_full, es3_minimal, es2_fallback };
    const char *names[] = { "GLES3 RGBA8 depth24 stencil8",
                            "GLES3 RGBA8 depth16 stencil0",
                            "GLES2 RGBA8 depth16 stencil0" };
    g_config_client_version = 0;
    for (int i = 0; i < 3; i++) {
        EGLint count = 0;
        EGLBoolean ok = eglChooseConfig(g_dpy, candidates[i], &g_cfg, 1, &count);
        __android_log_print(ANDROID_LOG_INFO, "litejava-glfw",
                            "eglChooseConfig[%s]: ok=%d count=%d",
                            names[i], ok, count);
        if (ok && count > 0) {
            g_config_client_version = i == 2 ? 2 : 3;
            EGLint config_id = 0, renderable = 0, depth = 0, stencil = 0;
            eglGetConfigAttrib(g_dpy, g_cfg, EGL_CONFIG_ID, &config_id);
            eglGetConfigAttrib(g_dpy, g_cfg, EGL_RENDERABLE_TYPE, &renderable);
            eglGetConfigAttrib(g_dpy, g_cfg, EGL_DEPTH_SIZE, &depth);
            eglGetConfigAttrib(g_dpy, g_cfg, EGL_STENCIL_SIZE, &stencil);
            __android_log_print(ANDROID_LOG_INFO, "litejava-glfw",
                                "Selected %s: id=%d renderable=0x%x depth=%d stencil=%d",
                                names[i], config_id, renderable, depth, stencil);
            if (g_config_client_version < g_major) {
                __android_log_print(ANDROID_LOG_ERROR, "litejava-glfw",
                                    "Only GLES2 config available; Minecraft 1.20.x requires GLES3");
            }
            return 1;
        }
    }
    log_egl_error("eglChooseConfig(all GLES3/GLES2 candidates)");
    return 0;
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
    __android_log_print(ANDROID_LOG_INFO, "litejava-glfw",
                        "Creating EGL window surface: window=%p size=%dx%d",
                        (void *) win, ANativeWindow_getWidth(win),
                        ANativeWindow_getHeight(win));
    EGLSurface surf = eglCreateWindowSurface(g_dpy, g_cfg, (EGLNativeWindowType) win, NULL);
    if (surf == EGL_NO_SURFACE) {
        log_egl_error("eglCreateWindowSurface");
        litejava_release_window(win);
        return NULL;
    }

    if (!eglBindAPI(EGL_OPENGL_ES_API)) {
        log_egl_error("eglBindAPI(EGL_OPENGL_ES_API)");
    }
    EGLint requested = g_config_client_version < g_major
            ? g_config_client_version : (g_major > 0 ? g_major : 3);
    EGLint ctx_attrs[] = {EGL_CONTEXT_CLIENT_VERSION, requested, EGL_NONE};
    __android_log_print(ANDROID_LOG_INFO, "litejava-glfw",
                        "Creating EGL context: requested GLES%d (config supports GLES%d)",
                        ctx_attrs[1], g_config_client_version);
    EGLContext ctx = eglCreateContext(g_dpy, g_cfg, EGL_NO_CONTEXT, ctx_attrs);
    if (ctx == EGL_NO_CONTEXT && requested == 3 && g_config_client_version == 3) {
        log_egl_error("eglCreateContext(GLES3)");
        ctx_attrs[1] = 2;
        log_info("Retrying EGL context with GLES2");
        ctx = eglCreateContext(g_dpy, g_cfg, EGL_NO_CONTEXT, ctx_attrs);
        if (ctx == EGL_NO_CONTEXT) log_egl_error("eglCreateContext(GLES2 fallback)");
    }
    if (ctx == EGL_NO_CONTEXT) {
        eglDestroySurface(g_dpy, surf);
        litejava_release_window(win);
        return NULL;
    }
    GLFWwindow *w = calloc(1, sizeof(GLFWwindow));
    if (!w) {
        eglDestroyContext(g_dpy, ctx);
        eglDestroySurface(g_dpy, surf);
        litejava_release_window(win);
        log_info("glfwCreateWindow: out of memory; EGL resources released");
        return NULL;
    }
    w->win = win;
    w->surf = surf;
    w->ctx = ctx;
    w->width = ANativeWindow_getWidth(win);
    w->height = ANativeWindow_getHeight(win);
    __android_log_print(ANDROID_LOG_INFO, "litejava-glfw",
                        "glfwCreateWindow ok: window=%p EGL surface=%p context=%p size=%dx%d",
                        (void *) w, (void *) surf, (void *) ctx,
                        w->width, w->height);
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
    if (eglMakeCurrent(g_dpy, w->surf, w->surf, w->ctx)) {
        g_current = w;
        const GLubyte *version = glGetString(GL_VERSION);
        const GLubyte *renderer = glGetString(GL_RENDERER);
        const GLubyte *vendor = glGetString(GL_VENDOR);
        __android_log_print(ANDROID_LOG_INFO, "litejava-glfw",
                            "eglMakeCurrent ok: GL_VERSION=%s GL_RENDERER=%s GL_VENDOR=%s",
                            version ? (const char *)version : "(null)",
                            renderer ? (const char *)renderer : "(null)",
                            vendor ? (const char *)vendor : "(null)");
    } else {
        log_egl_error("eglMakeCurrent");
    }
}

GLFW_EXPORT GLFWwindow *glfwGetCurrentContext(void) {
    return g_current;
}

GLFW_EXPORT void glfwSwapBuffers(GLFWwindow *w) {
    if (w && !eglSwapBuffers(g_dpy, w->surf))
        log_egl_error("eglSwapBuffers");
}

GLFW_EXPORT void glfwSwapInterval(int interval) {
    eglSwapInterval(g_dpy, interval);
}

static void *g_gles3_handle = NULL;

GLFW_EXPORT void *glfwGetProcAddress(const char *name) {
    if (name == NULL || name[0] == '\0') return NULL;

    /* EGL resolves extension entry points. Some Android EGL drivers do not
     * return core GLES symbols here, so fall back to the process symbol table
     * and then the public GLESv3 library used by the current context. */
    void *proc = (void *) eglGetProcAddress(name);
    if (proc != NULL) return proc;

    proc = dlsym(RTLD_DEFAULT, name);
    if (proc != NULL) return proc;

    if (g_gles3_handle == NULL)
        g_gles3_handle = dlopen("libGLESv3.so", RTLD_NOW | RTLD_LOCAL);
    if (g_gles3_handle != NULL)
        proc = dlsym(g_gles3_handle, name);

    if (proc == NULL) {
        __android_log_print(ANDROID_LOG_ERROR, "litejava-glfw",
                            "OpenGL symbol unavailable: %s", name);
    }
    return proc;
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
