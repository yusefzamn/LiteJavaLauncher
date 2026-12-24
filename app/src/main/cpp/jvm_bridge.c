#include <dirent.h>
#include <dlfcn.h>
#include <stdint.h>
#include <fcntl.h>
#include <jni.h>
#include <pthread.h>
#include <semaphore.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include "touch_queue.h"
#include "crash_handler.h"


static int g_xmx_mb = 256;  /* heap size in MB, set from Java before the VM starts */
static int g_touch_width = 854;
static int g_touch_height = 480;
extern touch_queue_t g_touch;

typedef jint (*CreateVM_t)(JavaVM **, void **, void *);

static int g_started = 0;
static JavaVM *g_vm = NULL;
static sem_t g_done;
static char g_home[1024];
static char g_libjvm[1024];
static char g_classpath[16384];
static char g_main[256];
static char g_args[4096];
static char g_log[1024];
static char g_tmp[1024];
static char g_game_dir[1024];
static char g_native_lib_dir[1024];
static char g_result[600];

static void report(const char *msg);

static void preload_dir(const char *dir) {
    DIR *d = opendir(dir);
    if (d == NULL) return;
    struct dirent *e;
    char path[1280];
    char deferred_shaderc[1280] = {0};
    while ((e = readdir(d)) != NULL) {
        /* GL4ES renderers must load only after the EGL context is current. */
        /* These libraries must be loaded by their owning JVM/class loader.
         * In particular, libpojavexec.so needs JNI_OnLoad once from Android ART
         * and again from the embedded game JVM to initialize both VM pointers.
         */
        if (strcmp(e->d_name, "libGL.so") == 0 ||
            strcmp(e->d_name, "libng_gl4es.so") == 0 ||
            strcmp(e->d_name, "libpojavexec.so") == 0) continue;
        // SDL/LWJGL 3.4.3 JNI modules are loaded by LWJGL from the embedded JVM.
        if (getenv("LITEJAVA_SDL3") != NULL &&
            strncmp(e->d_name, "liblwjgl", 8) == 0) continue;
        /* The shaderc wrapper depends on libshaderc_shared.so in this folder.
         * Load the implementation first so Android's linker can satisfy the
         * wrapper's DT_NEEDED entry deterministically. */
        if (getenv("LITEJAVA_SDL3") != NULL &&
            strcmp(e->d_name, "libshaderc.so") == 0) {
            snprintf(deferred_shaderc, sizeof deferred_shaderc, "%s/%s", dir, e->d_name);
            continue;
        }
        size_t n = strlen(e->d_name);
        if (n < 4 || strcmp(e->d_name + n - 3, ".so") != 0) continue;
        snprintf(path, sizeof path, "%s/%s", dir, e->d_name);
        dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    }
    closedir(d);

    if (deferred_shaderc[0] != '\0') {
        dlerror();
        void *shaderc = dlopen(deferred_shaderc, RTLD_NOW | RTLD_GLOBAL);
        if (shaderc == NULL) {
            const char *error = dlerror();
            char message[1800];
            snprintf(message, sizeof message,
                    "SDL3 Shaderc compatibility shim preload failed: %s",
                    error != NULL ? error : "unknown");
            report(message);
        } else {
            report("SDL3 Shaderc compatibility shim loaded after libshaderc_shared.so.");
        }
    }
}

/* libjvm.so in custom Android JREs may depend on libc++_shared.so.
 * Load the APK-packaged ARM64 C++ runtime into the app linker namespace
 * before dlopen(libjvm.so), rather than assuming the JRE ships its own copy. */
static int preload_android_cxx_runtime(void) {
    char path[1400];
    snprintf(path, sizeof path, "%s/libc++_shared.so", g_native_lib_dir);
    dlerror();
    void *handle = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    if (handle == NULL) {
        const char *error = dlerror();
        char message[1800];
        snprintf(message, sizeof message,
                 "Android libc++ preload failed for %s: %s",
                 path, error != NULL ? error : "unknown");
        report(message);
        return -1;
    }
    report("Android libc++_shared.so loaded before embedded libjvm.so.");
    return 0;
}

static void clear_exception(JNIEnv *env) {
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
}

/*
 * Sodium checks POJAV_RENDERER through System.getenv() during renderer startup.
 * Android Os.unsetenv() runs in the launcher ART VM; clear the process environment
 * again here, immediately before JNI_CreateJavaVM, so the embedded HotSpot VM
 * takes its initial environment snapshot without inherited Pojav markers.
 *
 * This is deliberately limited to the SDL3 route. The legacy GLFW route loads
 * PojavExec and must retain its own renderer-identification behavior.
 */
static int clear_sodium_pojav_markers_native(void) {
    const char *names[] = {"POJAV_RENDERER", "POJAV_LAUNCHER"};
    int removed = 0;

    for (size_t i = 0; i < sizeof(names) / sizeof(names[0]); i++) {
        if (getenv(names[i]) != NULL) removed++;
        if (unsetenv(names[i]) != 0 || getenv(names[i]) != NULL) {
            char message[256];
            snprintf(message, sizeof(message),
                     "SDL3 Sodium guard: could not clear process environment variable %s",
                     names[i]);
            report(message);
            return -1;
        }
    }

    report(removed
            ? "SDL3 Sodium guard: inherited Pojav markers cleared natively before JVM creation."
            : "SDL3 Sodium guard: Pojav markers already absent natively before JVM creation.");
    return 0;
}

/* Verify the environment as the game JVM itself sees it, not through Android ART. */
static int verify_sodium_pojav_markers_in_vm(JNIEnv *env) {
    jclass system_class = (*env)->FindClass(env, "java/lang/System");
    if (system_class == NULL || (*env)->ExceptionCheck(env)) {
        clear_exception(env);
        report("SDL3 Sodium guard: cannot resolve java.lang.System in embedded JVM.");
        return -1;
    }

    jmethodID getenv_method = (*env)->GetStaticMethodID(
            env, system_class, "getenv",
            "(Ljava/lang/String;)Ljava/lang/String;");
    if (getenv_method == NULL || (*env)->ExceptionCheck(env)) {
        clear_exception(env);
        (*env)->DeleteLocalRef(env, system_class);
        report("SDL3 Sodium guard: cannot resolve System.getenv(String) in embedded JVM.");
        return -1;
    }

    const char *names[] = {"POJAV_RENDERER", "POJAV_LAUNCHER"};
    for (size_t i = 0; i < sizeof(names) / sizeof(names[0]); i++) {
        jstring key = (*env)->NewStringUTF(env, names[i]);
        if (key == NULL || (*env)->ExceptionCheck(env)) {
            clear_exception(env);
            (*env)->DeleteLocalRef(env, system_class);
            report("SDL3 Sodium guard: could not allocate a marker name in embedded JVM.");
            return -1;
        }

        jobject value = (*env)->CallStaticObjectMethod(env, system_class, getenv_method, key);
        (*env)->DeleteLocalRef(env, key);
        if ((*env)->ExceptionCheck(env)) {
            clear_exception(env);
            (*env)->DeleteLocalRef(env, system_class);
            report("SDL3 Sodium guard: System.getenv() failed inside embedded JVM.");
            return -1;
        }
        if (value != NULL) {
            char message[256];
            snprintf(message, sizeof(message),
                     "SDL3 Sodium guard: embedded JVM still sees %s; refusing to start Minecraft.",
                     names[i]);
            report(message);
            (*env)->DeleteLocalRef(env, value);
            (*env)->DeleteLocalRef(env, system_class);
            return -1;
        }
    }

    (*env)->DeleteLocalRef(env, system_class);
    report("SDL3 Sodium guard: embedded JVM System.getenv() confirms both Pojav markers are absent.");
    return 0;
}

static void report(const char *msg) {
    fprintf(stderr, "[LiteJava] %s\n", msg);
    fflush(stderr);
}

/* Debug watchdog for long Minecraft world-load stalls. It runs inside the
 * embedded HotSpot VM, not Android ART, so its thread states and heap figures
 * describe the actual game runtime. */
static volatile int g_watchdog_stop = 0;

static void report_process_memory(void) {
    FILE *fp = fopen("/proc/self/status", "r");
    if (fp != NULL) {
        char line[256];
        while (fgets(line, sizeof(line), fp) != NULL) {
            if (strncmp(line, "VmRSS:", 6) == 0
                    || strncmp(line, "VmHWM:", 6) == 0
                    || strncmp(line, "VmSize:", 7) == 0) {
                char message[320];
                snprintf(message, sizeof(message), "VM_DIAG process %s", line);
                report(message);
            }
        }
        fclose(fp);
    }
    fp = fopen("/proc/meminfo", "r");
    if (fp != NULL) {
        char line[256];
        while (fgets(line, sizeof(line), fp) != NULL) {
            if (strncmp(line, "MemAvailable:", 13) == 0) {
                char message[320];
                snprintf(message, sizeof(message), "VM_DIAG device %s", line);
                report(message);
                break;
            }
        }
        fclose(fp);
    }
}

