/*
 * SDL3 EGL compatibility proxy for Android.
 *
 * SDL 3.4.x resolves EGL entry points from SDL_EGL_LIBRARY. This proxy keeps
 * the system libEGL implementation as the owner of all EGL objects, while
 * normalizing only GLES config/context requests that older Android EGL
 * implementations reject.
 */
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <android/log.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdarg.h>
#include <stdlib.h>
#include <string.h>

#define TAG "LiteJava-SDL-EGL"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

/* Mirror critical EGL diagnostics to stderr so they are retained in jvm.log. */
static void trace_egl(const char *format, ...) {
    char message[768];
    va_list args;
    va_start(args, format);
    vsnprintf(message, sizeof(message), format, args);
    va_end(args);
    LOGI("%s", message);
    fprintf(stderr, "[LiteJava-SDL-EGL] %s\n", message);
    fflush(stderr);
}

#ifndef EGL_GL_COLORSPACE_KHR
#define EGL_GL_COLORSPACE_KHR 0x309D
#endif
#ifndef EGL_GL_COLORSPACE_LINEAR_KHR
#define EGL_GL_COLORSPACE_LINEAR_KHR 0x308A
#endif
#ifndef EGL_CONTEXT_MAJOR_VERSION_KHR
#define EGL_CONTEXT_MAJOR_VERSION_KHR 0x3098
#endif
#ifndef EGL_CONTEXT_MINOR_VERSION_KHR
#define EGL_CONTEXT_MINOR_VERSION_KHR 0x30FB
#endif

typedef EGLBoolean (EGLAPIENTRYP PFN_LITE_EGL_CHOOSE_CONFIG)(
        EGLDisplay, const EGLint *, EGLConfig *, EGLint, EGLint *);
typedef EGLContext (EGLAPIENTRYP PFN_LITE_EGL_CREATE_CONTEXT)(
        EGLDisplay, EGLConfig, EGLContext, const EGLint *);
typedef __eglMustCastToProperFunctionPointerType (EGLAPIENTRYP PFN_LITE_EGL_GET_PROC_ADDRESS)(
        const char *);
typedef EGLBoolean (EGLAPIENTRYP PFN_LITE_EGL_BIND_API)(EGLenum);
typedef EGLenum (EGLAPIENTRYP PFN_LITE_EGL_QUERY_API)(void);
typedef EGLBoolean (EGLAPIENTRYP PFN_LITE_EGL_MAKE_CURRENT)(
        EGLDisplay, EGLSurface, EGLSurface, EGLContext);
typedef EGLContext (EGLAPIENTRYP PFN_LITE_EGL_GET_CURRENT_CONTEXT)(void);
typedef EGLSurface (EGLAPIENTRYP PFN_LITE_EGL_CREATE_WINDOW_SURFACE)(
        EGLDisplay, EGLConfig, EGLNativeWindowType, const EGLint *);

static pthread_once_t g_resolve_once = PTHREAD_ONCE_INIT;
static pthread_once_t g_gl_resolve_once = PTHREAD_ONCE_INIT;
static void *g_system_egl;
static void *g_gl_library;
static pthread_mutex_t g_context_log_mutex = PTHREAD_MUTEX_INITIALIZER;
static int g_context_logged;
static PFN_LITE_EGL_CHOOSE_CONFIG g_real_choose_config;
static PFN_LITE_EGL_CREATE_CONTEXT g_real_create_context;
static PFN_LITE_EGL_GET_PROC_ADDRESS g_real_get_proc_address;
static PFN_LITE_EGL_BIND_API g_real_bind_api;
static PFN_LITE_EGL_QUERY_API g_real_query_api;
static PFN_LITE_EGL_MAKE_CURRENT g_real_make_current;
static PFN_LITE_EGL_GET_CURRENT_CONTEXT g_real_get_current_context;

