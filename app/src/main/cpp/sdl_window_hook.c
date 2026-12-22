/*
 * LiteJavaLauncher SDL3 Android single-window compatibility.
 *
 * SDL's Android video backend owns one Android_Window. RenderPearl may create
 * an OpenGL context window and then a game window; Android rejects the second.
 * Intercept SDL3 symbol lookups and make those logical windows share the first
 * SDL_Window. A reference count delays the real SDL_DestroyWindow until both
 * logical users have released it.
 *
 * The hook is loaded only for the SDL3 Minecraft path. LWJGL2/GL4ES is untouched.
 */
#define _GNU_SOURCE

#include <android/log.h>
#include <bytehook.h>
#include <dlfcn.h>
#include <jni.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdarg.h>
#include <string.h>
#include <limits.h>

#define TAG "LiteJavaSDLWindow"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

typedef struct SDL_Window SDL_Window;

typedef SDL_Window *(*sdl_create_window_fn)(
        const char *title, int width, int height, uint64_t flags);
typedef SDL_Window *(*sdl_create_window_props_fn)(uint32_t properties);
typedef void (*sdl_destroy_window_fn)(SDL_Window *window);
typedef bool (*sdl_set_window_size_fn)(SDL_Window *window, int width, int height);
typedef bool (*sdl_show_window_fn)(SDL_Window *window);
typedef bool (*sdl_restore_window_fn)(SDL_Window *window);
typedef bool (*sdl_sync_window_fn)(SDL_Window *window);
typedef bool (*sdl_get_window_size_fn)(SDL_Window *window, int *width, int *height);
typedef uint64_t (*sdl_get_window_flags_fn)(SDL_Window *window);
typedef int64_t (*sdl_get_number_property_fn)(
        uint32_t properties, const char *name, int64_t default_value);
typedef bool (*sdl_get_boolean_property_fn)(
        uint32_t properties, const char *name, bool default_value);
typedef void *(*dlsym_fn)(void *handle, const char *symbol);

/* SDL3 window flags are 64-bit. These values are stable SDL3 ABI flags. */
#define SDL_WINDOW_HIDDEN_FLAG UINT64_C(0x00000008)
#define SDL_WINDOW_MINIMIZED_FLAG UINT64_C(0x00000040)
#define SDL_PROP_WINDOW_CREATE_WIDTH_NUMBER "SDL.window.create.width"
#define SDL_PROP_WINDOW_CREATE_HEIGHT_NUMBER "SDL.window.create.height"
#define SDL_PROP_WINDOW_CREATE_FLAGS_NUMBER "SDL.window.create.flags"
#define SDL_PROP_WINDOW_CREATE_HIDDEN_BOOLEAN "SDL.window.create.hidden"
#define SDL_PROP_WINDOW_CREATE_MINIMIZED_BOOLEAN "SDL.window.create.minimized"

static pthread_mutex_t g_window_mutex = PTHREAD_MUTEX_INITIALIZER;
static pthread_once_t g_sdl_helpers_once = PTHREAD_ONCE_INIT;
static SDL_Window *g_primary_window = NULL;
static unsigned int g_primary_window_refs = 0;
static void *g_sdl_library = NULL;

static sdl_create_window_fn g_real_create_window = NULL;
static sdl_create_window_props_fn g_real_create_window_props = NULL;
static sdl_destroy_window_fn g_real_destroy_window = NULL;
static sdl_set_window_size_fn g_set_window_size = NULL;
static sdl_show_window_fn g_show_window = NULL;
static sdl_restore_window_fn g_restore_window = NULL;
static sdl_sync_window_fn g_sync_window = NULL;
static sdl_get_window_size_fn g_get_window_size = NULL;
static sdl_get_window_flags_fn g_get_window_flags = NULL;
static sdl_get_number_property_fn g_get_number_property = NULL;
static sdl_get_boolean_property_fn g_get_boolean_property = NULL;

static void trace_window(const char *format, ...) {
    char message[1024];
    va_list args;
    va_start(args, format);
    vsnprintf(message, sizeof(message), format, args);
    va_end(args);
    LOGI("%s", message);
    fprintf(stderr, "[LiteJavaSDLWindow] %s\n", message);
    fflush(stderr);
}

/*
 * Resolve SDL helpers before entering g_window_mutex. dlsym is already hooked,
 * but helper lookups pass through unchanged and are cached by proxy_sdl_symbol.
 */
