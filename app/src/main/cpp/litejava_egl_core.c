#include <stdio.h>
#include <string.h>
#include <dlfcn.h>
#include <EGL/egl.h>
#include <android/log.h>
#include <android/native_window.h>

#include "litejava_egl.h"
#include "liteperf.h"

extern ANativeWindow *litejava_acquire_window(void);
extern void litejava_release_window(ANativeWindow *window);

#define TAG "litejava-egl"
#define LOG(...) do { \
    fprintf(stderr, "[litejava-egl] " __VA_ARGS__); \
    fputc('\n', stderr); fflush(stderr); \
    __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__); \
} while (0)

static EGLDisplay g_dpy = EGL_NO_DISPLAY;
static EGLConfig g_cfg = NULL;
static EGLSurface g_surf = EGL_NO_SURFACE;
static EGLContext g_ctx = EGL_NO_CONTEXT;
static ANativeWindow *g_surf_win = NULL;
static char g_msg[256] = "EGL لم يبدأ بعد";

static const char *error_name(EGLint e) {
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
        case EGL_BAD_NATIVE_WINDOW: return "EGL_BAD_NATIVE_WINDOW";
        case EGL_BAD_PARAMETER: return "EGL_BAD_PARAMETER";
        case EGL_BAD_SURFACE: return "EGL_BAD_SURFACE";
        case EGL_CONTEXT_LOST: return "EGL_CONTEXT_LOST";
        default: return "EGL_UNKNOWN";
    }
}

static int fail(const char *operation) {
    EGLint e = eglGetError();
    snprintf(g_msg, sizeof(g_msg), "%s (%s 0x%x)",
             operation, error_name(e), (unsigned)e);
    LOG("%s", g_msg);
    return 0;
}

const char *litejava_egl_last_error(void) {
    return g_msg;
}

static int choose_config(void) {
    static const EGLint formats[][6] = {
        {8, 8, 8, 8, 24, 8},
        {8, 8, 8, 8, 24, 0},
        {8, 8, 8, 8, 16, 0},
        {8, 8, 8, 0, 24, 8},
        {8, 8, 8, 0, 24, 0},
        {8, 8, 8, 0, 16, 0},
        {5, 6, 5, 0, 16, 0}
    };

    for (unsigned i = 0; i < sizeof(formats) / sizeof(formats[0]); i++) {
        const EGLint attr[] = {
            EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL_RED_SIZE, formats[i][0],
            EGL_GREEN_SIZE, formats[i][1],
            EGL_BLUE_SIZE, formats[i][2],
            EGL_ALPHA_SIZE, formats[i][3],
            EGL_DEPTH_SIZE, formats[i][4],
            EGL_STENCIL_SIZE, formats[i][5],
            EGL_NONE
        };

        EGLConfig cfg = NULL;
        EGLint count = 0;
        if (eglChooseConfig(g_dpy, attr, &cfg, 1, &count) && count > 0) {
            g_cfg = cfg;
            LOG("EGL config selected: rgba=%d%d%d%d depth=%d stencil=%d",
                formats[i][0], formats[i][1], formats[i][2],
                formats[i][3], formats[i][4], formats[i][5]);
            return 1;
        }
    }

    return fail("eglChooseConfig failed");
}

/* g_surf_win owns one ANativeWindow reference while the surface exists. */
static int replace_surface(ANativeWindow *new_window) {
    if (g_surf != EGL_NO_SURFACE) {
        if (eglGetCurrentContext() == g_ctx) {
            eglMakeCurrent(g_dpy, EGL_NO_SURFACE,
                           EGL_NO_SURFACE, EGL_NO_CONTEXT);
        }
        eglDestroySurface(g_dpy, g_surf);
        g_surf = EGL_NO_SURFACE;
    }

    if (g_surf_win != NULL) {
        litejava_release_window(g_surf_win);
        g_surf_win = NULL;
    }

    EGLint format = 0;
    if (eglGetConfigAttrib(g_dpy, g_cfg, EGL_NATIVE_VISUAL_ID, &format)) {
        ANativeWindow_setBuffersGeometry(new_window, 0, 0, format);
    }

    EGLSurface surface = eglCreateWindowSurface(
        g_dpy, g_cfg, (EGLNativeWindowType)new_window, NULL);

    if (surface == EGL_NO_SURFACE) {
        litejava_release_window(new_window);
        return fail("eglCreateWindowSurface failed");
    }

    g_surf = surface;
    g_surf_win = new_window;

    EGLint width = 0, height = 0;
    eglQuerySurface(g_dpy, g_surf, EGL_WIDTH, &width);
    eglQuerySurface(g_dpy, g_surf, EGL_HEIGHT, &height);
    LOG("EGL surface created: %dx%d", width, height);
    return 1;
}