static void resolve_egl_symbols(void) {
    g_system_egl = dlopen("libEGL.so", RTLD_NOW | RTLD_LOCAL);
    if (g_system_egl == NULL) {
        g_system_egl = dlopen("/system/lib64/libEGL.so", RTLD_NOW | RTLD_LOCAL);
    }
    if (g_system_egl == NULL) {
        const char *error = dlerror();
        LOGE("Cannot open system libEGL.so: %s", error != NULL ? error : "unknown");
        return;
    }

    g_real_choose_config = (PFN_LITE_EGL_CHOOSE_CONFIG)
            dlsym(g_system_egl, "eglChooseConfig");
    g_real_create_context = (PFN_LITE_EGL_CREATE_CONTEXT)
            dlsym(g_system_egl, "eglCreateContext");
    g_real_get_proc_address = (PFN_LITE_EGL_GET_PROC_ADDRESS)
            dlsym(g_system_egl, "eglGetProcAddress");
    g_real_bind_api = (PFN_LITE_EGL_BIND_API) dlsym(g_system_egl, "eglBindAPI");
    g_real_query_api = (PFN_LITE_EGL_QUERY_API) dlsym(g_system_egl, "eglQueryAPI");
    g_real_make_current = (PFN_LITE_EGL_MAKE_CURRENT)
            dlsym(g_system_egl, "eglMakeCurrent");
    g_real_get_current_context = (PFN_LITE_EGL_GET_CURRENT_CONTEXT)
            dlsym(g_system_egl, "eglGetCurrentContext");

    if (g_real_choose_config == NULL && g_real_get_proc_address != NULL) {
        g_real_choose_config = (PFN_LITE_EGL_CHOOSE_CONFIG)
                g_real_get_proc_address("eglChooseConfig");
    }
    if (g_real_create_context == NULL && g_real_get_proc_address != NULL) {
        g_real_create_context = (PFN_LITE_EGL_CREATE_CONTEXT)
                g_real_get_proc_address("eglCreateContext");
    }
    if (g_real_bind_api == NULL && g_real_get_proc_address != NULL) {
        g_real_bind_api = (PFN_LITE_EGL_BIND_API) g_real_get_proc_address("eglBindAPI");
    }
    if (g_real_query_api == NULL && g_real_get_proc_address != NULL) {
        g_real_query_api = (PFN_LITE_EGL_QUERY_API) g_real_get_proc_address("eglQueryAPI");
    }
    if (g_real_make_current == NULL && g_real_get_proc_address != NULL) {
        g_real_make_current = (PFN_LITE_EGL_MAKE_CURRENT)
                g_real_get_proc_address("eglMakeCurrent");
    }
    if (g_real_get_current_context == NULL && g_real_get_proc_address != NULL) {
        g_real_get_current_context = (PFN_LITE_EGL_GET_CURRENT_CONTEXT)
                g_real_get_proc_address("eglGetCurrentContext");
    }

    LOGI("System EGL resolved: chooseConfig=%s createContext=%s bindAPI=%s "
         "getProcAddress=%s makeCurrent=%s currentContext=%s",
         g_real_choose_config != NULL ? "yes" : "no",
         g_real_create_context != NULL ? "yes" : "no",
         g_real_bind_api != NULL ? "yes" : "no",
         g_real_get_proc_address != NULL ? "yes" : "no",
         g_real_make_current != NULL ? "yes" : "no",
         g_real_get_current_context != NULL ? "yes" : "no");
}

static bool gles_compat_enabled(void) {
    if (getenv("LITEJAVA_SDL3") == NULL) return false;

    const char *renderer = getenv("LITEJAVA_RENDERER");
    if (renderer == NULL || renderer[0] == '\0') return true;
    if (strstr(renderer, "desktopgl") != NULL) return false;
    if (strncmp(renderer, "gallium_", 8) == 0) return false;
    if (strcmp(renderer, "custom_gallium") == 0 ||
        strcmp(renderer, "vulkan_zink") == 0) return false;
    return strncmp(renderer, "opengles", 8) == 0;
}

static int renderer_es_version(void) {
    const char *value = getenv("LIBGL_ES");
    if (value == NULL || value[0] == '\0') return 3;
    char *end = NULL;
    long version = strtol(value, &end, 0);
    if (end == value || version < 2 || version > 3) return 3;
    return (int) version;
}

