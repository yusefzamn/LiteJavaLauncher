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
#include <stdint.h>
#include <string.h>

#define TAG "LiteJavaSDLWindow"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

typedef struct SDL_Window SDL_Window;

typedef SDL_Window *(*sdl_create_window_fn)(
        const char *title, int width, int height, uint32_t flags);
typedef SDL_Window *(*sdl_create_window_props_fn)(uint32_t properties);
typedef void (*sdl_destroy_window_fn)(SDL_Window *window);
typedef void *(*dlsym_fn)(void *handle, const char *symbol);

static pthread_mutex_t g_window_mutex = PTHREAD_MUTEX_INITIALIZER;
static SDL_Window *g_primary_window = NULL;
static unsigned int g_primary_window_refs = 0;

static sdl_create_window_fn g_real_create_window = NULL;
static sdl_create_window_props_fn g_real_create_window_props = NULL;
static sdl_destroy_window_fn g_real_destroy_window = NULL;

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
        const char *title, int width, int height, uint32_t flags) {
    pthread_mutex_lock(&g_window_mutex);

    if (g_primary_window != NULL) {
        ++g_primary_window_refs;
        SDL_Window *window = g_primary_window;
        LOGI("reusing primary SDL window %p refs=%u request=%dx%d flags=0x%x",
             (void *) window, g_primary_window_refs, width, height, flags);
        pthread_mutex_unlock(&g_window_mutex);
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
        LOGI("created primary SDL window %p size=%dx%d flags=0x%x",
             (void *) window, width, height, flags);
    } else {
        LOGE("original SDL_CreateWindow returned NULL");
    }

    pthread_mutex_unlock(&g_window_mutex);
    return window;
}

static SDL_Window *proxy_create_window_with_properties(uint32_t properties) {
    pthread_mutex_lock(&g_window_mutex);

    if (g_primary_window != NULL) {
        ++g_primary_window_refs;
        SDL_Window *window = g_primary_window;
        LOGI("reusing primary SDL window %p refs=%u properties=0x%x",
             (void *) window, g_primary_window_refs, properties);
        pthread_mutex_unlock(&g_window_mutex);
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
        LOGI("created primary SDL window %p from properties=0x%x",
             (void *) window, properties);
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