static void resolve_sdl_helpers(void) {
    const char *library_path = "libSDL3.so";
    Dl_info library_info;
    if (g_real_create_window != NULL &&
        dladdr((void *) g_real_create_window, &library_info) != 0 &&
        library_info.dli_fname != NULL) {
        library_path = library_info.dli_fname;
    }
    g_sdl_library = dlopen(library_path, RTLD_NOW | RTLD_LOCAL);
    if (g_sdl_library == NULL) {
        const char *error = dlerror();
        trace_window("cannot open SDL3 for window helpers: %s",
                error != NULL ? error : "unknown");
        return;
    }

#define LOAD_SDL_HELPER(type, variable, name) \
    do { \
        dlerror(); \
        variable = (type) dlsym(g_sdl_library, name); \
        if (dlerror() != NULL) variable = NULL; \
    } while (0)

    LOAD_SDL_HELPER(sdl_set_window_size_fn, g_set_window_size, "SDL_SetWindowSize");
    LOAD_SDL_HELPER(sdl_show_window_fn, g_show_window, "SDL_ShowWindow");
    LOAD_SDL_HELPER(sdl_restore_window_fn, g_restore_window, "SDL_RestoreWindow");
    LOAD_SDL_HELPER(sdl_sync_window_fn, g_sync_window, "SDL_SyncWindow");
    LOAD_SDL_HELPER(sdl_get_window_size_fn, g_get_window_size, "SDL_GetWindowSize");
    LOAD_SDL_HELPER(sdl_get_window_flags_fn, g_get_window_flags, "SDL_GetWindowFlags");
    LOAD_SDL_HELPER(sdl_get_number_property_fn, g_get_number_property,
            "SDL_GetNumberProperty");
    LOAD_SDL_HELPER(sdl_get_boolean_property_fn, g_get_boolean_property,
            "SDL_GetBooleanProperty");
#undef LOAD_SDL_HELPER

    trace_window("SDL3 helpers resolved: setSize=%s show=%s restore=%s sync=%s "
            "getSize=%s getFlags=%s getNumberProperty=%s getBooleanProperty=%s",
            g_set_window_size != NULL ? "yes" : "no",
            g_show_window != NULL ? "yes" : "no",
            g_restore_window != NULL ? "yes" : "no",
            g_sync_window != NULL ? "yes" : "no",
            g_get_window_size != NULL ? "yes" : "no",
            g_get_window_flags != NULL ? "yes" : "no",
            g_get_number_property != NULL ? "yes" : "no",
            g_get_boolean_property != NULL ? "yes" : "no");
}

/*
 * The first SDL window may be RenderPearl's hidden 1x1 context window. When
 * LWJGL asks for the visible game window, SDL's Android backend still has only
 * one native window, so the hook must apply the second request to that window.
 */
static void configure_reused_window(SDL_Window *window, int requested_width,
                                    int requested_height, uint64_t requested_flags,
                                    const char *source) {
    pthread_once(&g_sdl_helpers_once, resolve_sdl_helpers);

    const bool requested_hidden =
            (requested_flags & SDL_WINDOW_HIDDEN_FLAG) != 0;
    const bool requested_minimized =
            (requested_flags & SDL_WINDOW_MINIMIZED_FLAG) != 0;

    int before_width = 0;
    int before_height = 0;
    int after_width = 0;
    int after_height = 0;
    uint64_t before_flags = g_get_window_flags != NULL
            ? g_get_window_flags(window) : 0;
    if (g_get_window_size != NULL) {
        g_get_window_size(window, &before_width, &before_height);
    }

    bool size_changed = false;
    bool size_ok = true;
    if (requested_width > 1 && requested_height > 1 &&
        (g_get_window_size == NULL || before_width != requested_width ||
         before_height != requested_height)) {
        if (g_set_window_size != NULL) {
            size_ok = g_set_window_size(window, requested_width, requested_height);
            size_changed = size_ok;
        } else {
            size_ok = false;
        }
    }

    bool restore_called = false;
    bool restore_ok = true;
    if (!requested_minimized &&
        (g_get_window_flags == NULL ||
         (before_flags & SDL_WINDOW_MINIMIZED_FLAG) != 0)) {
        if (g_restore_window != NULL) {
            restore_called = true;
            restore_ok = g_restore_window(window);
        }
    }

    bool show_called = false;
    bool show_ok = true;
    if (!requested_hidden &&
        (g_get_window_flags == NULL ||
         (before_flags & SDL_WINDOW_HIDDEN_FLAG) != 0)) {
        if (g_show_window != NULL) {
            show_called = true;
            show_ok = g_show_window(window);
        }
    }

    if (g_sync_window != NULL &&
        (size_changed || restore_called || show_called)) {
        g_sync_window(window);
    }

    uint64_t after_flags = g_get_window_flags != NULL
            ? g_get_window_flags(window) : 0;
    if (g_get_window_size != NULL) {
        g_get_window_size(window, &after_width, &after_height);
    }

    trace_window("reused SDL window source=%s request=%dx%d flags=0x%llx "
            "hidden=%d minimized=%d before=%dx%d/0x%llx after=%dx%d/0x%llx "
            "setSize=%s restore=%s show=%s",
            source, requested_width, requested_height,
            (unsigned long long) requested_flags,
            requested_hidden ? 1 : 0, requested_minimized ? 1 : 0,
            before_width, before_height, (unsigned long long) before_flags,
            after_width, after_height, (unsigned long long) after_flags,
            size_ok ? "ok" : "failed",
            restore_called ? (restore_ok ? "ok" : "failed") : "not-needed",
            show_called ? (show_ok ? "ok" : "failed") : "not-needed");
}