/*
 * Some Android EGL implementations reject ES3/desktop renderable bits in
 * eglChooseConfig even though an ES3 context can still be created from the
 * selected config. Retry only after the original request fails.
 */
static bool normalize_choose_config(const EGLint *attributes,
                                    EGLint *normalized, size_t capacity) {
    if (attributes == NULL || capacity < 2) return false;

    bool changed = false;
    size_t out = 0;
    for (size_t in = 0; out + 2 <= capacity; in += 2) {
        EGLint key = attributes[in];
        if (key == EGL_NONE) {
            normalized[out++] = EGL_NONE;
            normalized[out] = 0;
            return changed;
        }
        EGLint value = attributes[in + 1];

        if (key == EGL_RENDERABLE_TYPE &&
            (value & (EGL_OPENGL_ES3_BIT_KHR | EGL_OPENGL_BIT)) != 0 &&
            (value & EGL_OPENGL_ES2_BIT) == 0) {
            value = (value & ~(EGL_OPENGL_ES3_BIT_KHR | EGL_OPENGL_BIT))
                    | EGL_OPENGL_ES2_BIT;
            changed = true;
        }

        normalized[out++] = key;
        normalized[out++] = value;
    }
    return false;
}

/*
 * EGL_KHR_create_context version attributes are not accepted consistently
 * by older vendor drivers. Under GLES semantics, translate the requested
 * major version to EGL_CONTEXT_CLIENT_VERSION and omit the minor attribute.
 */
static int normalize_context_attributes(const EGLint *attributes,
                                       EGLint *normalized, size_t capacity) {
    if (attributes == NULL || capacity < 2) return 0;

    size_t out = 0;
    int requested_version = 0;
    for (size_t in = 0; out + 2 <= capacity; in += 2) {
        EGLint key = attributes[in];
        if (key == EGL_NONE) break;
        EGLint value = attributes[in + 1];

        if (key == EGL_CONTEXT_MAJOR_VERSION_KHR) {
            if (requested_version == 0) requested_version = value;
            continue;
        }
        if (key == EGL_CONTEXT_MINOR_VERSION_KHR ||
            key == EGL_CONTEXT_OPENGL_PROFILE_MASK_KHR ||
            key == EGL_CONTEXT_FLAGS_KHR) {
            continue;
        }

        normalized[out++] = key;
        normalized[out++] = value;
    }

    if (requested_version <= 0) requested_version = renderer_es_version();
    if (requested_version > 0) {
        if (out + 2 >= capacity) return 0;
        normalized[out++] = EGL_CONTEXT_CLIENT_VERSION;
        normalized[out++] = requested_version;
    }
    if (out + 2 > capacity) return 0;
    normalized[out++] = EGL_NONE;
    normalized[out] = 0;
    return requested_version;
}

EGLAPI EGLBoolean EGLAPIENTRY eglChooseConfig(
        EGLDisplay display, const EGLint *attributes, EGLConfig *configs,
        EGLint config_size, EGLint *num_config) {
    pthread_once(&g_resolve_once, resolve_egl_symbols);
    if (g_real_choose_config == NULL) {
        LOGE("eglChooseConfig: system EGL entry point is unavailable");
        return EGL_FALSE;
    }

    EGLBoolean result = g_real_choose_config(
            display, attributes, configs, config_size, num_config);
    if (result == EGL_TRUE && (num_config == NULL || *num_config > 0)) {
        return result;
    }
    if (!gles_compat_enabled()) return result;

    EGLint normalized[64];
    if (!normalize_choose_config(attributes, normalized,
                                 sizeof(normalized) / sizeof(normalized[0]))) {
        return result;
    }

    EGLint fallback_count = 0;
    EGLBoolean fallback = g_real_choose_config(
            display, normalized, configs, config_size, &fallback_count);
    if (fallback == EGL_TRUE) {
        *num_config = fallback_count;
        LOGW("eglChooseConfig GLES compatibility retry succeeded: configs=%d",
             fallback_count);
    } else {
        LOGW("eglChooseConfig GLES compatibility retry failed (EGL error=0x%x)",
             eglGetError());
    }
    return fallback;
}