static void report_java_deadlocks(JNIEnv *env) {
    jclass factory_cls = (*env)->FindClass(env, "java/lang/management/ManagementFactory");
    jclass bean_cls = (*env)->FindClass(env, "java/lang/management/ThreadMXBean");
    if (factory_cls == NULL || bean_cls == NULL || (*env)->ExceptionCheck(env)) {
        clear_exception(env);
        report("VM_DIAG deadlock inspection unavailable");
        return;
    }
    jmethodID get_bean = (*env)->GetStaticMethodID(
            env, factory_cls, "getThreadMXBean", "()Ljava/lang/management/ThreadMXBean;");
    jmethodID find_deadlocked = (*env)->GetMethodID(
            env, bean_cls, "findDeadlockedThreads", "()[J");
    if (get_bean == NULL || find_deadlocked == NULL || (*env)->ExceptionCheck(env)) {
        clear_exception(env);
        report("VM_DIAG ThreadMXBean deadlock methods unavailable");
        return;
    }
    jobject bean = (*env)->CallStaticObjectMethod(env, factory_cls, get_bean);
    jlongArray ids = bean ? (jlongArray) (*env)->CallObjectMethod(
            env, bean, find_deadlocked) : NULL;
    if ((*env)->ExceptionCheck(env)) {
        clear_exception(env);
        report("VM_DIAG findDeadlockedThreads failed");
    } else {
        jsize count = ids ? (*env)->GetArrayLength(env, ids) : 0;
        char message[512];
        int used = snprintf(message, sizeof(message),
                "VM_DIAG deadlockedJavaThreads=%d ids=", (int) count);
        for (jsize i = 0; ids != NULL && i < count && i < 16 && used > 0
                && (size_t) used < sizeof(message); i++) {
            jlong id = 0;
            (*env)->GetLongArrayRegion(env, ids, i, 1, &id);
            used += snprintf(message + used, sizeof(message) - (size_t) used,
                    "%s%lld", i == 0 ? "" : ",", (long long) id);
        }
        report(message);
    }
    if (ids) (*env)->DeleteLocalRef(env, ids);
    if (bean) (*env)->DeleteLocalRef(env, bean);
    (*env)->DeleteLocalRef(env, bean_cls);
    (*env)->DeleteLocalRef(env, factory_cls);
    clear_exception(env);
}

static void dump_game_vm_threads(JNIEnv *env, int sample) {
    jclass thread_cls = (*env)->FindClass(env, "java/lang/Thread");
    jclass runtime_cls = (*env)->FindClass(env, "java/lang/Runtime");
    jclass map_cls = (*env)->FindClass(env, "java/util/Map");
    jclass set_cls = (*env)->FindClass(env, "java/util/Set");
    jclass iterator_cls = (*env)->FindClass(env, "java/util/Iterator");
    jclass entry_cls = (*env)->FindClass(env, "java/util/Map$Entry");
    jclass object_cls = (*env)->FindClass(env, "java/lang/Object");
    if (thread_cls == NULL || runtime_cls == NULL || map_cls == NULL
            || set_cls == NULL || iterator_cls == NULL || entry_cls == NULL
            || object_cls == NULL || (*env)->ExceptionCheck(env)) {
        clear_exception(env);
        report("VM_DIAG unable to resolve Java diagnostic classes");
        return;
    }

    jmethodID all_stacks = (*env)->GetStaticMethodID(
            env, thread_cls, "getAllStackTraces", "()Ljava/util/Map;");
    jmethodID get_name = (*env)->GetMethodID(env, thread_cls, "getName", "()Ljava/lang/String;");
    jmethodID get_state = (*env)->GetMethodID(
            env, thread_cls, "getState", "()Ljava/lang/Thread$State;");
    jmethodID map_size = (*env)->GetMethodID(env, map_cls, "size", "()I");
    jmethodID entry_set = (*env)->GetMethodID(
            env, map_cls, "entrySet", "()Ljava/util/Set;");
    jmethodID set_iterator = (*env)->GetMethodID(
            env, set_cls, "iterator", "()Ljava/util/Iterator;");
    jmethodID has_next = (*env)->GetMethodID(env, iterator_cls, "hasNext", "()Z");
    jmethodID next = (*env)->GetMethodID(
            env, iterator_cls, "next", "()Ljava/lang/Object;");
    jmethodID entry_key = (*env)->GetMethodID(
            env, entry_cls, "getKey", "()Ljava/lang/Object;");
    jmethodID entry_value = (*env)->GetMethodID(
            env, entry_cls, "getValue", "()Ljava/lang/Object;");
    jmethodID object_to_string = (*env)->GetMethodID(
            env, object_cls, "toString", "()Ljava/lang/String;");
    if (all_stacks == NULL || get_name == NULL || get_state == NULL
            || map_size == NULL || entry_set == NULL || set_iterator == NULL
            || has_next == NULL || next == NULL || entry_key == NULL
            || entry_value == NULL || object_to_string == NULL
            || (*env)->ExceptionCheck(env)) {
        clear_exception(env);
        report("VM_DIAG unable to resolve Java diagnostic methods");
        return;
    }

    jmethodID get_runtime = (*env)->GetStaticMethodID(
            env, runtime_cls, "getRuntime", "()Ljava/lang/Runtime;");
    jobject runtime = get_runtime != NULL
            ? (*env)->CallStaticObjectMethod(env, runtime_cls, get_runtime) : NULL;
    jlong heap_total = 0, heap_free = 0, heap_max = 0;
    if (runtime != NULL && !(*env)->ExceptionCheck(env)) {
        jclass cls = runtime_cls;
        jmethodID total = (*env)->GetMethodID(env, cls, "totalMemory", "()J");
        jmethodID free_mem = (*env)->GetMethodID(env, cls, "freeMemory", "()J");
        jmethodID max_mem = (*env)->GetMethodID(env, cls, "maxMemory", "()J");
        if (total && free_mem && max_mem) {
            heap_total = (*env)->CallLongMethod(env, runtime, total);
            heap_free = (*env)->CallLongMethod(env, runtime, free_mem);
            heap_max = (*env)->CallLongMethod(env, runtime, max_mem);
        }
    }
    clear_exception(env);

    jobject stacks = (*env)->CallStaticObjectMethod(env, thread_cls, all_stacks);
    if (stacks == NULL || (*env)->ExceptionCheck(env)) {
        clear_exception(env);
        report("VM_DIAG Thread.getAllStackTraces failed (possibly blocked at a VM safepoint)");
        if (runtime) (*env)->DeleteLocalRef(env, runtime);
        return;
    }
    jint thread_count = (*env)->CallIntMethod(env, stacks, map_size);
    clear_exception(env);
    char summary[320];
    snprintf(summary, sizeof(summary),
             "VM_DIAG sample=%d threads=%d heapUsed=%lldMB heapCommitted=%lldMB heapMax=%lldMB",
             sample, (int) thread_count,
             (long long) ((heap_total - heap_free) / (1024 * 1024)),
             (long long) (heap_total / (1024 * 1024)),
             (long long) (heap_max / (1024 * 1024)));
    report(summary);
    report_java_deadlocks(env);
    report_process_memory();

    jobject entries = (*env)->CallObjectMethod(env, stacks, entry_set);
    jobject iterator = entries ? (*env)->CallObjectMethod(env, entries, set_iterator) : NULL;
    clear_exception(env);
    int emitted = 0;
    while (iterator != NULL && (*env)->CallBooleanMethod(env, iterator, has_next)
            && emitted < 64) {
        jobject entry = (*env)->CallObjectMethod(env, iterator, next);
        jobject thread = entry ? (*env)->CallObjectMethod(env, entry, entry_key) : NULL;
        jobject trace = entry ? (*env)->CallObjectMethod(env, entry, entry_value) : NULL;
        clear_exception(env);
        if (thread != NULL && trace != NULL) {
            jstring name = (jstring) (*env)->CallObjectMethod(env, thread, get_name);
            jobject state = (*env)->CallObjectMethod(env, thread, get_state);
            jstring state_text = state ? (jstring) (*env)->CallObjectMethod(
                    env, state, object_to_string) : NULL;
            const char *name_chars = name ? (*env)->GetStringUTFChars(env, name, NULL) : NULL;
            const char *state_chars = state_text
                    ? (*env)->GetStringUTFChars(env, state_text, NULL) : NULL;
            char header[512];
            snprintf(header, sizeof(header), "VM_THREAD name=%s state=%s",
                    name_chars ? name_chars : "(unknown)",
                    state_chars ? state_chars : "(unknown)");
            report(header);
            if (name_chars) (*env)->ReleaseStringUTFChars(env, name, name_chars);
            if (state_chars) (*env)->ReleaseStringUTFChars(env, state_text, state_chars);

            jsize frame_count = (*env)->GetArrayLength(env, (jarray) trace);
            if (frame_count > 6) frame_count = 6;
            for (jsize i = 0; i < frame_count; i++) {
                jobject frame = (*env)->GetObjectArrayElement(
                        env, (jobjectArray) trace, i);
                jstring frame_text = frame ? (jstring) (*env)->CallObjectMethod(
                        env, frame, object_to_string) : NULL;
                const char *frame_chars = frame_text
                        ? (*env)->GetStringUTFChars(env, frame_text, NULL) : NULL;
                if (frame_chars != NULL) {
                    char line[1024];
                    snprintf(line, sizeof(line), "  at %.900s", frame_chars);
                    report(line);
                    (*env)->ReleaseStringUTFChars(env, frame_text, frame_chars);
                }
                if (frame_text) (*env)->DeleteLocalRef(env, frame_text);
                if (frame) (*env)->DeleteLocalRef(env, frame);
                clear_exception(env);
            }
            if (name) (*env)->DeleteLocalRef(env, name);
            if (state) (*env)->DeleteLocalRef(env, state);
            if (state_text) (*env)->DeleteLocalRef(env, state_text);
        }
        if (thread) (*env)->DeleteLocalRef(env, thread);
        if (trace) (*env)->DeleteLocalRef(env, trace);
        if (entry) (*env)->DeleteLocalRef(env, entry);
        clear_exception(env);
        emitted++;
    }

    if (iterator) (*env)->DeleteLocalRef(env, iterator);
    if (entries) (*env)->DeleteLocalRef(env, entries);
    (*env)->DeleteLocalRef(env, stacks);
    if (runtime) (*env)->DeleteLocalRef(env, runtime);
    (*env)->DeleteLocalRef(env, object_cls);
    (*env)->DeleteLocalRef(env, entry_cls);
    (*env)->DeleteLocalRef(env, iterator_cls);
    (*env)->DeleteLocalRef(env, set_cls);
    (*env)->DeleteLocalRef(env, map_cls);
    (*env)->DeleteLocalRef(env, runtime_cls);
    (*env)->DeleteLocalRef(env, thread_cls);
}