static bool is_sdl3_symbol(void *address) {
    Dl_info info;
    if (address == NULL || dladdr(address, &info) == 0 || info.dli_fname == NULL) {
        return false;
    }
    const char *base = strrchr(info.dli_fname, '/');
    base = base != NULL ? base + 1 : info.dli_fname;
    return strcmp(base, "libSDL3.so") == 0;
}

static SDL_Window *proxy_create_window(
        const char *title, int width, int height, uint64_t flags) {
    pthread_once(&g_sdl_helpers_once, resolve_sdl_helpers);
    pthread_mutex_lock(&g_window_mutex);

    if (g_primary_window != NULL) {
        ++g_primary_window_refs;
        SDL_Window *window = g_primary_window;
        unsigned int refs = g_primary_window_refs;
        pthread_mutex_unlock(&g_window_mutex);
        trace_window("reusing primary SDL window %p refs=%u request=%dx%d flags=0x%llx",
                (void *) window, refs, width, height, (unsigned long long) flags);
        configure_reused_window(window, width, height, flags, "SDL_CreateWindow");
        return window;
    }

    if (g_real_create_window == NULL) {
        LOGE("SDL_CreateWindow was intercepted before its original function was cached");
        pthread_mutex_unlock(&g_window_mutex);
        return NULL;
    }

    SDL_Window *window = g_real_create_window(title, width, height, flags);
    if (window != NULL) {
        g_primary_window = window;
        g_primary_window_refs = 1;
        trace_window("created primary SDL window %p size=%dx%d flags=0x%llx",
                (void *) window, width, height, (unsigned long long) flags);
    } else {
        LOGE("original SDL_CreateWindow returned NULL");
    }

    pthread_mutex_unlock(&g_window_mutex);
    return window;
}

static SDL_Window *proxy_create_window_with_properties(uint32_t properties) {
    pthread_once(&g_sdl_helpers_once, resolve_sdl_helpers);

    int requested_width = 0;
    int requested_height = 0;
    uint64_t requested_flags = 0;
    if (g_get_number_property != NULL) {
        int64_t width = g_get_number_property(
                properties, SDL_PROP_WINDOW_CREATE_WIDTH_NUMBER, 0);
        int64_t height = g_get_number_property(
                properties, SDL_PROP_WINDOW_CREATE_HEIGHT_NUMBER, 0);
        int64_t flags = g_get_number_property(
                properties, SDL_PROP_WINDOW_CREATE_FLAGS_NUMBER, 0);
        if (width > 1 && width <= INT_MAX) requested_width = (int) width;
        if (height > 1 && height <= INT_MAX) requested_height = (int) height;
        if (flags > 0) requested_flags = (uint64_t) flags;
    }
    if (g_get_boolean_property != NULL) {
        if (g_get_boolean_property(
                properties, SDL_PROP_WINDOW_CREATE_HIDDEN_BOOLEAN, false)) {
            requested_flags |= SDL_WINDOW_HIDDEN_FLAG;
        }
        if (g_get_boolean_property(
                properties, SDL_PROP_WINDOW_CREATE_MINIMIZED_BOOLEAN, false)) {
            requested_flags |= SDL_WINDOW_MINIMIZED_FLAG;
        }
    }

    pthread_mutex_lock(&g_window_mutex);

    if (g_primary_window != NULL) {
        ++g_primary_window_refs;
        SDL_Window *window = g_primary_window;
        unsigned int refs = g_primary_window_refs;
        pthread_mutex_unlock(&g_window_mutex);
        trace_window("reusing primary SDL window %p refs=%u properties=0x%x request=%dx%d flags=0x%llx",
                (void *) window, refs, properties,
                requested_width, requested_height,
                (unsigned long long) requested_flags);
        configure_reused_window(window, requested_width, requested_height,
                requested_flags, "SDL_CreateWindowWithProperties");
        return window;
    }

    if (g_real_create_window_props == NULL) {
        LOGE("SDL_CreateWindowWithProperties was intercepted before its original function was cached");
        pthread_mutex_unlock(&g_window_mutex);
        return NULL;
    }

    SDL_Window *window = g_real_create_window_props(properties);
    if (window != NULL) {
        g_primary_window = window;
        g_primary_window_refs = 1;
        trace_window("created primary SDL window %p from properties=0x%x request=%dx%d flags=0x%llx",
                (void *) window, properties, requested_width, requested_height,
                (unsigned long long) requested_flags);
    } else {
        LOGE("original SDL_CreateWindowWithProperties returned NULL");
    }

    pthread_mutex_unlock(&g_window_mutex);
    return window;
}