/*
 * SDL 3.4.x asks EGL for GL entry points before reaching its SDL_OPENGL_LIBRARY
 * fallback on EGL 1.5+. Android's vendor eglGetProcAddress can return NULL (or
 * a vendor dispatch stub) for functions that NG-GL4ES exports. Resolve GL
 * symbols from the exact renderer library selected by the launcher first.
 */
static void resolve_gl_library(void) {
    const char *path = getenv("SDL_OPENGL_LIBRARY");
    if (path == NULL || path[0] == '\0') {
        LOGW("SDL_OPENGL_LIBRARY is not set; GL symbol lookup will use EGL fallback.");
        return;
    }

    dlerror();
    g_gl_library = dlopen(path, RTLD_NOW | RTLD_LOCAL);
    if (g_gl_library == NULL) {
        const char *error = dlerror();
        LOGE("Unable to open SDL_OPENGL_LIBRARY '%s': %s", path,
             error != NULL ? error : "unknown");
        return;
    }

    LOGI("GL function resolver using renderer library: %s", path);
}

static __eglMustCastToProperFunctionPointerType resolve_gl_symbol(const char *name) {
    if (name == NULL || strncmp(name, "gl", 2) != 0) return NULL;

    pthread_once(&g_gl_resolve_once, resolve_gl_library);
    if (g_gl_library == NULL) return NULL;

    dlerror();
    void *symbol = dlsym(g_gl_library, name);
    const char *error = dlerror();
    if (error != NULL || symbol == NULL) return NULL;

    if (strcmp(name, "glVertexAttribDivisor") == 0) {
        pthread_once(&g_resolve_once, resolve_egl_symbols);
        EGLContext current = g_real_get_current_context != NULL
                ? g_real_get_current_context() : EGL_NO_CONTEXT;
        trace_egl("GL proc from NG-GL4ES: %s=%p currentEGLContext=%p thread=%lu",
                name, symbol, (void *) current, (unsigned long) pthread_self());
    } else if (strcmp(name, "glGenSamplers") == 0 ||
               strcmp(name, "glBindSampler") == 0 ||
               strcmp(name, "glDeleteSamplers") == 0 ||
               strcmp(name, "glSamplerParameteri") == 0) {
        pthread_once(&g_resolve_once, resolve_egl_symbols);
        EGLContext current = g_real_get_current_context != NULL
                ? g_real_get_current_context() : EGL_NO_CONTEXT;
        LOGI("GL symbol resolved through NG-GL4ES: %s=%p currentEGLContext=%p",
                name, symbol, (void *) current);
    }
    return (__eglMustCastToProperFunctionPointerType) symbol;
}

EGLAPI EGLBoolean EGLAPIENTRY eglMakeCurrent(
        EGLDisplay display, EGLSurface draw, EGLSurface read, EGLContext context) {
    pthread_once(&g_resolve_once, resolve_egl_symbols);
    if (g_real_make_current == NULL) {
        trace_egl("eglMakeCurrent unavailable thread=%lu",
                (unsigned long) pthread_self());
        return EGL_FALSE;
    }

    EGLContext before = g_real_get_current_context != NULL
            ? g_real_get_current_context() : EGL_NO_CONTEXT;
    trace_egl("eglMakeCurrent BEGIN thread=%lu before=%p display=%p draw=%p read=%p request=%p",
            (unsigned long) pthread_self(), (void *) before, (void *) display,
            (void *) draw, (void *) read, (void *) context);

    EGLBoolean result = g_real_make_current(display, draw, read, context);
    EGLint error = result == EGL_TRUE ? EGL_SUCCESS : eglGetError();
    EGLContext after = g_real_get_current_context != NULL
            ? g_real_get_current_context() : EGL_NO_CONTEXT;
    trace_egl("eglMakeCurrent END thread=%lu result=%d error=0x%x after=%p request=%p",
            (unsigned long) pthread_self(), (int) result, (unsigned int) error,
            (void *) after, (void *) context);
    return result;
}

EGLAPI EGLContext EGLAPIENTRY eglGetCurrentContext(void) {
    pthread_once(&g_resolve_once, resolve_egl_symbols);
    return g_real_get_current_context != NULL
            ? g_real_get_current_context() : EGL_NO_CONTEXT;
}