static void *jvm_watchdog_thread(void *unused) {
    (void) unused;
    JNIEnv *env = NULL;
    if (g_vm == NULL || (*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK
            || env == NULL) {
        report("VM_DIAG watchdog could not attach to embedded JVM");
        return NULL;
    }
    int sample = 0;
    while (!__atomic_load_n(&g_watchdog_stop, __ATOMIC_RELAXED)) {
        sleep(sample == 0 ? 12 : 20);
        if (__atomic_load_n(&g_watchdog_stop, __ATOMIC_RELAXED)) break;
        dump_game_vm_threads(env, ++sample);
    }
    (*g_vm)->DetachCurrentThread(g_vm);
    return NULL;
}

/* SDL3 refuses SDL_Init until SDL_SetMainReady has been called.
 * The Minecraft client is started by the embedded JVM rather than SDLActivity's
 * nativeRunMain(), so perform the equivalent readiness step on the JVM launch
 * thread immediately before invoking Minecraft's Java main(). */
static int prepare_sdl3_main_ready(void) {
    if (getenv("LITEJAVA_SDL3") == NULL) return 0;

    char path[1400];
    snprintf(path, sizeof path, "%s/libSDL3.so", g_native_lib_dir);
    dlerror();
    void *handle = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    if (handle == NULL) {
        const char *error = dlerror();
        char message[1800];
        snprintf(message, sizeof message, "SDL3 main readiness: dlopen failed for %s: %s",
                 path, error != NULL ? error : "unknown");
        report(message);
        return -1;
    }

    typedef void (*SDL_SetMainReady_fn)(void);
    dlerror();
    SDL_SetMainReady_fn set_main_ready =
            (SDL_SetMainReady_fn)dlsym(handle, "SDL_SetMainReady");
    const char *error = dlerror();
    if (error != NULL || set_main_ready == NULL) {
        char message[1200];
        snprintf(message, sizeof message, "SDL3 main readiness: SDL_SetMainReady unavailable: %s",
                 error != NULL ? error : "symbol not found");
        report(message);
        return -1;
    }

    set_main_ready();
    report("SDL3: SDL_SetMainReady called on Minecraft JVM launch thread before SDL_Init.");
    return 0;
}

static void launch_main(JNIEnv *env) {
    char internal[256];
    snprintf(internal, sizeof internal, "%s", g_main);
    for (char *p = internal; *p != '\0'; p++) {
        if (*p == '.') *p = '/';
    }
    char loading_msg[384];
    snprintf(loading_msg, sizeof loading_msg, "Loading Minecraft main class: %s", g_main);
    report(loading_msg);

    jclass main_cls = (*env)->FindClass(env, internal);
    if (main_cls == NULL) {
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionDescribe(env);
            clear_exception(env);
        }
        char missing_msg[384];
        snprintf(missing_msg, sizeof missing_msg,
                 "لم يُعثر على كلاس التشغيل: %s", g_main);
        report(missing_msg);

        jclass system_cls = (*env)->FindClass(env, "java/lang/System");
        if (system_cls != NULL) {
            jmethodID get_property = (*env)->GetStaticMethodID(
                    env, system_cls, "getProperty",
                    "(Ljava/lang/String;)Ljava/lang/String;");
            jstring property_name = (*env)->NewStringUTF(env, "java.class.path");
            if (get_property != NULL && property_name != NULL) {
                jstring property_value = (jstring)(*env)->CallStaticObjectMethod(
                        env, system_cls, get_property, property_name);
                if (property_value != NULL && !(*env)->ExceptionCheck(env)) {
                    const char *value = (*env)->GetStringUTFChars(env, property_value, NULL);
                    if (value != NULL) {
                        char cp_msg[5000];
                        snprintf(cp_msg, sizeof cp_msg,
                                 "JVM effective classpath: %.4700s", value);
                        report(cp_msg);
                        (*env)->ReleaseStringUTFChars(env, property_value, value);
                    }
                }
            }
            clear_exception(env);
        }
        return;
    }
    jmethodID main_id = (*env)->GetStaticMethodID(env, main_cls, "main", "([Ljava/lang/String;)V");
    if (main_id == NULL) {
        clear_exception(env);
        report("لم يُعثر على دالة main");
        return;
    }
    int count = 0;
    if (g_args[0] != '\0') {
        count = 1;
        for (const char *p = g_args; *p != '\0'; p++) {
            if (*p == '\n') count++;
        }
    }
    jclass str_cls = (*env)->FindClass(env, "java/lang/String");
    jobjectArray arr = (*env)->NewObjectArray(env, count, str_cls, NULL);
    char work[4096];
    snprintf(work, sizeof work, "%s", g_args);
    char *tok = work;
    for (int i = 0; i < count; i++) {
        char *nl = strchr(tok, '\n');
        if (nl != NULL) *nl = '\0';
        (*env)->SetObjectArrayElement(env, arr, i, (*env)->NewStringUTF(env, tok));
        if (nl != NULL) tok = nl + 1;
    }
    if (prepare_sdl3_main_ready() < 0) {
        report("SDL3: refusing to invoke Minecraft before SDL main readiness is established.");
        return;
    }
    report("بدء main");
    (*env)->CallStaticVoidMethod(env, main_cls, main_id, arr);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        clear_exception(env);
    }
    report("انتهى main");
}

/* Load PojavExec through the HotSpot class loader that owns GLFW itself.
 * The first unresolved JNI entry during Minecraft startup is
 * GLFW.nativeInitializeGLFWNativeBridge(). Loading the library with
 * CallbackBridge as the Runtime.loadLibrary0 caller can associate the native
 * library with a different class loader, leaving GLFW unable to resolve its
 * exported JNI symbol even though the .so was loaded successfully.
 *
 * FindClass does not initialize GLFW. Using the GLFW Class object here loads
 * PojavExec into the exact class loader that will resolve its native methods.
 * JNI_OnLoad then discovers CallbackBridge from that same game-side loader.
 */