static void proxy_destroy_window(SDL_Window *window) {
    pthread_mutex_lock(&g_window_mutex);

    if (window == g_primary_window && g_primary_window_refs > 1) {
        --g_primary_window_refs;
        LOGI("released logical SDL window %p refs=%u; keeping Android window alive",
             (void *) window, g_primary_window_refs);
        pthread_mutex_unlock(&g_window_mutex);
        return;
    }

    if (window == g_primary_window) {
        g_primary_window = NULL;
        g_primary_window_refs = 0;
        LOGI("last logical SDL window reference released; destroying %p", (void *) window);
    }

    if (g_real_destroy_window != NULL) {
        g_real_destroy_window(window);
    } else {
        LOGE("SDL_DestroyWindow was intercepted before its original function was cached");
    }

    pthread_mutex_unlock(&g_window_mutex);
}

static void *proxy_sdl_symbol(const char *symbol, void *resolved) {
    if (symbol == NULL || resolved == NULL || !is_sdl3_symbol(resolved)) {
        return resolved;
    }

    void *replacement = resolved;
    pthread_mutex_lock(&g_window_mutex);

    if (strcmp(symbol, "SDL_CreateWindow") == 0) {
        if (g_real_create_window == NULL) {
            g_real_create_window = (sdl_create_window_fn) resolved;
        }
        replacement = (void *) proxy_create_window;
    } else if (strcmp(symbol, "SDL_CreateWindowWithProperties") == 0) {
        if (g_real_create_window_props == NULL) {
            g_real_create_window_props = (sdl_create_window_props_fn) resolved;
        }
        replacement = (void *) proxy_create_window_with_properties;
    } else if (strcmp(symbol, "SDL_DestroyWindow") == 0) {
        if (g_real_destroy_window == NULL) {
            g_real_destroy_window = (sdl_destroy_window_fn) resolved;
        }
        replacement = (void *) proxy_destroy_window;
    } else if (strcmp(symbol, "SDL_SetWindowSize") == 0) {
        g_set_window_size = (sdl_set_window_size_fn) resolved;
    } else if (strcmp(symbol, "SDL_ShowWindow") == 0) {
        g_show_window = (sdl_show_window_fn) resolved;
    } else if (strcmp(symbol, "SDL_RestoreWindow") == 0) {
        g_restore_window = (sdl_restore_window_fn) resolved;
    } else if (strcmp(symbol, "SDL_SyncWindow") == 0) {
        g_sync_window = (sdl_sync_window_fn) resolved;
    } else if (strcmp(symbol, "SDL_GetWindowSize") == 0) {
        g_get_window_size = (sdl_get_window_size_fn) resolved;
    } else if (strcmp(symbol, "SDL_GetWindowFlags") == 0) {
        g_get_window_flags = (sdl_get_window_flags_fn) resolved;
    } else if (strcmp(symbol, "SDL_GetNumberProperty") == 0) {
        g_get_number_property = (sdl_get_number_property_fn) resolved;
    } else if (strcmp(symbol, "SDL_GetBooleanProperty") == 0) {
        g_get_boolean_property = (sdl_get_boolean_property_fn) resolved;
    }

    pthread_mutex_unlock(&g_window_mutex);
    return replacement;
}

static void *hooked_dlsym(void *handle, const char *symbol) {
    void *resolved = BYTEHOOK_CALL_PREV(hooked_dlsym, dlsym_fn, handle, symbol);
    BYTEHOOK_POP_STACK();
    return proxy_sdl_symbol(symbol, resolved);
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void) vm;
    (void) reserved;

    int status = bytehook_init(BYTEHOOK_MODE_AUTOMATIC, false);
    if (status != BYTEHOOK_STATUS_CODE_OK) {
        LOGE("ByteHook initialization failed: status=%d", status);
        return JNI_ERR;
    }

    bytehook_stub_t stub = bytehook_hook_all(
            NULL, "dlsym", (void *) hooked_dlsym, NULL, NULL);
    if (stub == NULL) {
        LOGE("Failed to install dlsym hook for SDL3 window reuse");
        return JNI_ERR;
    }

    LOGI("SDL3 dlsym hook installed; Android primary-window reuse is ready");
    return JNI_VERSION_1_6;
}
