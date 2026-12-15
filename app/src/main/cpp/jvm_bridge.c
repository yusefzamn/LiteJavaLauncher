#include <dirent.h>
#include <dlfcn.h>
#include <jni.h>
#include <pthread.h>
#include <semaphore.h>
#include <stdio.h>
#include <string.h>
#include <time.h>

typedef jint (*CreateVM_t)(JavaVM **, void **, void *);

static int g_started = 0;
static JavaVM *g_vm = NULL;
static sem_t g_done;
static char g_home[1024];
static char g_libjvm[1024];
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

static void *jvm_thread(void *unused) {
    (void)unused;
    char dir_server[1100], dir_lib[1100], home_opt[1100];
    snprintf(dir_server, sizeof dir_server, "%s/lib/server", g_home);
    snprintf(dir_lib, sizeof dir_lib, "%s/lib", g_home);
    for (int pass = 0; pass < 3; pass++) {
        preload_dir(dir_lib);
        preload_dir(dir_server);
    }

    void *handle = dlopen(g_libjvm, RTLD_NOW | RTLD_GLOBAL);
    if (handle == NULL) {
        snprintf(g_result, sizeof g_result, "فشل dlopen: %s", dlerror());
        sem_post(&g_done);
        return NULL;
    }
    CreateVM_t create = (CreateVM_t)dlsym(handle, "JNI_CreateJavaVM");
    if (create == NULL) {
        snprintf(g_result, sizeof g_result, "لم يُعثر على JNI_CreateJavaVM");
        sem_post(&g_done);
        return NULL;
    }

    snprintf(home_opt, sizeof home_opt, "-Djava.home=%s", g_home);
    JavaVMOption opts[2];
    opts[0].optionString = home_opt;
    opts[0].extraInfo = NULL;
    opts[1].optionString = "-Xmx256m";
    opts[1].extraInfo = NULL;
    JavaVMInitArgs vm_args;
    vm_args.version = JNI_VERSION_1_6;
    vm_args.nOptions = 2;
    vm_args.options = opts;
    vm_args.ignoreUnrecognized = JNI_TRUE;

    JNIEnv *env = NULL;
    jint rc = create(&g_vm, (void **)&env, &vm_args);
    if (rc != JNI_OK || env == NULL) {
        snprintf(g_result, sizeof g_result, "JNI_CreateJavaVM أعاد الرمز %d", (int)rc);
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
    } else {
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
    }
    sem_post(&g_done);
    (*g_vm)->DetachCurrentThread(g_vm);
    return NULL;
}

static const char *start_once(const char *home, const char *libjvm) {
    if (g_started) return "JVM مشغّل مسبقاً في هذه الجلسة";
    g_started = 1;
    snprintf(g_home, sizeof g_home, "%s", home);
    snprintf(g_libjvm, sizeof g_libjvm, "%s", libjvm);
    snprintf(g_result, sizeof g_result, "لم يكتمل بعد");
    if (sem_init(&g_done, 0, 0) != 0) return "تعذر تهيئة semaphore";
    pthread_t tid;
    if (pthread_create(&tid, NULL, jvm_thread, NULL) != 0) return "تعذر إنشاء thread للـ JVM";
    pthread_detach(tid);
    struct timespec ts;
    clock_gettime(CLOCK_REALTIME, &ts);
    ts.tv_sec += 60;
    if (sem_timedwait(&g_done, &ts) != 0) return "انتهت المهلة (60 ثانية) قبل اكتمال JVM";
    return g_result;
}

JNIEXPORT jstring JNICALL
Java_com_litejava_launcher_jvm_JvmBridge_startJvm(JNIEnv *env, jclass clazz, jstring javaHome, jstring libjvmPath) {
    (void)clazz;
    const char *home = (*env)->GetStringUTFChars(env, javaHome, NULL);
    const char *libjvm = (*env)->GetStringUTFChars(env, libjvmPath, NULL);
    const char *status = start_once(home, libjvm);
    (*env)->ReleaseStringUTFChars(env, javaHome, home);
    (*env)->ReleaseStringUTFChars(env, libjvmPath, libjvm);
    return (*env)->NewStringUTF(env, status);
}