static int load_pojavexec_for_game_vm(JNIEnv *env) {
    jclass glfw_class = (*env)->FindClass(env, "org/lwjgl/glfw/GLFW");
    if (glfw_class == NULL || (*env)->ExceptionCheck(env)) {
        /* LWJGL2 games do not ship GLFW and must not initialize PojavExec. */
        report("PojavExec: GLFW is absent; skipping Android GLFW bridge for LWJGL2");
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
        }
        return 1;
    }

    jclass bridge_class = (*env)->FindClass(env, "org/lwjgl/glfw/CallbackBridge");
    if (bridge_class == NULL || (*env)->ExceptionCheck(env)) {
        report("PojavExec: game CallbackBridge class is missing from the JVM classpath");
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionDescribe(env);
            (*env)->ExceptionClear(env);
        }
        (*env)->DeleteLocalRef(env, glfw_class);
        return -1;
    }

    /* Fabric Knot must expose both LWJGL's loader and GLFW from the same
     * system class loader. A split here makes LWJGL try to load PojavExec a
     * second time from another loader and produces "already loaded" errors. */
    jclass lwjgl_library_class = (*env)->FindClass(env, "org/lwjgl/system/Library");
    if (lwjgl_library_class != NULL && !(*env)->ExceptionCheck(env)) {
        jclass class_class = (*env)->FindClass(env, "java/lang/Class");
        jmethodID get_class_loader = class_class == NULL ? NULL :
                (*env)->GetMethodID(env, class_class, "getClassLoader",
                                    "()Ljava/lang/ClassLoader;");
        if (get_class_loader != NULL && !(*env)->ExceptionCheck(env)) {
            jobject glfw_loader = (*env)->CallObjectMethod(env, glfw_class, get_class_loader);
            jobject lwjgl_loader = (*env)->CallObjectMethod(env, lwjgl_library_class,
                                                              get_class_loader);
            if (!(*env)->ExceptionCheck(env) && glfw_loader != NULL && lwjgl_loader != NULL) {
                report((*env)->IsSameObject(env, glfw_loader, lwjgl_loader)
                        ? "PojavExec class-loader check: GLFW and LWJGL Library share one loader."
                        : "PojavExec class-loader warning: GLFW and LWJGL Library use different loaders.");
            } else {
                clear_exception(env);
                report("PojavExec class-loader check: unable to compare loader identities.");
            }
            if (glfw_loader != NULL) (*env)->DeleteLocalRef(env, glfw_loader);
            if (lwjgl_loader != NULL) (*env)->DeleteLocalRef(env, lwjgl_loader);
        } else {
            clear_exception(env);
            report("PojavExec class-loader check: Class.getClassLoader unavailable.");
        }
        if (class_class != NULL) (*env)->DeleteLocalRef(env, class_class);
        (*env)->DeleteLocalRef(env, lwjgl_library_class);
    } else {
        clear_exception(env);
        report("PojavExec class-loader check: org.lwjgl.system.Library not found.");
    }

    jclass runtime_class = (*env)->FindClass(env, "java/lang/Runtime");
    if (runtime_class == NULL || (*env)->ExceptionCheck(env)) {
        report("PojavExec: cannot resolve java.lang.Runtime");
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionDescribe(env);
            (*env)->ExceptionClear(env);
        }
        return -1;
    }

    jmethodID get_runtime = (*env)->GetStaticMethodID(
            env, runtime_class, "getRuntime", "()Ljava/lang/Runtime;");
    jmethodID load_library = (*env)->GetMethodID(
            env, runtime_class, "loadLibrary0", "(Ljava/lang/Class;Ljava/lang/String;)V");
    if (get_runtime == NULL || load_library == NULL || (*env)->ExceptionCheck(env)) {
        report("PojavExec: cannot resolve Runtime.loadLibrary0(Class, String)");
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionDescribe(env);
            (*env)->ExceptionClear(env);
        }
        return -1;
    }

    jobject runtime = (*env)->CallStaticObjectMethod(env, runtime_class, get_runtime);
    jstring library_name = (*env)->NewStringUTF(env, "pojavexec");
    if (runtime == NULL || library_name == NULL || (*env)->ExceptionCheck(env)) {
        report("PojavExec: cannot prepare game-classloader library load");
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionDescribe(env);
            (*env)->ExceptionClear(env);
        }
        return -1;
    }

    report("PojavExec: loading into the GLFW class loader before GLFW initialization");
    (*env)->CallVoidMethod(env, runtime, load_library, glfw_class, library_name);
    if ((*env)->ExceptionCheck(env)) {
        report("PojavExec: HotSpot class-loader load failed");
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
        return -1;
    }

    report("PojavExec: loaded by the Minecraft JVM class loader");
    (*env)->DeleteLocalRef(env, library_name);
    (*env)->DeleteLocalRef(env, runtime);
    (*env)->DeleteLocalRef(env, runtime_class);
    (*env)->DeleteLocalRef(env, bridge_class);
    (*env)->DeleteLocalRef(env, glfw_class);
    return 0;
}

/*
 * Preload the JDK's native filesystem dependency chain in the same Bionic
 * linker namespace as the embedded JVM. Loading libnet through Runtime from
 * the bootstrap loader can make the JVM report success while libnio.so,
 * loaded from Android's class-loader namespace, still cannot resolve its
 * DT_NEEDED entry for libnet.so.
 *
 * Keep the order explicit: libjava provides JDK JNI symbols, libnet depends
 * on the JDK base library, and libnio depends on libnet. A direct dlopen here
 * shares the namespace used by this JNI bridge and libjvm.
 */
static int preload_jdk_native_dependencies(void) {
    /* JDK 8's libjava.so has a DT_NEEDED dependency on libverify.so.
     * JDK 17 does not ship libverify.so, so it is optional across runtimes.
     * Loading it first when present keeps Java 8's native dependency chain
     * resolvable without changing the Java 17 order or LWJGL selection. */
    const char *names[] = {"libverify.so", "libjava.so", "libnet.so", "libnio.so"};
    const char *subdirs[] = {"lib/aarch64", "lib"};
    int status = 0;

    for (size_t i = 0; i < sizeof(names) / sizeof(names[0]); i++) {
        char path[1200];
        int found = 0;
        for (size_t j = 0; j < sizeof(subdirs) / sizeof(subdirs[0]); j++) {
            snprintf(path, sizeof path, "%s/%s/%s", g_home, subdirs[j], names[i]);
            if (access(path, R_OK) == 0) {
                found = 1;
                break;
            }
        }
        if (!found) {
            /* libverify is absent on newer JDKs (including Java 17). */
            if (strcmp(names[i], "libverify.so") != 0) {
                char message[1400];
                snprintf(message, sizeof message,
                         "JDK linker preload: %s not present under runtime home", names[i]);
                report(message);
                status = -1;
            }
            continue;
        }

        dlerror();
        void *loaded = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
        if (loaded == NULL) {
            const char *error = dlerror();
            char message[1800];
            snprintf(message, sizeof message,
                     "JDK linker preload: failed %s: %s",
                     names[i], error != NULL ? error : "unknown linker error");
            report(message);
            status = -1;
        } else {
            char message[1400];
            snprintf(message, sizeof message,
                     "JDK linker preload: %s loaded in the JVM linker namespace from %s",
                     names[i], path);
            report(message);
        }
    }
    return status;
}

typedef int32_t LiteVkResult;
typedef struct LiteVkApplicationInfo {
    uint32_t sType;
    const void *pNext;
    const char *pApplicationName;
    uint32_t applicationVersion;
    const char *pEngineName;
    uint32_t engineVersion;
    uint32_t apiVersion;
} LiteVkApplicationInfo;
typedef struct LiteVkInstanceCreateInfo {
    uint32_t sType;
    const void *pNext;
    uint32_t flags;
    const LiteVkApplicationInfo *pApplicationInfo;
    uint32_t enabledLayerCount;
    const char *const *ppEnabledLayerNames;
    uint32_t enabledExtensionCount;
    const char *const *ppEnabledExtensionNames;
} LiteVkInstanceCreateInfo;

static void log_vulkan_support(void) {
    if (getenv("LITEJAVA_SDL3") == NULL) return;
    void *loader = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (loader == NULL) {
        const char *error = dlerror();
        char message[320];
        snprintf(message, sizeof message, "VULKAN: Android loader unavailable: %s",
                 error != NULL ? error : "unknown");
        report(message);
        return;
    }

    LiteVkResult (*enumerate_version)(uint32_t *) =
            (LiteVkResult (*)(uint32_t *))dlsym(loader, "vkEnumerateInstanceVersion");
    LiteVkResult (*create_instance)(const LiteVkInstanceCreateInfo *, const void *, void **) =
            (LiteVkResult (*)(const LiteVkInstanceCreateInfo *, const void *, void **))
                    dlsym(loader, "vkCreateInstance");
    LiteVkResult (*enumerate_devices)(void *, uint32_t *, void **) =
            (LiteVkResult (*)(void *, uint32_t *, void **))
                    dlsym(loader, "vkEnumeratePhysicalDevices");
    void (*get_properties)(void *, void *) =
            (void (*)(void *, void *))dlsym(loader, "vkGetPhysicalDeviceProperties");
    void (*destroy_instance)(void *, const void *) =
            (void (*)(void *, const void *))dlsym(loader, "vkDestroyInstance");

    uint32_t instance_version = (1U << 22);
    if (enumerate_version != NULL && enumerate_version(&instance_version) != 0) {
        instance_version = (1U << 22);
    }
    char version_message[192];
    snprintf(version_message, sizeof version_message, "VULKAN: loader API=%u.%u.%u",
             instance_version >> 22, (instance_version >> 12) & 0x3ffU,
             instance_version & 0xfffU);
    report(version_message);

    if (create_instance == NULL || enumerate_devices == NULL ||
            get_properties == NULL || destroy_instance == NULL) {
        report("VULKAN: loader is missing required instance/device query functions");
        dlclose(loader);
        return;
    }

    LiteVkApplicationInfo app_info;
    memset(&app_info, 0, sizeof app_info);
    app_info.sType = 0; /* VK_STRUCTURE_TYPE_APPLICATION_INFO */
    app_info.pApplicationName = "LiteJavaLauncher";
    app_info.applicationVersion = 1;
    app_info.pEngineName = "LiteJavaLauncher";
    app_info.engineVersion = 1;
    app_info.apiVersion = (1U << 22);

    LiteVkInstanceCreateInfo create_info;
    memset(&create_info, 0, sizeof create_info);
    create_info.sType = 1; /* VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO */
    create_info.pApplicationInfo = &app_info;

    void *instance = NULL;
    LiteVkResult result = create_instance(&create_info, NULL, &instance);
    if (result != 0 || instance == NULL) {
        char message[160];
        snprintf(message, sizeof message, "VULKAN: vkCreateInstance failed with VkResult=%d",
                 (int)result);
        report(message);
        dlclose(loader);
        return;
    }

    uint32_t device_count = 0;
    result = enumerate_devices(instance, &device_count, NULL);
    if (result != 0 || device_count == 0 || device_count > 32) {
        char message[160];
        snprintf(message, sizeof message,
                 "VULKAN: no physical device returned (VkResult=%d count=%u)",
                 (int)result, device_count);
        report(message);
    } else {
        void **devices = (void **)calloc(device_count, sizeof(void *));
        if (devices != NULL && enumerate_devices(instance, &device_count, devices) == 0) {
            for (uint32_t i = 0; i < device_count; i++) {
                uint64_t properties[256];
                memset(properties, 0, sizeof properties);
                get_properties(devices[i], properties);
                uint32_t api = (uint32_t)properties[0];
                const char *name = (const char *)properties + 20;
                char message[420];
                snprintf(message, sizeof message, "VULKAN: device=%s API=%u.%u.%u",
                         name[0] != '\0' ? name : "unknown",
                         api >> 22, (api >> 12) & 0x3ffU, api & 0xfffU);
                report(message);
                if (api < ((1U << 22) | (2U << 12))) {
                    report("VULKAN_WARNING: physical device API is below 1.2; Minecraft 26.4 should use its OpenGL fallback.");
                } else {
                    report("VULKAN: physical device meets Minecraft 26.4's Vulkan 1.2 minimum.");
                }
            }
        }
        free(devices);
    }

    destroy_instance(instance, NULL);
    dlclose(loader);
}