EGLAPI EGLBoolean EGLAPIENTRY eglBindAPI(EGLenum api) {
    pthread_once(&g_resolve_once, resolve_egl_symbols);
    if (g_real_bind_api == NULL) return EGL_FALSE;
    if (gles_compat_enabled() && api == EGL_OPENGL_API) {
        LOGW("Converting SDL desktop OpenGL API request to native OpenGL ES API.");
        api = EGL_OPENGL_ES_API;
    }
    return g_real_bind_api(api);
}

EGLAPI EGLenum EGLAPIENTRY eglQueryAPI(void) {
    pthread_once(&g_resolve_once, resolve_egl_symbols);
    if (gles_compat_enabled()) return EGL_OPENGL_ES_API;
    return g_real_query_api != NULL ? g_real_query_api() : EGL_NONE;
}

EGLAPI EGLContext EGLAPIENTRY eglCreateContext(
        EGLDisplay display, EGLConfig config, EGLContext share,
        const EGLint *attributes) {
    pthread_once(&g_resolve_once, resolve_egl_symbols);
    if (g_real_create_context == NULL) {
        LOGE("eglCreateContext: system EGL entry point is unavailable");
        return EGL_NO_CONTEXT;
    }

    EGLContext before = g_real_get_current_context != NULL
            ? g_real_get_current_context() : EGL_NO_CONTEXT;
    trace_egl("eglCreateContext BEGIN thread=%lu display=%p config=%p share=%p current=%p",
            (unsigned long) pthread_self(), (void *) display, (void *) config,
            (void *) share, (void *) before);
    EGLContext context = g_real_create_context(display, config, share, attributes);
    if (context != EGL_NO_CONTEXT || !gles_compat_enabled()) {
        EGLint error = context != EGL_NO_CONTEXT ? EGL_SUCCESS : eglGetError();
        trace_egl("eglCreateContext END thread=%lu context=%p error=0x%x",
                (unsigned long) pthread_self(), (void *) context, (unsigned int) error);
        return context;
    }
    trace_egl("eglCreateContext initial request failed; trying GLES-compatible attributes "
            "thread=%lu error=0x%x", (unsigned long) pthread_self(),
            (unsigned int) eglGetError());

    EGLint normalized[64];
    int requested_version;
    if (attributes == NULL) {
        requested_version = renderer_es_version();
        normalized[0] = EGL_CONTEXT_CLIENT_VERSION;
        normalized[1] = requested_version;
        normalized[2] = EGL_NONE;
        normalized[3] = 0;
    } else {
        requested_version = normalize_context_attributes(
                attributes, normalized, sizeof(normalized) / sizeof(normalized[0]));
    }
    if (requested_version <= 0) return context;

    LOGW("eglCreateContext retry with GLES-compatible attributes (client version=%d)",
         requested_version);
    context = g_real_create_context(display, config, share, normalized);
    if (context != EGL_NO_CONTEXT || requested_version <= 2) {
        EGLint error = context != EGL_NO_CONTEXT ? EGL_SUCCESS : eglGetError();
        trace_egl("eglCreateContext GLES retry thread=%lu context=%p error=0x%x version=%d",
                (unsigned long) pthread_self(), (void *) context,
                (unsigned int) error, requested_version);
        return context;
    }

    int fallback_version = renderer_es_version();
    LOGW("eglCreateContext retry with renderer GLES version=%d", fallback_version);
    const EGLint fallback[] = {
        EGL_CONTEXT_CLIENT_VERSION, fallback_version,
        EGL_NONE
    };
    context = g_real_create_context(display, config, share, fallback);
    EGLint error = context != EGL_NO_CONTEXT ? EGL_SUCCESS : eglGetError();
    trace_egl("eglCreateContext final fallback thread=%lu context=%p error=0x%x version=%d",
            (unsigned long) pthread_self(), (void *) context,
            (unsigned int) error, fallback_version);
    return context;
}

