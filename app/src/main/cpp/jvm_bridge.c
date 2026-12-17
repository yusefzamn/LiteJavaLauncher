#include <stdatomic.h>
#include <pthread.h>
#include <dirent.h>
#include <dlfcn.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <jni.h>
#include <android/log.h>
#include <semaphore.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include "touch_queue.h"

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
static char g_result[600];

static void preload_dir(const char *dir) {
    DIR *d = opendir(dir);
    if (d == NULL) return;
    struct dirent *e;
    char path[1280];
    while ((e = readdir(d)) != NULL) {
        size_t n = strlen(e->d_name);
        if (n < 4 || strcmp(e->d_name + n - 3, ".so") != 0) continue;
        snprintf(path, sizeof path, "%s/%s", dir, e->d_name);
        dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    }
    closedir(d);
}

static void clear_exception(JNIEnv *env) {
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
}

static void report(const char *msg) {
    fprintf(stderr, "[LiteJava] %s\n", msg);
    fflush(stderr);
}

static void launch_main(JNIEnv *env) {
    char internal[256];
    snprintf(internal, sizeof internal, "%s", g_main);
    for (char *p = internal; *p != '\0'; p++) {
        if (*p == '.') *p = '/';
    }
    jclass main_cls = (*env)->FindClass(env, internal);
    if (main_cls == NULL) {
        clear_exception(env);
        report("لم يُعثر على كلاس التشغيل");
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
    report("بدء main");
    (*env)->CallStaticVoidMethod(env, main_cls, main_id, arr);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        clear_exception(env);
    }
    report("انتهى main");
}