static int preload_sdl3_runtime(void) {
    if (getenv("LITEJAVA_SDL3") == NULL) return 0;
    char path[1400];
    snprintf(path, sizeof path, "%s/libSDL3.so", g_native_lib_dir);
    dlerror();
    void *handle = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    if (handle == NULL) {
        const char *error = dlerror();
        char message[1800];
        snprintf(message, sizeof message, "SDL3 preload failed for %s: %s",
                 path, error != NULL ? error : "unknown");
        report(message);
        return -1;
    }
    report("SDL3: libSDL3.so is visible to the embedded JVM linker namespace.");
    return 0;
}

static void *g_sdl3_egl_proxy_handle = NULL;

/* Route SDL3's EGL loading through the compatibility proxy while keeping
 * libEGL as the owner of every real display, config, surface and context. */
static int prepare_sdl3_graphics_environment(void) {
    if (getenv("LITEJAVA_SDL3") == NULL) return 0;

    char egl_proxy[1400];
    char gl_library[1400];
    snprintf(egl_proxy, sizeof egl_proxy, "%s/liblitejava_sdl_egl.so", g_native_lib_dir);
    snprintf(gl_library, sizeof gl_library, "%s/liblitejava_gl.so", g_native_lib_dir);

    if (access(egl_proxy, R_OK) != 0) {
        report("SDL3 EGL proxy is missing from the APK native library directory.");
        return -1;
    }

    g_sdl3_egl_proxy_handle = dlopen(egl_proxy, RTLD_NOW | RTLD_GLOBAL);
    if (g_sdl3_egl_proxy_handle == NULL) {
        const char *error = dlerror();
        char message[1800];
        snprintf(message, sizeof message, "SDL3 EGL proxy load failed: %s",
                 error != NULL ? error : "unknown");
        report(message);
        return -1;
    }

    if (dlsym(g_sdl3_egl_proxy_handle, "eglChooseConfig") == NULL ||
        dlsym(g_sdl3_egl_proxy_handle, "eglCreateContext") == NULL ||
        dlsym(g_sdl3_egl_proxy_handle, "eglGetProcAddress") == NULL) {
        report("SDL3 EGL proxy is missing required EGL exports.");
        return -1;
    }

    if (setenv("SDL_EGL_LIBRARY", egl_proxy, 1) != 0) {
        report("SDL3 EGL proxy path could not be applied to SDL_EGL_LIBRARY.");
        return -1;
    }
    /* Minecraft 26.4.1 creates sampler objects during renderer startup.
     * NG-GL4ES defaults to advertising desktop GL 3.1 on this Qualcomm device,
     * which hides glGenSamplers from LWJGL even though its GLES3 backend exports
     * the GLES 3.0 implementation. Force the supported 3.3 compatibility level
     * before the translator is loaded. */
    if (setenv("LIBGL_ES", "3", 1) != 0 ||
        setenv("LIBGL_GL", "33", 1) != 0 ||
        setenv("LIBGL_USE_MC_COLOR", "1", 1) != 0 ||
        setenv("LIBGL_SRGB", "0", 1) != 0 ||
        setenv("LITEJAVA_RENDERER", "opengles3", 1) != 0) {
        report("SDL3 NG-GL4ES environment setup failed.");
        return -1;
    }

    if (access(gl_library, R_OK) == 0) {
        /* Load globally before SDL/LWJGL. NG-GL4ES resolves several GL entry
         * points through RTLD_DEFAULT, so a local SDL dlopen is insufficient. */
        dlerror();
        void *gl_handle = dlopen(gl_library, RTLD_NOW | RTLD_GLOBAL);
        if (gl_handle == NULL) {
            const char *error = dlerror();
            char message[1800];
            snprintf(message, sizeof message, "SDL3 NG-GL4ES preload failed: %s",
                     error != NULL ? error : "unknown");
            report(message);
            return -1;
        }
        if (dlsym(gl_handle, "glGenSamplers") == NULL) {
            report("SDL3 NG-GL4ES is missing the required glGenSamplers entry point.");
            return -1;
        }
        if (setenv("SDL_OPENGL_LIBRARY", gl_library, 1) != 0) {
            report("SDL3 OpenGL library path could not be applied.");
            return -1;
        }
        report("SDL3 NG-GL4ES preloaded RTLD_GLOBAL; LIBGL_ES=3 LIBGL_GL=33 LIBGL_USE_MC_COLOR=1 LIBGL_SRGB=0; glGenSamplers export verified.");
    } else {
        report("SDL3 NG-GL4ES library is unavailable; SDL will use its default OpenGL library.");
    }

    report("SDL3 EGL compatibility proxy enabled: GLES3 config/context retries are active.");
    return 0;
}

/* Child processes such as the JDK's jspawnhelper are exec'd separately
 * and do not inherit libraries already dlopen'd by the launcher process.
 * Expose the APK native directory so their linker can resolve libc++_shared.so. */
static void prepare_child_library_path(void) {
    const char *current = getenv("LD_LIBRARY_PATH");
    if (current != NULL && strstr(current, g_native_lib_dir) != NULL) return;

    char path[4096];
    int written = snprintf(path, sizeof(path), "%s%s%s",
            g_native_lib_dir,
            (current != NULL && current[0] != '\0') ? ":" : "",
            current != NULL ? current : "");
    if (written < 0 || (size_t) written >= sizeof(path)) {
        report("Child LD_LIBRARY_PATH could not be extended; jspawnhelper may miss libc++_shared.so.");
        return;
    }
    if (setenv("LD_LIBRARY_PATH", path, 1) != 0) {
        report("Failed to expose APK native libraries to child processes.");
        return;
    }
    report("APK native library directory added to LD_LIBRARY_PATH for JDK child processes.");
}