static int ensure_egl(void) {
    ANativeWindow *window = litejava_acquire_window();
    if (window == NULL) {
        snprintf(g_msg, sizeof(g_msg), "Android window is unavailable");
        LOG("%s", g_msg);

        /* Detach and release the old surface on the EGL calling thread. */
        if (g_dpy != EGL_NO_DISPLAY && g_surf != EGL_NO_SURFACE) {
            if (g_ctx != EGL_NO_CONTEXT &&
                eglGetCurrentContext() == g_ctx) {
                eglMakeCurrent(g_dpy, EGL_NO_SURFACE,
                               EGL_NO_SURFACE, EGL_NO_CONTEXT);
            }

            eglDestroySurface(g_dpy, g_surf);
            g_surf = EGL_NO_SURFACE;
        }

        if (g_surf_win != NULL) {
            litejava_release_window(g_surf_win);
            g_surf_win = NULL;
        }

        return 0;
    }

    if (g_dpy == EGL_NO_DISPLAY) {
        g_dpy = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (g_dpy == EGL_NO_DISPLAY) {
            litejava_release_window(window);
            return fail("eglGetDisplay failed");
        }

        EGLint major = 0, minor = 0;
        if (!eglInitialize(g_dpy, &major, &minor)) {
            g_dpy = EGL_NO_DISPLAY;
            litejava_release_window(window);
            return fail("eglInitialize failed");
        }

        const char *vendor = eglQueryString(g_dpy, EGL_VENDOR);
        LOG("EGL %d.%d initialized, vendor=%s",
            major, minor, vendor ? vendor : "?");
    }

    if (g_cfg == NULL && !choose_config()) {
        litejava_release_window(window);
        return 0;
    }

    if (g_ctx == EGL_NO_CONTEXT) {
        const EGLint attrs[] = {
            EGL_CONTEXT_CLIENT_VERSION, 2,
            EGL_NONE
        };
        g_ctx = eglCreateContext(g_dpy, g_cfg, EGL_NO_CONTEXT, attrs);
        if (g_ctx == EGL_NO_CONTEXT) {
            litejava_release_window(window);
            return fail("eglCreateContext failed");
        }
        LOG("EGL ES2 context created");
    }

    if (g_surf == EGL_NO_SURFACE || g_surf_win != window) {
        if (!replace_surface(window)) return 0;
    } else {
        /* The surface already owns its own reference. */
        litejava_release_window(window);
    }

    return 1;
}

int litejava_egl_get_width(void) {
    ANativeWindow *w = litejava_acquire_window();
    if (w == NULL) return 0;
    int width = ANativeWindow_getWidth(w);
    litejava_release_window(w);
    return width;
}

int litejava_egl_get_height(void) {
    ANativeWindow *w = litejava_acquire_window();
    if (w == NULL) return 0;
    int height = ANativeWindow_getHeight(w);
    litejava_release_window(w);
    return height;
}

int litejava_egl_make_current(void) {
    if (!ensure_egl()) return 0;
    if (!eglMakeCurrent(g_dpy, g_surf, g_surf, g_ctx))
        return fail("eglMakeCurrent failed");

    static int logged = 0;
    if (!logged) {
        void *lib = dlopen("libGLESv2.so", RTLD_NOW | RTLD_LOCAL);
        if (lib != NULL) {
            typedef const unsigned char *(*get_string_fn)(unsigned int);
            get_string_fn get_string =
                (get_string_fn)dlsym(lib, "glGetString");
            if (get_string != NULL) {
                LOG("GLES vendor=%s renderer=%s version=%s",
                    get_string(0x1F00) ? (const char *)get_string(0x1F00) : "?",
                    get_string(0x1F01) ? (const char *)get_string(0x1F01) : "?",
                    get_string(0x1F02) ? (const char *)get_string(0x1F02) : "?");
                logged = 1;
            }
        }
    }
    return 1;
}

void litejava_egl_release_current(void) {
    if (g_dpy != EGL_NO_DISPLAY)
        eglMakeCurrent(g_dpy, EGL_NO_SURFACE,
                       EGL_NO_SURFACE, EGL_NO_CONTEXT);
}

void litejava_egl_swap_buffers(void) {
    if (!ensure_egl()) return;

    if (eglGetCurrentContext() != g_ctx &&
        !eglMakeCurrent(g_dpy, g_surf, g_surf, g_ctx)) {
        fail("eglMakeCurrent before swap failed");
        return;
    }

    if (!eglSwapBuffers(g_dpy, g_surf))
        fail("eglSwapBuffers failed");
    else
        lp_frame_tick();
}

int litejava_egl_is_current(void) {
    return g_ctx != EGL_NO_CONTEXT &&
           eglGetCurrentContext() == g_ctx;
}

void litejava_egl_destroy(void) {
    if (g_dpy != EGL_NO_DISPLAY) {
        eglMakeCurrent(g_dpy, EGL_NO_SURFACE,
                       EGL_NO_SURFACE, EGL_NO_CONTEXT);

        if (g_surf != EGL_NO_SURFACE) {
            eglDestroySurface(g_dpy, g_surf);
            g_surf = EGL_NO_SURFACE;
        }

        if (g_ctx != EGL_NO_CONTEXT) {
            eglDestroyContext(g_dpy, g_ctx);
            g_ctx = EGL_NO_CONTEXT;
        }
    }

    if (g_surf_win != NULL) {
        litejava_release_window(g_surf_win);
        g_surf_win = NULL;
    }

    /* Keep the display initialized, as the previous LWJGL2 code did. */
}

void litejava_egl_set_swap_interval(int interval) {
    if (g_dpy != EGL_NO_DISPLAY)
        eglSwapInterval(g_dpy, interval);
}
