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
#include <stdint.h>
#include <stdio.h>
#include <pthread.h>
#include "touch_queue.h"

#define GLFW_EXPORT __attribute__((visibility("default")))
#define GLFW_TRUE 1
#define GLFW_FALSE 0
#define GLFW_NO_ERROR 0
#define GLFW_CONTEXT_VERSION_MAJOR 0x00022002
#define GLFW_CONTEXT_VERSION_MINOR 0x00022003

extern ANativeWindow *litejava_acquire_window(void);
extern void litejava_release_window(ANativeWindow *window);

typedef struct GLFWwindow GLFWwindow;
typedef void (*GLFWcursorposfun)(GLFWwindow *, double, double);
typedef void (*GLFWmousebuttonfun)(GLFWwindow *, int, int, int);
typedef void (*GLFWkeyfun)(GLFWwindow *, int, int, int, int);
typedef void (*GLFWscrollfun)(GLFWwindow *, double, double);
typedef void (*GLFWwindowfocusfun)(GLFWwindow *, int);
typedef void (*GLFWwindowsizefun)(GLFWwindow *, int, int);

struct GLFWwindow {
    ANativeWindow *win;
    EGLSurface surf;
    EGLContext ctx;
    /* Actual pixel buffer size from ANativeWindow/EGL. */
    int width;
    int height;
    /* Logical GLFW window size requested by Minecraft (used for GUI/input scaling). */
    int logical_width;
    int logical_height;
    int should_close;
    int focused;
    int cursor_mode;
    double cursor_x;
    double cursor_y;
    unsigned char keys[512];
    unsigned char mouse_buttons[8];
    GLFWcursorposfun cursor_pos_callback;
    GLFWmousebuttonfun mouse_button_callback;
    GLFWkeyfun key_callback;
    GLFWscrollfun scroll_callback;
    GLFWwindowfocusfun focus_callback;
    GLFWwindowsizefun window_size_callback;
    GLFWwindowsizefun framebuffer_size_callback;
};

#define GLFW_RELEASE 0
#define GLFW_PRESS 1
#define GLFW_REPEAT 2
#define GLFW_CURSOR 0x00033001
#define GLFW_CURSOR_NORMAL 0x00034001
#define GLFW_CURSOR_HIDDEN 0x00034002
#define GLFW_CURSOR_DISABLED 0x00034003
#define GLFW_FOCUSED 0x00020001
#define GLFW_VISIBLE 0x00020004
#define GLFW_RESIZABLE 0x00020003
#define GLFW_DECORATED 0x00020005
#define GLFW_MOUSE_BUTTON_LEFT 0
#define GLFW_MOUSE_BUTTON_RIGHT 1
#define GLFW_MOUSE_BUTTON_MIDDLE 2
#define GLFW_KEY_UNKNOWN -1

/* The Android Java layer writes X11-style input records into liblitejava. */
extern touch_queue_t g_touch;

static EGLDisplay g_dpy = EGL_NO_DISPLAY;
static EGLConfig g_cfg;
static int g_inited = 0;
static GLFWwindow *g_current = NULL;
static GLFWwindow *g_window = NULL;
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
    pthread_mutex_lock(&g_touch.lock);
    g_touch.grabbed = 0;
    pthread_mutex_unlock(&g_touch.lock);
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
    /* Match GLFW logical coordinates to the actual scaled Android Surface.
     * Ignore Minecraft's legacy 854x480 request when a Pojav scale has been selected. */
    int scaled_width = litejava_get_display_width();
    int scaled_height = litejava_get_display_height();
    w->logical_width = scaled_width > 0 ? scaled_width : (width > 0 ? width : w->width);
    w->logical_height = scaled_height > 0 ? scaled_height : (height > 0 ? height : w->height);
    w->focused = GLFW_TRUE;
    w->cursor_mode = GLFW_CURSOR_NORMAL;
    g_window = w;
    __android_log_print(ANDROID_LOG_INFO, "litejava-glfw",
                        "glfwCreateWindow ok: window=%p EGL surface=%p context=%p logical=%dx%d framebuffer=%dx%d",
                        (void *) w, (void *) surf, (void *) ctx,
                        w->logical_width, w->logical_height, w->width, w->height);
    return w;
}