static void *jvm_thread(void *unused) {
    (void)unused;
    char dir_server[1100], dir_lib[1100], dir_arch[1100];
    char home_opt[1100], cp_opt[16500], lib_opt[3200];
    char tmp_opt[1100], user_opt[1100], jna_opt[1200];
    char fabric_system_libraries_opt[16384];
    snprintf(dir_server, sizeof dir_server, "%s/lib/aarch64/server", g_home);
    snprintf(dir_lib, sizeof dir_lib, "%s/lib", g_home);
    snprintf(dir_arch, sizeof dir_arch, "%s/lib/aarch64", g_home);
    prepare_child_library_path();
    int sdl3_mode = getenv("LITEJAVA_SDL3") != NULL;
    if (sdl3_mode && prepare_sdl3_graphics_environment() < 0) {
        report("SDL3 graphics proxy setup failed; continuing with the platform EGL defaults.");
    }
    /* The APK native library directory contains libc++_shared.so.
     * It must be loaded before libjvm on Android 12's linker namespace. */
    if (preload_android_cxx_runtime() < 0) {
        report("Embedded JVM may fail to load if its native dependencies require libc++_shared.so.");
    }
    for (int pass = 0; pass < 3; pass++) {
        preload_dir(dir_lib);
        preload_dir(dir_server);
    }
    if (preload_sdl3_runtime() < 0) {
        report("SDL3: preload failed; LWJGL will retry through java.library.path.");
    }

    void *handle = dlopen(g_libjvm, RTLD_NOW | RTLD_GLOBAL);
    if (handle == NULL) {
        snprintf(g_result, sizeof g_result, "فشل dlopen: %s", dlerror());
        report(g_result);
        sem_post(&g_done);
        return NULL;
    }
    int jdk_native_status = preload_jdk_native_dependencies();
    if (jdk_native_status < 0) {
        report("JDK linker preload warning: filesystem native dependencies may still fail");
    }

    CreateVM_t create = (CreateVM_t)dlsym(handle, "JNI_CreateJavaVM");
    if (create == NULL) {
        snprintf(g_result, sizeof g_result, "لم يُعثر على JNI_CreateJavaVM");
        report(g_result);
        sem_post(&g_done);
        return NULL;
    }

    snprintf(home_opt, sizeof home_opt, "-Djava.home=%s", g_home);
    snprintf(cp_opt, sizeof cp_opt, "-Djava.class.path=%s", g_classpath);
    long online_cpus = sysconf(_SC_NPROCESSORS_ONLN);
    int gc_threads = online_cpus >= 8 ? 3 : (online_cpus >= 4 ? 2 : 1);
    int xms_mb = g_xmx_mb / 4;
    if (xms_mb < 128) xms_mb = 128;
    if (xms_mb > 512) xms_mb = 512;

    JavaVMOption opts[27];
    opts[0].optionString = home_opt;
    opts[0].extraInfo = NULL;
    opts[1].optionString = cp_opt;
    opts[1].extraInfo = NULL;
    char xmx_opt[32], xms_opt[32], gc_threads_opt[48];
    snprintf(xmx_opt, sizeof xmx_opt, "-Xmx%dm", g_xmx_mb);
    snprintf(xms_opt, sizeof xms_opt, "-Xms%dm", xms_mb);
    snprintf(gc_threads_opt, sizeof gc_threads_opt, "-XX:ParallelGCThreads=%d", gc_threads);
    opts[2].optionString = xmx_opt;
    opts[2].extraInfo = NULL;
    /* LWJGL modules from the Android AAR live in nativeLibraryDir. Keep the
     * runtime's private lib directory first, then expose the packaged modules. */
    /* The ARM64 JDK stores its JNI libraries under lib/aarch64. */
    snprintf(lib_opt, sizeof lib_opt, "-Djava.library.path=%s:%s/lib:%s",
             dir_arch, g_home, g_native_lib_dir);
    opts[3].optionString = lib_opt;
    opts[3].extraInfo = NULL;
    snprintf(tmp_opt, sizeof tmp_opt, "-Djava.io.tmpdir=%s", g_tmp);
    opts[4].optionString = tmp_opt;
    opts[4].extraInfo = NULL;
    snprintf(user_opt, sizeof user_opt, "-Duser.dir=%s", g_game_dir);
    opts[5].optionString = user_opt;
    opts[5].extraInfo = NULL;
    snprintf(jna_opt, sizeof jna_opt, "-Djna.boot.library.path=%s", g_native_lib_dir);
    opts[6].optionString = jna_opt;
    opts[6].extraInfo = NULL;
    opts[7].optionString = "-Dorg.lwjgl.system.allocator=system";
    opts[7].extraInfo = NULL;
    opts[8].optionString = sdl3_mode
        ? "-Dorg.lwjgl.opengl.libname=liblitejava_gl.so"
        : "-Dorg.lwjgl.opengl.libname=libng_gl4es.so";
    opts[8].extraInfo = NULL;
    opts[9].optionString = "-Dorg.lwjgl.freetype.libname=libfreetype.so";
    opts[9].extraInfo = NULL;
    opts[10].optionString = xms_opt;
    opts[10].extraInfo = NULL;
    opts[11].optionString = "-XX:+UseG1GC";
    opts[11].extraInfo = NULL;
    opts[12].optionString = "-XX:MaxGCPauseMillis=200";
    opts[12].extraInfo = NULL;
    opts[13].optionString = gc_threads_opt;
    opts[13].extraInfo = NULL;
    opts[14].optionString = "-XX:ConcGCThreads=1";
    opts[14].extraInfo = NULL;
    opts[15].optionString = "-XX:+ParallelRefProcEnabled";
    opts[15].extraInfo = NULL;
    /* Diagnostics are opt-in at runtime, not inferred from the APK build type.
     * A Debug APK used for ordinary gameplay must stay free of watchdog/logging overhead. */
    const char *diagnostics_env = getenv("LITEJAVA_DEBUG_DIAGNOSTICS");
    int debug_diagnostics = diagnostics_env != NULL
            && strcmp(diagnostics_env, "1") == 0;
    int option_count = 16;
    if (debug_diagnostics) {
        opts[option_count].optionString = "-verbose:gc";
        opts[option_count++].extraInfo = NULL;
    }

    char glfw_width_opt[64], glfw_height_opt[64];
    snprintf(glfw_width_opt, sizeof glfw_width_opt, "-Dglfwstub.windowWidth=%d", g_touch_width);
    snprintf(glfw_height_opt, sizeof glfw_height_opt, "-Dglfwstub.windowHeight=%d", g_touch_height);
    opts[option_count].optionString = glfw_width_opt;
    opts[option_count++].extraInfo = NULL;
    opts[option_count].optionString = glfw_height_opt;
    opts[option_count++].extraInfo = NULL;

    char sdl_library_opt[96];
    char vulkan_library_opt[96];
    snprintf(sdl_library_opt, sizeof sdl_library_opt, "-Dorg.lwjgl.sdl.libname=SDL3");
    snprintf(vulkan_library_opt, sizeof vulkan_library_opt, "-Dorg.lwjgl.vulkan.libname=vulkan");
    opts[option_count].optionString = sdl_library_opt;
    opts[option_count++].extraInfo = NULL;
    opts[option_count].optionString = vulkan_library_opt;
    opts[option_count++].extraInfo = NULL;

    /* Fabric Loader's standard client profile supplies this JVM property. */
    char fabric_emu_opt[] = "-DFabricMcEmu= net.minecraft.client.main.Main ";
    opts[option_count].optionString = fabric_emu_opt;
    opts[option_count++].extraInfo = NULL;

    if (debug_diagnostics) {
        opts[option_count].optionString = "-Dorg.lwjgl.util.Debug=true";
        opts[option_count++].extraInfo = NULL;
        opts[option_count].optionString = "-Dorg.lwjgl.util.DebugLoader=true";
        opts[option_count++].extraInfo = NULL;
        opts[option_count].optionString = "-Dorg.lwjgl.util.DebugFunctions=true";
        opts[option_count++].extraInfo = NULL;
    }

    const char *fabric_libraries = getenv("LITEJAVA_FABRIC_SYSTEM_LIBRARIES");
    if (!sdl3_mode && fabric_libraries != NULL && fabric_libraries[0] != '\0') {
        int written = snprintf(fabric_system_libraries_opt,
                               sizeof fabric_system_libraries_opt,
                               "-Dfabric.systemLibraries=%s", fabric_libraries);
        if (written < 0 || (size_t)written >= sizeof fabric_system_libraries_opt) {
            report("Fabric system library property exceeded the JVM option buffer; skipping it.");
        } else {
            opts[option_count].optionString = fabric_system_libraries_opt;
            opts[option_count++].extraInfo = NULL;
            report("Fabric system library property enabled for bundled Android LWJGL jars.");
        }
    }

    /* Route Fabric and Quilt to the selected profile's isolated mods directory. */
    char mods_folder_opt[4352];
    const char *mods_dir_env = getenv("LITEJAVA_MODS_DIR");
    const char *mods_loader_env = getenv("LITEJAVA_MODS_LOADER");
    if (mods_dir_env != NULL && mods_dir_env[0] != '\0'
            && mods_loader_env != NULL
            && (strcmp(mods_loader_env, "fabric") == 0
                || strcmp(mods_loader_env, "quilt") == 0)) {
        const char *property = strcmp(mods_loader_env, "fabric") == 0
                ? "-Dfabric.modsFolder=" : "-Dloader.modsDir=";
        int written = snprintf(mods_folder_opt, sizeof mods_folder_opt,
                               "%s%s", property, mods_dir_env);
        if (written > 0 && (size_t)written < sizeof mods_folder_opt
                && strchr(mods_dir_env, '\n') == NULL
                && strchr(mods_dir_env, '\r') == NULL) {
            opts[option_count].optionString = mods_folder_opt;
            opts[option_count++].extraInfo = NULL;
            report("Profile-specific Fabric/Quilt mods directory enabled.");
        } else {
            report("Profile-specific mods directory was invalid or too long; skipping JVM property.");
        }
    }

    char tuning_msg[240];
    snprintf(tuning_msg, sizeof tuning_msg,
             "JVM performance: Xms=%dMB Xmx=%dMB G1GC, GC workers=%d+1, CPUs=%ld",
             xms_mb, g_xmx_mb, gc_threads, online_cpus);
    if (sdl3_mode) {
        report("SDL3 route: GLFW properties are not used; Vulkan is preferred and OpenGL fallback is available.");
    } else {
        report("Pojav resolution scale: GLFW window properties match the scaled Surface.");
    }
    report(tuning_msg);

    JavaVMInitArgs vm_args;
    vm_args.version = JNI_VERSION_1_6;
    vm_args.nOptions = option_count;
    vm_args.options = opts;
    vm_args.ignoreUnrecognized = JNI_TRUE;

    JNIEnv *env = NULL;
    /* Clear immediately before VM creation so HotSpot snapshots a clean environment. */
    if (sdl3_mode && clear_sodium_pojav_markers_native() < 0) {
        snprintf(g_result, sizeof g_result,
                 "تعذر تنظيف متغيرات Pojav قبل إنشاء JVM الخاص بمسار SDL3");
        report(g_result);
        sem_post(&g_done);
        return NULL;
    }
    jint rc = create(&g_vm, (void **)&env, &vm_args);
    if (rc != JNI_OK || env == NULL) {
        snprintf(g_result, sizeof g_result, "JNI_CreateJavaVM أعاد الرمز %d", (int)rc);
        report(g_result);
        sem_post(&g_done);
        return NULL;
    }

    litejava_crash_install();   /* HotSpot has just installed its own handlers; chain on top of them */

    /* Validate Sodium's actual view of the environment before any game classes load. */
    if (sdl3_mode && verify_sodium_pojav_markers_in_vm(env) < 0) {
        snprintf(g_result, sizeof g_result,
                 "تم إيقاف التشغيل: JVM ما زال يرى متغيرات كشف Pojav الخاصة بـ Sodium");
        report(g_result);
        sem_post(&g_done);
        (*g_vm)->DetachCurrentThread(g_vm);
        return NULL;
    }

    /* Register the embedded HotSpot VM with PojavExec before GLFW initializes.
     * Do not rely on Android ART's earlier System.loadLibrary call: each VM
     * must load the bridge through its own owning class loader.
     */
    int pojavexec_status = sdl3_mode ? 1 : load_pojavexec_for_game_vm(env);
    if (sdl3_mode) {
        report("SDL3 route: PojavExec and GLFW native initialization skipped.");
    }
    if (pojavexec_status < 0) {
        snprintf(g_result, sizeof g_result,
                 "JVM أُنشئ لكن تعذر تحميل PojavExec داخل JVM اللعبة");
        report(g_result);
        sem_post(&g_done);
        (*g_vm)->DetachCurrentThread(g_vm);
        return NULL;
    }

    /* LWJGL2 has no GLFW and continues through the legacy GL4ES path.
     * Only dump the post-load map when the LWJGL3 bridge was actually loaded. */
    if (pojavexec_status == 0) {
        litejava_crash_dump_maps("after-game-pojavexec-load");
    }

    jclass sys = (*env)->FindClass(env, "java/lang/System");
    jmethodID get_prop = NULL;
    if (sys != NULL) {
        get_prop = (*env)->GetStaticMethodID(env, sys, "getProperty",
                                             "(Ljava/lang/String;)Ljava/lang/String;");
    }
    if (get_prop == NULL) {
        clear_exception(env);
        snprintf(g_result, sizeof g_result, "JVM أُنشئ لكن تعذّر الوصول إلى System");
        report(g_result);
        sem_post(&g_done);
        (*g_vm)->DetachCurrentThread(g_vm);
        return NULL;
    }
    jstring key = (*env)->NewStringUTF(env, "java.version");
    jobject val = (*env)->CallStaticObjectMethod(env, sys, get_prop, key);
    if (val == NULL || (*env)->ExceptionCheck(env)) {
        clear_exception(env);
        snprintf(g_result, sizeof g_result, "JVM أُنشئ لكن فشل استدعاء getProperty");
    } else {
        const char *v = (*env)->GetStringUTFChars(env, (jstring)val, NULL);
        snprintf(g_result, sizeof g_result, "JVM يعمل، java.version=%s", v);
        (*env)->ReleaseStringUTFChars(env, (jstring)val, v);
    }
    report(g_result);
    sem_post(&g_done);

    if (debug_diagnostics) {
        pthread_t watchdog;
        __atomic_store_n(&g_watchdog_stop, 0, __ATOMIC_RELAXED);
        if (pthread_create(&watchdog, NULL, jvm_watchdog_thread, NULL) == 0) {
            pthread_detach(watchdog);
            report("VM_DIAG watchdog started by explicit diagnostics opt-in");
        } else {
            report("VM_DIAG watchdog thread creation failed");
        }
    } else {
        report("VM_DIAG watchdog disabled for normal launch");
    }

    launch_main(env);
    __atomic_store_n(&g_watchdog_stop, 1, __ATOMIC_RELAXED);
    (*g_vm)->DetachCurrentThread(g_vm);
    return NULL;
}