static void *jvm_thread(void *unused) {
    (void)unused;
    char dir_server[1100], dir_lib[1100], home_opt[1100], cp_opt[16500], lib_opt[1200];
    snprintf(dir_server, sizeof dir_server, "%s/lib/server", g_home);
    snprintf(dir_lib, sizeof dir_lib, "%s/lib", g_home);
    for (int pass = 0; pass < 3; pass++) {
        preload_dir(dir_lib);
        preload_dir(dir_server);
    }

    void *handle = dlopen(g_libjvm, RTLD_NOW | RTLD_GLOBAL);
    if (handle == NULL) {
        snprintf(g_result, sizeof g_result, "فشل dlopen: %s", dlerror());
        report(g_result);
        sem_post(&g_done);
        return NULL;
    }
    CreateVM_t create = (CreateVM_t)dlsym(handle, "JNI_CreateJavaVM");
    if (create == NULL) {
        snprintf(g_result, sizeof g_result, "لم يُعثر على JNI_CreateJavaVM");
        report(g_result);
        sem_post(&g_done);
        return NULL;
    }

    snprintf(home_opt, sizeof home_opt, "-Djava.home=%s", g_home);
    char tmp_opt[512];
    char jna_opt[512];
    char netty_opt[512];
    char dir_opt[512];
    snprintf(cp_opt, sizeof cp_opt, "-Djava.class.path=%s", g_classpath);
    snprintf(tmp_opt, sizeof tmp_opt, "-Djava.io.tmpdir=/storage/emulated/0/LiteJavaLauncher/tmp");
    mkdir("/data/user/0/com.litejava.launcher.debug/cache/jna", 0755);
snprintf(jna_opt, sizeof jna_opt, "-Djna.tmpdir=/data/user/0/com.litejava.launcher.debug/cache/jna");
    snprintf(netty_opt, sizeof netty_opt, "-Dio.netty.tmpdir=/storage/emulated/0/LiteJavaLauncher/tmp");
    snprintf(dir_opt, sizeof dir_opt, "-Duser.dir=/storage/emulated/0/LiteJavaLauncher/game");
    setenv("TMPDIR", "/storage/emulated/0/LiteJavaLauncher/tmp", 1);
    JavaVMOption opts[8];
    opts[0].optionString = home_opt;
    opts[0].extraInfo = NULL;
    opts[1].optionString = cp_opt;
    opts[1].extraInfo = NULL;
    opts[2].optionString = "-Xmx512m";
    opts[2].extraInfo = NULL;
    snprintf(lib_opt, sizeof lib_opt, "-Djava.library.path=%s/lib", g_home);
    opts[3].optionString = lib_opt;
    opts[3].extraInfo = NULL;
    opts[4].optionString = tmp_opt;
    opts[4].extraInfo = NULL;
    opts[5].optionString = jna_opt;
    opts[5].extraInfo = NULL;
    opts[6].optionString = netty_opt;
    opts[6].extraInfo = NULL;
    opts[7].optionString = dir_opt;
    opts[7].extraInfo = NULL;
    JavaVMInitArgs vm_args;
    vm_args.version = JNI_VERSION_1_6;
    vm_args.nOptions = 8;
    vm_args.options = opts;
    vm_args.ignoreUnrecognized = JNI_TRUE;

    JNIEnv *env = NULL;
    jint rc = create(&g_vm, (void **)&env, &vm_args);
    if (rc != JNI_OK || env == NULL) {
        snprintf(g_result, sizeof g_result, "JNI_CreateJavaVM أعاد الرمز %d", (int)rc);
        report(g_result);
        sem_post(&g_done);
        return NULL;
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
    launch_main(env);
    (*g_vm)->DetachCurrentThread(g_vm);
    return NULL;
}

static const char *start_once(const char *home, const char *libjvm, const char *classpath,
                              const char *main_cls, const char *args, const char *log) {
    if (g_started) return "JVM مشغّل مسبقاً في هذه الجلسة";
    g_started = 1;
    snprintf(g_home, sizeof g_home, "%s", home);
    snprintf(g_libjvm, sizeof g_libjvm, "%s", libjvm);
    snprintf(g_classpath, sizeof g_classpath, "%s", classpath);
    snprintf(g_main, sizeof g_main, "%s", main_cls);
    snprintf(g_args, sizeof g_args, "%s", args);
    snprintf(g_log, sizeof g_log, "%s", log);
    int fd = open(g_log, O_WRONLY | O_CREAT | O_TRUNC, 0644);
    if (fd >= 0) {
        dup2(fd, 1);
        dup2(fd, 2);
        close(fd);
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
                                                  jstring mainClass, jstring args, jstring logPath) {
    (void)clazz;
    const char *s_home = (*env)->GetStringUTFChars(env, javaHome, NULL);
    const char *s_lib = (*env)->GetStringUTFChars(env, libjvmPath, NULL);
    const char *s_cp = (*env)->GetStringUTFChars(env, classpath, NULL);
    const char *s_main = (*env)->GetStringUTFChars(env, mainClass, NULL);
    const char *s_args = (*env)->GetStringUTFChars(env, args, NULL);
    const char *s_log = (*env)->GetStringUTFChars(env, logPath, NULL);
    const char *status = start_once(s_home, s_lib, s_cp, s_main, s_args, s_log);
    (*env)->ReleaseStringUTFChars(env, javaHome, s_home);
    (*env)->ReleaseStringUTFChars(env, libjvmPath, s_lib);
    (*env)->ReleaseStringUTFChars(env, classpath, s_cp);
    (*env)->ReleaseStringUTFChars(env, mainClass, s_main);
    (*env)->ReleaseStringUTFChars(env, args, s_args);
    (*env)->ReleaseStringUTFChars(env, logPath, s_log);
    return (*env)->NewStringUTF(env, status);
}

#include <android/native_window_jni.h>
#include <stdlib.h>

static ANativeWindow *g_window = NULL;

JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_setSurface(JNIEnv *env, jclass cls, jobject surface) {
    (void)cls;
    ANativeWindow *w = ANativeWindow_fromSurface(env, surface);
    if (w == NULL) return;
    if (g_window != NULL) ANativeWindow_release(g_window);
    g_window = w;
    char buf[32];
    snprintf(buf, sizeof buf, "%p", (void *)w);
    setenv("LITEJAVA_WINDOW", buf, 1);
}

JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_clearSurface(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    if (g_window != NULL) {
        ANativeWindow_release(g_window);
        g_window = NULL;
    }
    unsetenv("LITEJAVA_WINDOW");
}

/* ---- Touch input: Android side writes X11-style events, LWJGL reads them ---- */

touch_queue_t g_touch = { PTHREAD_MUTEX_INITIALIZER, 0, 0, {{0, 0, 0, 0, 0}} };

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)vm;
    (void)reserved;
    char buf[32];
    snprintf(buf, sizeof buf, "%p", (void *)&g_touch);
    setenv("LITEJAVA_TOUCH", buf, 1);
    return JNI_VERSION_1_6;
}