GLFW_EXPORT void glfwDestroyWindow(GLFWwindow *w) {
    if (!w) return;
    if (g_current == w) eglMakeCurrent(g_dpy, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(g_dpy, w->ctx);
    eglDestroySurface(g_dpy, w->surf);
    litejava_release_window(w->win);
    if (g_current == w) g_current = NULL;
    if (g_window == w) g_window = NULL;
    pthread_mutex_lock(&g_touch.lock);
    g_touch.grabbed = 0;
    pthread_mutex_unlock(&g_touch.lock);
    free(w);
}

GLFW_EXPORT void glfwShowWindow(GLFWwindow *w) { (void) w; }

GLFW_EXPORT void glfwGetFramebufferSize(GLFWwindow *w, int *width, int *height) {
    if (!w) return;
    if (width) *width = w->width;
    if (height) *height = w->height;
}

GLFW_EXPORT void glfwGetWindowSize(GLFWwindow *w, int *width, int *height) {
    if (!w) return;
    if (width) *width = w->logical_width;
    if (height) *height = w->logical_height;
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

/* Lightweight 5-second frame pacing diagnostics for the LWJGL 3 render thread. */
static uint64_t perf_now_ns(void) {
    struct timespec now;
    clock_gettime(CLOCK_MONOTONIC, &now);
    return (uint64_t) now.tv_sec * 1000000000ULL + (uint64_t) now.tv_nsec;
}

static uint64_t perf_window_start_ns;
static uint64_t perf_previous_frame_ns;
static uint64_t perf_frames;
static uint64_t perf_interval_count;
static uint64_t perf_interval_total_ns;
static uint64_t perf_interval_max_ns;
static uint64_t perf_swap_total_ns;
static uint64_t perf_swap_max_ns;
static uint64_t perf_previous_swap_end_ns;
static uint64_t perf_between_swap_total_ns;
static uint64_t perf_between_swap_max_ns;
/* Sampled on the render thread only; never query GL from Android's touch thread. */
static uint64_t perf_touch_motion_events;
static uint64_t perf_touch_button_events;
static uint64_t perf_last_touch_ns;
static int perf_have_gl_state;
static GLint perf_previous_viewport[4];
static GLint perf_previous_framebuffer = -1;
static GLint perf_previous_blend_enabled = -1;
static GLint perf_previous_blend_factors[4];
static GLint perf_previous_scissor_enabled = -1;
static GLint perf_previous_min_filter = -1;
static GLint perf_previous_mag_filter = -1;
static GLint perf_previous_active_texture = -1;
static int perf_previous_native_width = -1;
static int perf_previous_native_height = -1;
static int perf_previous_egl_width = -1;
static int perf_previous_egl_height = -1;

static void record_frame_metrics(GLFWwindow *w, uint64_t frame_start_ns, uint64_t swap_start_ns, uint64_t swap_end_ns) {
    uint64_t swap_ns = swap_end_ns >= swap_start_ns ? swap_end_ns - swap_start_ns : 0;
    if (perf_window_start_ns == 0) {
        perf_window_start_ns = frame_start_ns;
        perf_previous_frame_ns = frame_start_ns;
    }

    uint64_t frame_gap_ns = frame_start_ns >= perf_previous_frame_ns
            ? frame_start_ns - perf_previous_frame_ns : 0;
    perf_previous_frame_ns = frame_start_ns;

    /* Time between eglSwapBuffers returning and the next swap call. Includes
     * render/client work and scheduler waits; it is not pure CPU execution time. */
    uint64_t between_swap_ns = perf_previous_swap_end_ns > 0
            && swap_start_ns >= perf_previous_swap_end_ns
            ? swap_start_ns - perf_previous_swap_end_ns : 0;
    perf_between_swap_total_ns += between_swap_ns;
    if (between_swap_ns > perf_between_swap_max_ns)
        perf_between_swap_max_ns = between_swap_ns;
    perf_previous_swap_end_ns = swap_end_ns;
    perf_frames++;
    if (frame_gap_ns > 0) {
        perf_interval_count++;
        perf_interval_total_ns += frame_gap_ns;
        if (frame_gap_ns > perf_interval_max_ns) perf_interval_max_ns = frame_gap_ns;
    }
    perf_swap_total_ns += swap_ns;
    if (swap_ns > perf_swap_max_ns) perf_swap_max_ns = swap_ns;

    uint64_t elapsed_ns = frame_start_ns - perf_window_start_ns;
    if (elapsed_ns >= 5000000000ULL) {
        double fps = (double) perf_frames * 1000000000.0 / (double) elapsed_ns;
        double avg_frame_ms = perf_interval_count
                ? (double) perf_interval_total_ns / (double) perf_interval_count / 1000000.0 : 0.0;
        double avg_swap_ms = perf_frames
                ? (double) perf_swap_total_ns / (double) perf_frames / 1000000.0 : 0.0;
        double avg_between_swap_ms = perf_interval_count
                ? (double) perf_between_swap_total_ns
                    / (double) perf_interval_count / 1000000.0 : 0.0;
        uint64_t touch_moves = perf_touch_motion_events;
        uint64_t touch_buttons = perf_touch_button_events;
        long long touch_age_ms = perf_last_touch_ns
                ? (long long)((perf_now_ns() - perf_last_touch_ns) / 1000000ULL) : -1LL;

        int native_width = w && w->win ? ANativeWindow_getWidth(w->win) : -1;
        int native_height = w && w->win ? ANativeWindow_getHeight(w->win) : -1;
        EGLint egl_width = -1, egl_height = -1;
        if (w && w->surf != EGL_NO_SURFACE) {
            eglQuerySurface(g_dpy, w->surf, EGL_WIDTH, &egl_width);
            eglQuerySurface(g_dpy, w->surf, EGL_HEIGHT, &egl_height);
        }

        GLint viewport[4] = {-1, -1, -1, -1};
        GLint framebuffer = -1;
        GLint blend_enabled = -1;
        GLint blend_factors[4] = {-1, -1, -1, -1};
        GLint scissor_enabled = -1;
        GLint scissor_box[4] = {-1, -1, -1, -1};
        GLint active_texture = -1, texture_2d = -1;
        GLint min_filter = -1, mag_filter = -1;
        int has_current_context = w && eglGetCurrentContext() == w->ctx;
        if (has_current_context) {
            glGetIntegerv(GL_VIEWPORT, viewport);
            glGetIntegerv(GL_FRAMEBUFFER_BINDING, &framebuffer);
            blend_enabled = glIsEnabled(GL_BLEND) ? 1 : 0;
            glGetIntegerv(GL_BLEND_SRC_RGB, &blend_factors[0]);
            glGetIntegerv(GL_BLEND_DST_RGB, &blend_factors[1]);
            glGetIntegerv(GL_BLEND_SRC_ALPHA, &blend_factors[2]);
            glGetIntegerv(GL_BLEND_DST_ALPHA, &blend_factors[3]);
            scissor_enabled = glIsEnabled(GL_SCISSOR_TEST) ? 1 : 0;
            glGetIntegerv(GL_SCISSOR_BOX, scissor_box);
            glGetIntegerv(GL_ACTIVE_TEXTURE, &active_texture);
            glGetIntegerv(GL_TEXTURE_BINDING_2D, &texture_2d);
            if (texture_2d != 0) {
                glGetTexParameteriv(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, &min_filter);
                glGetTexParameteriv(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, &mag_filter);
            }
        }

        unsigned state_changes = 0;
        if (perf_have_gl_state) {
            if (memcmp(viewport, perf_previous_viewport, sizeof(viewport)) != 0)
                state_changes |= 1U;
            if (framebuffer != perf_previous_framebuffer)
                state_changes |= 2U;
            if (blend_enabled != perf_previous_blend_enabled
                    || memcmp(blend_factors, perf_previous_blend_factors,
                              sizeof(blend_factors)) != 0)
                state_changes |= 4U;
            if (scissor_enabled != perf_previous_scissor_enabled)
                state_changes |= 8U;
            if (native_width != perf_previous_native_width
                    || native_height != perf_previous_native_height
                    || egl_width != perf_previous_egl_width
                    || egl_height != perf_previous_egl_height)
                state_changes |= 16U;
            if (min_filter != perf_previous_min_filter
                    || mag_filter != perf_previous_mag_filter
                    || active_texture != perf_previous_active_texture)
                state_changes |= 32U;
        }
        memcpy(perf_previous_viewport, viewport, sizeof(viewport));
        memcpy(perf_previous_blend_factors, blend_factors, sizeof(blend_factors));
        perf_previous_framebuffer = framebuffer;
        perf_previous_blend_enabled = blend_enabled;
        perf_previous_scissor_enabled = scissor_enabled;
        perf_previous_min_filter = min_filter;
        perf_previous_mag_filter = mag_filter;
        perf_previous_active_texture = active_texture;
        perf_previous_native_width = native_width;
        perf_previous_native_height = native_height;
        perf_previous_egl_width = egl_width;
        perf_previous_egl_height = egl_height;
        perf_have_gl_state = 1;

        fprintf(stderr,
                "[LITEJAVA_PERF] LWJGL3 frame stats: fps=%.1f avgFrame=%.2fms "
                "maxFrameGap=%.2fms avgBetweenSwap=%.2fms maxBetweenSwap=%.2fms "
                "avgEglSwap=%.2fms maxEglSwap=%.2fms "
                "touchMove=%llu touchButton=%llu touchAgeMs=%lld\n",
                fps, avg_frame_ms, (double) perf_interval_max_ns / 1000000.0,
                avg_between_swap_ms, (double) perf_between_swap_max_ns / 1000000.0,
                avg_swap_ms, (double) perf_swap_max_ns / 1000000.0,
                (unsigned long long)touch_moves, (unsigned long long)touch_buttons,
                touch_age_ms);
        fflush(stderr);
        __android_log_print(ANDROID_LOG_INFO, "litejava-perf",
                "LWJGL3 frame stats: fps=%.1f avgFrame=%.2fms maxFrameGap=%.2fms "
                "avgBetweenSwap=%.2fms maxBetweenSwap=%.2fms "
                "avgEglSwap=%.2fms maxEglSwap=%.2fms touchMove=%llu touchButton=%llu "
                "touchAgeMs=%lld",
                fps, avg_frame_ms, (double) perf_interval_max_ns / 1000000.0,
                avg_between_swap_ms, (double) perf_between_swap_max_ns / 1000000.0,
                avg_swap_ms, (double) perf_swap_max_ns / 1000000.0,
                (unsigned long long)touch_moves, (unsigned long long)touch_buttons,
                touch_age_ms);
        __android_log_print(ANDROID_LOG_INFO, "litejava-render",
                "GL_STATE current=%d native=%dx%d cached=%dx%d egl=%dx%d "
                "viewport=%d,%d,%d,%d fbo=%d blend=%d factors=%d,%d,%d,%d "
                "scissor=%d box=%d,%d,%d,%d activeTex=0x%x texture2D=%d "
                "minFilter=0x%x magFilter=0x%x stateChanges=0x%x surfaceVsCache=%d",
                has_current_context, native_width, native_height,
                w ? w->width : -1, w ? w->height : -1, egl_width, egl_height,
                viewport[0], viewport[1], viewport[2], viewport[3], framebuffer,
                blend_enabled, blend_factors[0], blend_factors[1],
                blend_factors[2], blend_factors[3], scissor_enabled,
                scissor_box[0], scissor_box[1], scissor_box[2], scissor_box[3],
                active_texture, texture_2d, min_filter, mag_filter, state_changes,
                (native_width != (w ? w->width : -1)
                 || native_height != (w ? w->height : -1)));

        perf_touch_motion_events = 0;
        perf_touch_button_events = 0;

        perf_window_start_ns = frame_start_ns;
        perf_frames = 0;
        perf_interval_count = 0;
        perf_interval_total_ns = 0;
        perf_interval_max_ns = 0;
        perf_swap_total_ns = 0;
        perf_swap_max_ns = 0;
        perf_between_swap_total_ns = 0;
        perf_between_swap_max_ns = 0;
    }
}

GLFW_EXPORT void glfwSwapBuffers(GLFWwindow *w) {
    if (w == NULL) return;
    uint64_t frame_start_ns = perf_now_ns();
    uint64_t swap_start_ns = perf_now_ns();
    EGLBoolean swapped = eglSwapBuffers(g_dpy, w->surf);
    uint64_t swap_end_ns = perf_now_ns();
    if (!swapped) log_egl_error("eglSwapBuffers");
    record_frame_metrics(w, frame_start_ns, swap_start_ns, swap_end_ns);
}

GLFW_EXPORT void glfwSwapInterval(int interval) {
    if (!eglSwapInterval(g_dpy, interval)) {
        log_egl_error("eglSwapInterval");
    } else {
        __android_log_print(ANDROID_LOG_INFO, "litejava-glfw",
                            "EGL swap interval requested: %d", interval);
    }
}

GLFW_EXPORT void glfwSetInputMode(GLFWwindow *w, int mode, int value) {
    if (w == NULL) return;
    if (mode == GLFW_CURSOR) {
        if (value != GLFW_CURSOR_NORMAL && value != GLFW_CURSOR_HIDDEN
                && value != GLFW_CURSOR_DISABLED) return;
        w->cursor_mode = value;
        pthread_mutex_lock(&g_touch.lock);
        g_touch.grabbed = value == GLFW_CURSOR_DISABLED ? 1 : 0;
        pthread_mutex_unlock(&g_touch.lock);
        __android_log_print(ANDROID_LOG_INFO, "litejava-glfw",
                            "Cursor mode changed: %s",
                            value == GLFW_CURSOR_DISABLED ? "disabled/grabbed" : "normal");
    }
}

GLFW_EXPORT int glfwGetInputMode(GLFWwindow *w, int mode) {
    if (w == NULL) return 0;
    if (mode == GLFW_CURSOR) return w->cursor_mode;
    return 0;
}

GLFW_EXPORT void glfwSetCursorPos(GLFWwindow *w, double x, double y) {
    if (w == NULL) return;
    w->cursor_x = x;
    w->cursor_y = y;
    /* Keep the launcher's relative-touch cursor in sync with GLFW warps. */
    if (w->cursor_mode == GLFW_CURSOR_DISABLED) {
        pthread_mutex_lock(&g_touch.lock);
        g_touch.vx = (int) x;
        g_touch.vy = (int) y;
        pthread_mutex_unlock(&g_touch.lock);
    }
}

GLFW_EXPORT void glfwGetCursorPos(GLFWwindow *w, double *x, double *y) {
    if (w == NULL) return;
    if (x != NULL) *x = w->cursor_x;
    if (y != NULL) *y = w->cursor_y;
}

GLFW_EXPORT int glfwGetKey(GLFWwindow *w, int key) {
    if (w == NULL || key < 0 || key >= (int) sizeof(w->keys)) return GLFW_RELEASE;
    return w->keys[key] ? GLFW_PRESS : GLFW_RELEASE;
}

GLFW_EXPORT int glfwGetMouseButton(GLFWwindow *w, int button) {
    if (w == NULL || button < 0 || button >= (int) sizeof(w->mouse_buttons))
        return GLFW_RELEASE;
    return w->mouse_buttons[button] ? GLFW_PRESS : GLFW_RELEASE;
}

GLFW_EXPORT int glfwGetWindowAttrib(GLFWwindow *w, int attrib) {
    if (w == NULL) return GLFW_FALSE;
    if (attrib == GLFW_FOCUSED) return w->focused ? GLFW_TRUE : GLFW_FALSE;
    if (attrib == GLFW_VISIBLE) return GLFW_TRUE;
    if (attrib == GLFW_RESIZABLE || attrib == GLFW_DECORATED) return GLFW_FALSE;
    return GLFW_FALSE;
}

GLFW_EXPORT GLFWcursorposfun glfwSetCursorPosCallback(
        GLFWwindow *w, GLFWcursorposfun callback) {
    if (w == NULL) return NULL;
    GLFWcursorposfun previous = w->cursor_pos_callback;
    w->cursor_pos_callback = callback;
    return previous;
}

GLFW_EXPORT GLFWmousebuttonfun glfwSetMouseButtonCallback(
        GLFWwindow *w, GLFWmousebuttonfun callback) {
    if (w == NULL) return NULL;
    GLFWmousebuttonfun previous = w->mouse_button_callback;
    w->mouse_button_callback = callback;
    return previous;
}

GLFW_EXPORT GLFWkeyfun glfwSetKeyCallback(GLFWwindow *w, GLFWkeyfun callback) {
    if (w == NULL) return NULL;
    GLFWkeyfun previous = w->key_callback;
    w->key_callback = callback;
    return previous;
}

GLFW_EXPORT GLFWscrollfun glfwSetScrollCallback(GLFWwindow *w, GLFWscrollfun callback) {
    if (w == NULL) return NULL;
    GLFWscrollfun previous = w->scroll_callback;
    w->scroll_callback = callback;
    return previous;
}

GLFW_EXPORT GLFWwindowfocusfun glfwSetWindowFocusCallback(
        GLFWwindow *w, GLFWwindowfocusfun callback) {
    if (w == NULL) return NULL;
    GLFWwindowfocusfun previous = w->focus_callback;
    w->focus_callback = callback;
    return previous;
}

GLFW_EXPORT GLFWwindowsizefun glfwSetWindowSizeCallback(
        GLFWwindow *w, GLFWwindowsizefun callback) {
    if (w == NULL) return NULL;
    GLFWwindowsizefun previous = w->window_size_callback;
    w->window_size_callback = callback;
    return previous;
}

GLFW_EXPORT GLFWwindowsizefun glfwSetFramebufferSizeCallback(
        GLFWwindow *w, GLFWwindowsizefun callback) {
    if (w == NULL) return NULL;
    GLFWwindowsizefun previous = w->framebuffer_size_callback;
    w->framebuffer_size_callback = callback;
    return previous;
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

static int x11_key_to_glfw(int code) {
    switch (code) {
        case 9: return 256;                 /* Escape */
        case 10: return 49; case 11: return 50; case 12: return 51;
        case 13: return 52; case 14: return 53; case 15: return 54;
        case 16: return 55; case 17: return 56; case 18: return 57;
        case 19: return 48; case 20: return 45; case 21: return 61;
        case 22: return 259; case 23: return 258;
        case 24: return 81; case 25: return 87; case 26: return 69;
        case 27: return 82; case 28: return 84; case 29: return 89;
        case 30: return 85; case 31: return 73; case 32: return 79;
        case 33: return 80; case 34: return 91; case 35: return 93;
        case 36: return 257; case 37: return 341;
        case 38: return 65; case 39: return 83; case 40: return 68;
        case 41: return 70; case 42: return 71; case 43: return 72;
        case 44: return 74; case 45: return 75; case 46: return 76;
        case 47: return 59; case 48: return 39; case 49: return 96;
        case 50: return 340; case 51: return 92;
        case 52: return 90; case 53: return 88; case 54: return 67;
        case 55: return 86; case 56: return 66; case 57: return 78;
        case 58: return 77; case 59: return 44; case 60: return 46;
        case 61: return 47; case 62: return 344; case 64: return 342;
        case 65: return 32; case 66: return 280;
        case 67: return 290; case 68: return 291; case 69: return 292;
        case 70: return 293; case 71: return 294; case 72: return 295;
        case 73: return 296; case 74: return 297; case 75: return 298;
        case 76: return 299; case 77: return 282; case 78: return 281;
        case 79: return 327; case 80: return 328; case 81: return 329;
        case 82: return 333; case 83: return 324; case 84: return 325;
        case 85: return 326; case 86: return 334; case 87: return 321;
        case 88: return 322; case 89: return 323; case 90: return 320;
        case 91: return 330; case 95: return 300; case 96: return 301;
        case 97: return 335; case 98: return 345; case 100: return 346;
        case 102: return 268; case 103: return 265; case 104: return 266;
        case 105: return 263; case 106: return 262; case 107: return 269;
        case 108: return 264; case 109: return 267; case 110: return 260;
        case 111: return 261; case 118: return 284; case 127: return 348;
        default: return GLFW_KEY_UNKNOWN;
    }
}

static int current_modifiers(const GLFWwindow *w) {
    if (w == NULL) return 0;
    int mods = 0;
    if (w->keys[340] || w->keys[344]) mods |= 0x0001; /* GLFW_MOD_SHIFT */
    if (w->keys[341] || w->keys[345]) mods |= 0x0002; /* GLFW_MOD_CONTROL */
    if (w->keys[342] || w->keys[346]) mods |= 0x0004; /* GLFW_MOD_ALT */
    if (w->keys[343] || w->keys[347]) mods |= 0x0008; /* GLFW_MOD_SUPER */
    if (w->keys[280]) mods |= 0x0010;                 /* GLFW_MOD_CAPS_LOCK */
    return mods;
}

static void dispatch_touch_event(GLFWwindow *w, const touch_xevent_t *event) {
    if (w == NULL || event == NULL) return;

    if (event->type == 6) {
        perf_touch_motion_events++;
        perf_last_touch_ns = perf_now_ns();
    } else if (event->type == 4 || event->type == 5) {
        perf_touch_button_events++;
        perf_last_touch_ns = perf_now_ns();
    }

    switch (event->type) {
        case 6: /* MotionNotify */
            w->cursor_x = (double) event->x;
            w->cursor_y = (double) event->y;
            if (w->cursor_pos_callback != NULL)
                w->cursor_pos_callback(w, w->cursor_x, w->cursor_y);
            break;

        case 4: /* ButtonPress */
        case 5: { /* ButtonRelease */
            int button = event->button == 1 ? GLFW_MOUSE_BUTTON_LEFT
                    : event->button == 3 ? GLFW_MOUSE_BUTTON_RIGHT
                    : event->button == 2 ? GLFW_MOUSE_BUTTON_MIDDLE
                    : -1;
            if (button < 0 || button >= (int) sizeof(w->mouse_buttons)) break;
            int action = event->type == 4 ? GLFW_PRESS : GLFW_RELEASE;
            w->mouse_buttons[button] = action == GLFW_PRESS ? 1 : 0;
            if (w->mouse_button_callback != NULL)
                w->mouse_button_callback(w, button, action, current_modifiers(w));
            break;
        }

        case 2: /* KeyPress */
        case 3: { /* KeyRelease */
            int key = x11_key_to_glfw(event->button);
            if (key == GLFW_KEY_UNKNOWN || key < 0 || key >= (int) sizeof(w->keys)) break;
            int action = event->type == 2 ? GLFW_PRESS : GLFW_RELEASE;
            w->keys[key] = action == GLFW_PRESS ? 1 : 0;
            if (w->key_callback != NULL)
                w->key_callback(w, key, event->button - 8, action, current_modifiers(w));
            break;
        }

        case 9: /* FocusIn */
            w->focused = GLFW_TRUE;
            if (w->focus_callback != NULL) w->focus_callback(w, GLFW_TRUE);
            break;

        case 10: /* FocusOut */
            w->focused = GLFW_FALSE;
            memset(w->keys, 0, sizeof(w->keys));
            memset(w->mouse_buttons, 0, sizeof(w->mouse_buttons));
            if (w->focus_callback != NULL) w->focus_callback(w, GLFW_FALSE);
            break;

        default:
            break;
    }
}

GLFW_EXPORT void glfwPollEvents(void) {
    GLFWwindow *w = g_current != NULL ? g_current : g_window;
    if (w == NULL) return;

    touch_xevent_t pending[TOUCH_QUEUE_CAP];
    unsigned count = 0;

    pthread_mutex_lock(&g_touch.lock);
    count = g_touch.count;
    if (count > TOUCH_QUEUE_CAP) count = TOUCH_QUEUE_CAP;
    for (unsigned i = 0; i < count; i++) {
        unsigned index = (g_touch.head + i) % TOUCH_QUEUE_CAP;
        pending[i] = g_touch.ev[index];
    }
    g_touch.head = (g_touch.head + count) % TOUCH_QUEUE_CAP;
    g_touch.count -= count;
    pthread_mutex_unlock(&g_touch.lock);

    for (unsigned i = 0; i < count; i++) dispatch_touch_event(w, &pending[i]);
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
GLFW_EXPORT void *glfwGetGamepadName(void) { return NULL; }
GLFW_EXPORT void *glfwGetGamepadState(void) { return NULL; }
GLFW_EXPORT void *glfwGetGammaRamp(void) { return NULL; }
GLFW_EXPORT void *glfwGetJoystickAxes(void) { return NULL; }
GLFW_EXPORT void *glfwGetJoystickButtons(void) { return NULL; }
GLFW_EXPORT void *glfwGetJoystickGUID(void) { return NULL; }
GLFW_EXPORT void *glfwGetJoystickHats(void) { return NULL; }
GLFW_EXPORT void *glfwGetJoystickName(void) { return NULL; }
GLFW_EXPORT void *glfwGetJoystickUserPointer(void) { return NULL; }
GLFW_EXPORT void *glfwGetKeyName(void) { return NULL; }
GLFW_EXPORT void *glfwGetKeyScancode(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitorContentScale(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitorName(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitorPhysicalSize(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitorPos(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitorUserPointer(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitorWorkarea(void) { return NULL; }
GLFW_EXPORT void *glfwGetMonitors(void) { return NULL; }
GLFW_EXPORT void *glfwGetPlatform(void) { return NULL; }
GLFW_EXPORT void *glfwGetPrimaryMonitor(void) { return NULL; }
GLFW_EXPORT void *glfwGetTimerFrequency(void) { return NULL; }
GLFW_EXPORT void *glfwGetTimerValue(void) { return NULL; }
GLFW_EXPORT void *glfwGetVersion(void) { return NULL; }
GLFW_EXPORT void *glfwGetVersionString(void) { return NULL; }
GLFW_EXPORT void *glfwGetVideoMode(void) { return NULL; }
GLFW_EXPORT void *glfwGetVideoModes(void) { return NULL; }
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
GLFW_EXPORT void *glfwSetDropCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetErrorCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetGamma(void) { return NULL; }
GLFW_EXPORT void *glfwSetGammaRamp(void) { return NULL; }
GLFW_EXPORT void *glfwSetJoystickCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetJoystickUserPointer(void) { return NULL; }
GLFW_EXPORT void *glfwSetMonitorCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetMonitorUserPointer(void) { return NULL; }
GLFW_EXPORT void *glfwSetTime(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowAspectRatio(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowAttrib(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowCloseCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowIcon(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowIconifyCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowMaximizeCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowMonitor(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowOpacity(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowPos(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowPosCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowRefreshCallback(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowSize(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowSizeLimits(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowTitle(void) { return NULL; }
GLFW_EXPORT void *glfwSetWindowUserPointer(void) { return NULL; }
GLFW_EXPORT void *glfwUpdateGamepadMappings(void) { return NULL; }
GLFW_EXPORT void *glfwWaitEvents(void) { return NULL; }
GLFW_EXPORT void *glfwWaitEventsTimeout(void) { return NULL; }
GLFW_EXPORT void *glfwWindowHintString(void) { return NULL; }