/*
 * Minecraft writes colors that are already sRGB-encoded. On GLES an sRGB
 * window surface encodes them a second time (washed-out image), so always
 * create the SDL3 window surface with a linear colorspace.
 */
EGLAPI EGLSurface EGLAPIENTRY eglCreateWindowSurface(
        EGLDisplay display, EGLConfig config, EGLNativeWindowType window,
        const EGLint *attributes) {
    pthread_once(&g_resolve_once, resolve_egl_symbols);
    PFN_LITE_EGL_CREATE_WINDOW_SURFACE real = g_system_egl != NULL
            ? (PFN_LITE_EGL_CREATE_WINDOW_SURFACE)
                    dlsym(g_system_egl, "eglCreateWindowSurface")
            : NULL;
    if (real == NULL) {
        trace_egl("eglCreateWindowSurface unavailable");
        return EGL_NO_SURFACE;
    }

    EGLint patched[64];
    size_t out = 0;
    EGLint requested = 0;
    if (attributes != NULL) {
        for (size_t in = 0; attributes[in] != EGL_NONE && out + 3 <= 64; in += 2) {
            patched[out] = attributes[in];
            patched[out + 1] = attributes[in + 1];
            if (attributes[in] == EGL_GL_COLORSPACE_KHR) {
                requested = attributes[in + 1];
                patched[out + 1] = EGL_GL_COLORSPACE_LINEAR_KHR;
            }
            out += 2;
        }
    }
    patched[out] = EGL_NONE;

    EGLSurface surface = real(display, config, window, patched);
    trace_egl("eglCreateWindowSurface requestedColorspace=0x%x forcedLinear=%d surface=%p",
            (unsigned int) requested, requested != 0, (void *) surface);
    return surface;
}

/* SDL also resolves EGL entry points through eglGetProcAddress. */
EGLAPI __eglMustCastToProperFunctionPointerType EGLAPIENTRY eglGetProcAddress(
        const char *name) {
    if (name == NULL) return NULL;

    /*
     * This must precede the vendor EGL fallback. SDL 3.4.22 prefers
     * eglGetProcAddress() on EGL 1.5+, so a vendor miss here prevents SDL from
     * ever trying SDL_LoadFunction(SDL_OPENGL_LIBRARY, name).
     */
    __eglMustCastToProperFunctionPointerType gl_symbol = resolve_gl_symbol(name);
    if (gl_symbol != NULL) return gl_symbol;

    if (strcmp(name, "eglCreateWindowSurface") == 0) {
        return (__eglMustCastToProperFunctionPointerType) eglCreateWindowSurface;
    }
    if (strcmp(name, "eglChooseConfig") == 0) {
        return (__eglMustCastToProperFunctionPointerType) eglChooseConfig;
    }
    if (strcmp(name, "eglCreateContext") == 0) {
        return (__eglMustCastToProperFunctionPointerType) eglCreateContext;
    }
    if (strcmp(name, "eglBindAPI") == 0) {
        return (__eglMustCastToProperFunctionPointerType) eglBindAPI;
    }
    if (strcmp(name, "eglQueryAPI") == 0) {
        return (__eglMustCastToProperFunctionPointerType) eglQueryAPI;
    }
    if (strcmp(name, "eglMakeCurrent") == 0) {
        return (__eglMustCastToProperFunctionPointerType) eglMakeCurrent;
    }
    if (strcmp(name, "eglGetCurrentContext") == 0) {
        return (__eglMustCastToProperFunctionPointerType) eglGetCurrentContext;
    }

    pthread_once(&g_resolve_once, resolve_egl_symbols);
    if (g_real_get_proc_address == NULL) return NULL;
    __eglMustCastToProperFunctionPointerType symbol = g_real_get_proc_address(name);
    if (strcmp(name, "glVertexAttribDivisor") == 0) {
        EGLContext current = g_real_get_current_context != NULL
                ? g_real_get_current_context() : EGL_NO_CONTEXT;
        trace_egl("GL proc vendor EGL fallback: %s=%p currentEGLContext=%p thread=%lu",
                name, (void *) symbol, (void *) current,
                (unsigned long) pthread_self());
    }
    return symbol;
}