static void queue_xevent(int type, int x, int y, int button, int state) {
    pthread_mutex_lock(&g_touch.lock);
    if (g_touch.count < TOUCH_QUEUE_CAP) {
        unsigned idx = (g_touch.head + g_touch.count) % TOUCH_QUEUE_CAP;
        touch_xevent_t *e = &g_touch.ev[idx];
        e->type = type;
        e->x = x;
        e->y = y;
        e->button = button;
        e->state = state;
        g_touch.count++;
    }
    pthread_mutex_unlock(&g_touch.lock);
}

/* kind: 0 = move, 1 = finger down, 2 = finger up (or cancel). Coordinates are in game pixels. */
JNIEXPORT void JNICALL









static int g_ptr_x = 0;
static int g_ptr_y = 0;
static int g_ptr_mask = 0;

void litejava_get_pointer(int *out_x, int *out_y, int *out_mask) {
    if (out_x) *out_x = __atomic_load_n(&g_ptr_x, __ATOMIC_SEQ_CST);
    if (out_y) *out_y = __atomic_load_n(&g_ptr_y, __ATOMIC_SEQ_CST);
    if (out_mask) *out_mask = __atomic_load_n(&g_ptr_mask, __ATOMIC_SEQ_CST);
}

JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_pushTouch(JNIEnv *env, jclass cls, jint kind, jint x, jint y) {
    (void)env;
    (void)cls;
    fprintf(stderr, "[LiteJavaTouch] kind=%d x=%d y=%d\n", (int)kind, (int)x, (int)y);
    fflush(stderr);

    __atomic_store_n(&g_ptr_x, (int)x, __ATOMIC_SEQ_CST);
    __atomic_store_n(&g_ptr_y, (int)y, __ATOMIC_SEQ_CST);
    if (kind == 1 || kind == 0) {
        __atomic_store_n(&g_ptr_mask, 0x100, __ATOMIC_SEQ_CST);
    } else if (kind == 2) {
        __atomic_store_n(&g_ptr_mask, 0, __ATOMIC_SEQ_CST);
    }

    if (kind == 1) {
        queue_xevent(6, x, y, 0, 0);
        queue_xevent(4, x, y, 1, 0);
    } else if (kind == 0) {
        queue_xevent(6, x, y, 0, 0x100);
    } else if (kind == 2) {
        queue_xevent(6, x, y, 0, 0x100);
        queue_xevent(5, x, y, 1, 0);
    }
}

if (kind == 1) {
        queue_xevent(6, x, y, 0, 0);       /* move to the touch point first */
        queue_xevent(4, x, y, 1, 0);       /* then press button 1 */
    } else if (kind == 0) {
        queue_xevent(6, x, y, 0, 0x100);   /* drag with button 1 held */
        queue_xevent(6, x, y, 0, 0x100);
        queue_xevent(5, x, y, 1, 0x100);   /* release button 1 */
    }
}

/* Android back button -> Esc. X11 keycode 9 is Esc (evdev 1 + 8). */
#define KEYCODE_ESCAPE 9

JNIEXPORT void JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_pushKey(JNIEnv *env, jclass cls, jboolean down) {
    (void)env;
    (void)cls;
    fprintf(stderr, "[LiteJavaKey] pushKey down=%d\n", (int)down);
fflush(stderr);
    queue_xevent(down ? 2 : 3, 0, 0, KEYCODE_ESCAPE, 0);  /* KeyPress = 2, KeyRelease = 3 */
}