static const char *start_once(const char *home, const char *libjvm, const char *classpath,
                              const char *main_cls, const char *args, const char *log, const char *temp_dir, const char *game_dir, const char *native_lib_dir) {
    if (g_started) return "JVM مشغّل مسبقاً في هذه الجلسة";
    g_started = 1;
    snprintf(g_home, sizeof g_home, "%s", home);
    snprintf(g_libjvm, sizeof g_libjvm, "%s", libjvm);
    snprintf(g_classpath, sizeof g_classpath, "%s", classpath);
    snprintf(g_main, sizeof g_main, "%s", main_cls);
    snprintf(g_args, sizeof g_args, "%s", args);
    snprintf(g_log, sizeof g_log, "%s", log);
    snprintf(g_tmp, sizeof g_tmp, "%s", temp_dir);
    snprintf(g_game_dir, sizeof g_game_dir, "%s", game_dir);
    snprintf(g_native_lib_dir, sizeof g_native_lib_dir, "%s", native_lib_dir);
    if (chdir(g_game_dir) != 0) {
        snprintf(g_result, sizeof g_result, "تعذر تغيير مجلد التشغيل إلى: %s", g_game_dir);
        return g_result;
    }
    int fd = open(g_log, O_WRONLY | O_CREAT | O_APPEND, 0644);
    if (fd >= 0) {
        dup2(fd, 1);
        dup2(fd, 2);
        close(fd);
    }
    if (getenv("LITEJAVA_SDL3") != NULL) {
        log_vulkan_support();
    }
    snprintf(g_result, sizeof g_result, "لم يكتمل بعد");
    if (sem_init(&g_done, 0, 0) != 0) return "تعذر تهيئة semaphore";
    pthread_t tid;
    if (pthread_create(&tid, NULL, jvm_thread, NULL) != 0) return "تعذر إنشاء thread للـ JVM";
    pthread_detach(tid);
    struct timespec ts;
    clock_gettime(CLOCK_REALTIME, &ts);
    ts.tv_sec += 60;
    if (sem_timedwait(&g_done, &ts) != 0) return "انتهت المهلة قبل اكتمال JVM";
    return g_result;
}

JNIEXPORT jstring JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_startJvm(JNIEnv *env, jclass clazz, jstring javaHome,
                                                  jstring libjvmPath, jstring classpath,
                                                  jstring mainClass, jstring args, jstring logPath,
                                                  jint ramMb, jstring tempDir, jstring gameDir, jstring nativeLibDir) {
    (void)clazz;
    long page_count = sysconf(_SC_PHYS_PAGES);
    long page_size = sysconf(_SC_PAGESIZE);
    long long total_ram_mb = page_count > 0 && page_size > 0
            ? ((long long) page_count * (long long) page_size) / (1024 * 1024) : 0;
    /* Java already applies the same physical-RAM ceiling as the visible slider.
     * Do not apply a second fixed cap here: it would make JVM -Xmx differ from the selection. */
    g_xmx_mb = ramMb < 512 ? 512 : (int)ramMb;
    char heap_message[160];
    snprintf(heap_message, sizeof(heap_message),
             "JVM heap selection: Xmx=%dMB totalRAM=%lldMB",
             g_xmx_mb, total_ram_mb);
    report(heap_message);
    const char *s_home = (*env)->GetStringUTFChars(env, javaHome, NULL);
    const char *s_lib = (*env)->GetStringUTFChars(env, libjvmPath, NULL);
    const char *s_cp = (*env)->GetStringUTFChars(env, classpath, NULL);
    const char *s_main = (*env)->GetStringUTFChars(env, mainClass, NULL);
    const char *s_args = (*env)->GetStringUTFChars(env, args, NULL);
    const char *s_log = (*env)->GetStringUTFChars(env, logPath, NULL);
    const char *s_tmp = (*env)->GetStringUTFChars(env, tempDir, NULL);
    const char *s_game = (*env)->GetStringUTFChars(env, gameDir, NULL);
    const char *s_native = (*env)->GetStringUTFChars(env, nativeLibDir, NULL);
    const char *status = start_once(s_home, s_lib, s_cp, s_main, s_args, s_log, s_tmp, s_game, s_native);
    (*env)->ReleaseStringUTFChars(env, javaHome, s_home);
    (*env)->ReleaseStringUTFChars(env, libjvmPath, s_lib);
    (*env)->ReleaseStringUTFChars(env, classpath, s_cp);
    (*env)->ReleaseStringUTFChars(env, mainClass, s_main);
    (*env)->ReleaseStringUTFChars(env, args, s_args);
    (*env)->ReleaseStringUTFChars(env, logPath, s_log);
    (*env)->ReleaseStringUTFChars(env, tempDir, s_tmp);
    (*env)->ReleaseStringUTFChars(env, gameDir, s_game);
    (*env)->ReleaseStringUTFChars(env, nativeLibDir, s_native);
    return (*env)->NewStringUTF(env, status);
}

#include <android/native_window_jni.h>
#include <stdlib.h>

static ANativeWindow *g_window = NULL;
static pthread_mutex_t g_window_lock = PTHREAD_MUTEX_INITIALIZER;

/* Safe window reference API for the separate LWJGL3 bridge. */
__attribute__((visibility("default")))
ANativeWindow *litejava_acquire_window(void) {
    pthread_mutex_lock(&g_window_lock);
    ANativeWindow *w = g_window;
    if (w != NULL) ANativeWindow_acquire(w);
    pthread_mutex_unlock(&g_window_lock);
    return w;
}

__attribute__((visibility("default")))
void litejava_release_window(ANativeWindow *w) {
    if (w != NULL) ANativeWindow_release(w);
}

JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_setSurface(JNIEnv *env, jclass cls, jobject surface) {
    (void)cls;
    ANativeWindow *w = ANativeWindow_fromSurface(env, surface);
    if (w == NULL) return;

    pthread_mutex_lock(&g_window_lock);
    ANativeWindow *old = g_window;
    g_window = w;
    char buf[32];
    snprintf(buf, sizeof buf, "%p", (void *)w);
    setenv("LITEJAVA_WINDOW", buf, 1);
    pthread_mutex_unlock(&g_window_lock);

    if (old != NULL) ANativeWindow_release(old);
}

JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_clearSurface(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;

    pthread_mutex_lock(&g_window_lock);
    ANativeWindow *old = g_window;
    g_window = NULL;
    unsetenv("LITEJAVA_WINDOW");
    pthread_mutex_unlock(&g_window_lock);

    if (old != NULL) ANativeWindow_release(old);
}

/* ---- Touch input: Android side writes X11-style events, LWJGL reads them ---- */

touch_queue_t g_touch = { PTHREAD_MUTEX_INITIALIZER, 0, 0, {{0, 0, 0, 0, 0}}, 427, 240, 0, 0, 0, 0 };

extern jint JNICALL lwjgl_common_OnLoad(JavaVM *vm, void *reserved);
extern int litejava_cxx_runtime_anchor(void);

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    // Force-load and validate libc++_shared before an embedded JDK (notably Java 25)
    // attempts to dlopen libjvm.so with the same Android linker namespace.
    if (litejava_cxx_runtime_anchor() != 1) {
        report("Android libc++_shared runtime initialization failed");
        return JNI_ERR;
    }
    report("Android libc++_shared runtime is available in the app linker namespace");

    char buf[32];
    snprintf(buf, sizeof buf, "%p", (void *)&g_touch);
    setenv("LITEJAVA_TOUCH", buf, 1);

    if (lwjgl_common_OnLoad(vm, reserved) == JNI_ERR)
        return JNI_ERR;

    return JNI_VERSION_1_6;
}

static void queue_xevent_locked(int type, int x, int y, int button, int state) {
    /* Drop stale consecutive cursor positions when the game event loop lags.
     * Never merge across key, button, or focus events: their order is significant. */
    if (type == 6 && g_touch.count > 0) {
        unsigned last_idx = (g_touch.head + g_touch.count - 1) % TOUCH_QUEUE_CAP;
        touch_xevent_t *last = &g_touch.ev[last_idx];
        if (last->type == 6) {
            last->x = x;
            last->y = y;
            last->button = button;
            last->state = state;
            last->atom = 0;
            return;
        }
    }
    if (g_touch.count < TOUCH_QUEUE_CAP) {
        unsigned idx = (g_touch.head + g_touch.count) % TOUCH_QUEUE_CAP;
        touch_xevent_t *e = &g_touch.ev[idx];
        e->type = type;
        e->x = x;
        e->y = y;
        e->button = button;
        e->state = state;
        e->atom = 0;
        g_touch.count++;
    }
}

static void queue_xevent(int type, int x, int y, int button, int state) {
    pthread_mutex_lock(&g_touch.lock);
    queue_xevent_locked(type, x, y, button, state);
    pthread_mutex_unlock(&g_touch.lock);
}

static void clamp_virtual_cursor(void) {
    if (g_touch.vx < 0) g_touch.vx = 0;
    if (g_touch.vx >= g_touch_width) g_touch.vx = g_touch_width - 1;
    if (g_touch.vy < 0) g_touch.vy = 0;
    if (g_touch.vy >= g_touch_height) g_touch.vy = g_touch_height - 1;
}

int litejava_get_display_width(void) {
    return g_touch_width;
}

int litejava_get_display_height(void) {
    return g_touch_height;
}

JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_setDisplaySize(
        JNIEnv *env, jclass cls, jint width, jint height) {
    (void)env;
    (void)cls;
    if (width < 2 || width > 8192 || height < 2 || height > 8192) return;

    pthread_mutex_lock(&g_touch.lock);
    g_touch_width = width;
    g_touch_height = height;
    g_touch.vx = width / 2;
    g_touch.vy = height / 2;
    g_touch.tx = g_touch.vx;
    g_touch.ty = g_touch.vy;
    clamp_virtual_cursor();
    pthread_mutex_unlock(&g_touch.lock);

    char message[128];
    snprintf(message, sizeof message, "Native display size: %dx%d", width, height);
    report(message);
}

/* kind: 0 = move, 1 = finger down, 2 = finger up (or cancel). Coordinates are in game pixels. */
/* In menus the mouse is free: touches are absolute, so buttons get tapped where the finger is.
   In game the mouse is grabbed (LWJGL keeps warping it): touches are relative to the virtual cursor. */
JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_pushTouch(JNIEnv *env, jclass cls, jint kind, jint x, jint y) {
    (void)env;
    (void)cls;
    static unsigned long touch_diag_count = 0;
    int diag = 0, diag_grabbed = 0, diag_vx = 0, diag_vy = 0;
    unsigned diag_queue = 0;
    pthread_mutex_lock(&g_touch.lock);
    int grabbed = g_touch.grabbed;   /* the real grab state reported by LWJGL */
    if (kind == 1) {
        if (!grabbed) {
            g_touch.vx = x;
            g_touch.vy = y;
            clamp_virtual_cursor();
        }
        g_touch.tx = x;
        g_touch.ty = y;
        queue_xevent_locked(6, g_touch.vx, g_touch.vy, 0, 0);
        if (!grabbed) queue_xevent_locked(4, g_touch.vx, g_touch.vy, 1, 0);  /* in game, Java sends the button */
    } else if (kind == 0) {
        if (grabbed) {
            g_touch.vx += x - g_touch.tx;
            g_touch.vy += y - g_touch.ty;
        } else {
            g_touch.vx = x;
            g_touch.vy = y;
        }
        if (!grabbed) clamp_virtual_cursor();
        g_touch.tx = x;
        g_touch.ty = y;
        queue_xevent_locked(6, g_touch.vx, g_touch.vy, 0, 0x100);
    } else if (kind == 2) {
        queue_xevent_locked(6, g_touch.vx, g_touch.vy, 0, 0x100);
        if (!grabbed) queue_xevent_locked(5, g_touch.vx, g_touch.vy, 1, 0x100);
    }
    touch_diag_count++;
    if (kind == 1 || kind == 2 || (kind == 0 && (touch_diag_count % 32UL) == 0)) {
        diag = 1;
        diag_grabbed = grabbed;
        diag_vx = g_touch.vx;
        diag_vy = g_touch.vy;
        diag_queue = g_touch.count;
    }
    pthread_mutex_unlock(&g_touch.lock);
    if (diag) {
        char message[240];
        snprintf(message, sizeof(message),
                 "TOUCH_NATIVE kind=%d mapped=(%d,%d) virtual=(%d,%d) grabbed=%d queue=%u",
                 (int) kind, (int) x, (int) y, diag_vx, diag_vy,
                 diag_grabbed, diag_queue);
        report(message);
    }
}

/* Android back button -> Esc. X11 keycode 9 is Esc (evdev 1 + 8). */
#define KEYCODE_ESCAPE 9

JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_pushKey(JNIEnv *env, jclass cls, jboolean down) {
    (void)env;
    (void)cls;
    /* LWJGL ignores keys until the display has focus. Send one FocusIn (type 9) first. */
    static int focus_sent = 0;
    if (!focus_sent) {
        focus_sent = 1;
        queue_xevent(9, 0, 0, 0, 0);
    }
    queue_xevent(down ? 2 : 3, 0, 0, KEYCODE_ESCAPE, 0);  /* KeyPress = 2, KeyRelease = 3 */
}

/* Generic key press/release for on-screen controls. keycode is an X11 keycode (evdev + 8). */
JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_pushKeyCode(JNIEnv *env, jclass cls, jint keycode, jboolean down) {
    (void)env;
    (void)cls;
    static int focus_sent_keys = 0;
    if (!focus_sent_keys) {
        focus_sent_keys = 1;
        queue_xevent(9, 0, 0, 0, 0);   /* FocusIn so LWJGL accepts keyboard events */
    }
    queue_xevent(down ? 2 : 3, 0, 0, (int)keycode, 0);
}

/* Mouse button at the virtual cursor: button 1 = left (break), 3 = right (place). */
JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_pushMouseButton(JNIEnv *env, jclass cls, jint button, jboolean down) {
    (void)env;
    (void)cls;
    pthread_mutex_lock(&g_touch.lock);
    queue_xevent_locked(down ? 4 : 5, g_touch.vx, g_touch.vy, (int)button, 0);
    pthread_mutex_unlock(&g_touch.lock);
}

JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_pushMouseMove(JNIEnv *env, jclass cls, jint dx, jint dy) {
    (void)env;
    (void)cls;
    pthread_mutex_lock(&g_touch.lock);
    g_touch.vx += (int)dx;
    g_touch.vy += (int)dy;
    if (!g_touch.grabbed) clamp_virtual_cursor();
    queue_xevent_locked(6, g_touch.vx, g_touch.vy, 0, 0x100);
    pthread_mutex_unlock(&g_touch.lock);
}

JNIEXPORT jboolean JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_isGrabbed(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    return g_touch.grabbed ? JNI_TRUE : JNI_FALSE;
}

/* Tell LWJGL the window has focus. Without it Minecraft pauses at world start (the "Game Menu"). */
JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_pushFocusIn(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    queue_xevent(9, 0, 0, 0, 0);
}
