#include <pthread.h>
#include <android/log.h>
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "touch_queue.h"

/* Stage 1 stubs: let LWJGL's Linux display classes initialize without a real X11 server.
   Each function ignores its arguments and returns a neutral value. */
#define STUB_INT(cls, name)  JNIEXPORT jint JNICALL Java_org_lwjgl_opengl_##cls##_##name(void) { return 0; }
#define STUB_LONG(cls, name) JNIEXPORT jlong JNICALL Java_org_lwjgl_opengl_##cls##_##name(void) { return 1; }
#define STUB_BOOL(cls, name) JNIEXPORT jboolean JNICALL Java_org_lwjgl_opengl_##cls##_##name(void) { return JNI_FALSE; }
#define STUB_VOID(cls, name) JNIEXPORT void JNICALL Java_org_lwjgl_opengl_##cls##_##name(void) { }
#define STUB_OBJ(cls, name)  JNIEXPORT jobject JNICALL Java_org_lwjgl_opengl_##cls##_##name(void) { return NULL; }

static void *g_event_buf = NULL;

JNIEXPORT jobject JNICALL
Java_org_lwjgl_opengl_LinuxEvent_createEventBuffer(JNIEnv *env, jclass cls) {
    (void)cls;
    if (g_event_buf == NULL) g_event_buf = calloc(1, 256);
    return (*env)->NewDirectByteBuffer(env, g_event_buf, 256);
}

STUB_VOID(LinuxEvent, nSendEvent)
STUB_BOOL(LinuxEvent, nFilterEvent)
STUB_VOID(LinuxEvent, nSetWindow)
STUB_INT(LinuxEvent, nGetFocusMode)
STUB_INT(LinuxEvent, nGetFocusDetail)
STUB_LONG(LinuxEvent, nGetClientMessageType)
STUB_INT(LinuxEvent, nGetClientData)
STUB_INT(LinuxEvent, nGetClientFormat)
STUB_LONG(LinuxEvent, nGetKeyAddress)
STUB_INT(LinuxEvent, nGetKeyTime)
STUB_OBJ(LinuxDisplay, nGetCurrentGammaRamp)
STUB_BOOL(LinuxDisplay, nIsNetWMFullscreenSupported)
STUB_VOID(LinuxDisplay, nLockAWT)
STUB_VOID(LinuxDisplay, nUnlockAWT)
STUB_INT(LinuxDisplay, callErrorHandler)
STUB_LONG(LinuxDisplay, setErrorHandler)
STUB_LONG(LinuxDisplay, resetErrorHandler)
STUB_VOID(LinuxDisplay, synchronize)
STUB_OBJ(LinuxDisplay, getErrorText)
STUB_LONG(LinuxDisplay, openDisplay)
STUB_VOID(LinuxDisplay, closeDisplay)
STUB_INT(LinuxDisplay, nGetDefaultScreen)
STUB_INT(LinuxDisplay, nUngrabKeyboard)
STUB_INT(LinuxDisplay, nGrabKeyboard)
STUB_INT(LinuxDisplay, nGrabPointer)
STUB_VOID(LinuxDisplay, nSetViewPort)
STUB_INT(LinuxDisplay, nUngrabPointer)
STUB_VOID(LinuxDisplay, nDefineCursor)
STUB_LONG(LinuxDisplay, nCreateWindow)
STUB_LONG(LinuxDisplay, getRootWindow)
STUB_BOOL(LinuxDisplay, hasProperty)
STUB_LONG(LinuxDisplay, getParentWindow)
STUB_INT(LinuxDisplay, getChildCount)
STUB_VOID(LinuxDisplay, mapRaised)
STUB_VOID(LinuxDisplay, reparentWindow)
STUB_LONG(LinuxDisplay, nGetInputFocus)
STUB_VOID(LinuxDisplay, nSetInputFocus)
STUB_VOID(LinuxDisplay, nSetWindowSize)
STUB_INT(LinuxDisplay, nGetX)
STUB_INT(LinuxDisplay, nGetY)
STUB_VOID(LinuxDisplay, nDestroyWindow)
STUB_VOID(LinuxDisplay, nSwitchDisplayMode)
STUB_LONG(LinuxDisplay, nInternAtom)
STUB_INT(LinuxDisplay, nGetGammaRampLength)
STUB_VOID(LinuxDisplay, nSetGammaRamp)
STUB_OBJ(LinuxDisplay, nConvertToNativeRamp)
STUB_VOID(LinuxDisplay, nSetTitle)
STUB_VOID(LinuxDisplay, nSetClassHint)
STUB_VOID(LinuxDisplay, nReshape)
STUB_VOID(LinuxDisplay, nSync)
STUB_VOID(LinuxDisplay, nIconifyWindow)
STUB_INT(LinuxDisplay, nGetNativeCursorCapabilities)
STUB_INT(LinuxDisplay, nGetMinCursorSize)
STUB_INT(LinuxDisplay, nGetMaxCursorSize)
STUB_LONG(LinuxDisplay, nCreateCursor)
STUB_LONG(LinuxDisplay, nCreateBlankCursor)
STUB_VOID(LinuxDisplay, nDestroyCursor)
STUB_INT(LinuxDisplay, nGetPbufferCapabilities)
STUB_VOID(LinuxDisplay, nSetWindowIcon)
STUB_VOID(LinuxDisplayPeerInfo, initDefaultPeerInfo)
STUB_VOID(LinuxDisplayPeerInfo, initDrawable)

static jobject make_mode(JNIEnv *env, jint w, jint h) {
    jclass cls = (*env)->FindClass(env, "org/lwjgl/opengl/DisplayMode");
    jmethodID ctor = (*env)->GetMethodID(env, cls, "<init>", "(II)V");
    return (*env)->NewObject(env, cls, ctor, w, h);
}

JNIEXPORT jboolean JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nIsXrandrSupported(JNIEnv *env, jclass cls, jlong display) {
    (void)env; (void)cls; (void)display;
    return JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nIsXF86VidModeSupported(JNIEnv *env, jclass cls, jlong display) {
    (void)env; (void)cls; (void)display;
    return JNI_TRUE;
}

JNIEXPORT jobject JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nGetAvailableDisplayModes(JNIEnv *env, jclass cls, jlong display, jint screen, jint extra) {
    (void)cls; (void)display; (void)screen; (void)extra;
    jclass mode_cls = (*env)->FindClass(env, "org/lwjgl/opengl/DisplayMode");
    jobjectArray arr = (*env)->NewObjectArray(env, 1, mode_cls, NULL);
    (*env)->SetObjectArrayElement(env, arr, 0, make_mode(env, 1280, 720));
    return arr;
}

JNIEXPORT jobject JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nGetCurrentXRandrMode(JNIEnv *env, jclass cls, jlong display, jint screen) {
    (void)cls; (void)display; (void)screen;
    return make_mode(env, 1280, 720);
}

static void *g_stub_buf = NULL;
#define STUB_BUF(cls, name) JNIEXPORT jobject JNICALL Java_org_lwjgl_opengl_##cls##_##name(JNIEnv *env, jclass c) { (void)c; if (g_stub_buf == NULL) g_stub_buf = calloc(1, 256); return (*env)->NewDirectByteBuffer(env, g_stub_buf, 256); }
STUB_BUF(LinuxPeerInfo, createHandle)
STUB_BUF(LinuxContextImplementation, nCreate)
STUB_LONG(LinuxPeerInfo, nGetDisplay)
STUB_LONG(LinuxPeerInfo, nGetDrawable)
STUB_LONG(LinuxContextImplementation, getGLXContext)
STUB_LONG(LinuxContextImplementation, getDisplay)
STUB_VOID(LinuxContextImplementation, nSetSwapInterval)
STUB_VOID(GLContext, resetNativeStubs)

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxMouse_nGetButtonCount(
    JNIEnv *env, jclass cls, jlong display) {
    (void)env;
    (void)cls;
    (void)display;
    return 3;
}

static touch_queue_t *touch_queue(void) {
    const char *s = getenv("LITEJAVA_TOUCH");
    return s ? (touch_queue_t *)(uintptr_t)strtoull(s, NULL, 16) : NULL;
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_LinuxMouse_nQueryPointer(
    JNIEnv *env, jclass cls, jlong display, jlong window, jobject result) {
    (void)cls;
    (void)display;
    (void)window;

    if (result != NULL) {
        jclass buffer_cls = (*env)->GetObjectClass(env, result);
        jmethodID put = (*env)->GetMethodID(
            env, buffer_cls, "put",
            "(II)Ljava/nio/IntBuffer;"
        );

        if (put != NULL) {
            static int g_ptr_x = 0, g_ptr_y = 0, g_ptr_mask = 0;
            touch_queue_t *q = touch_queue();
            int px = g_ptr_x, py = g_ptr_y, pmask = g_ptr_mask;
            if (q != NULL) {
                pthread_mutex_lock(&q->lock);
                for (unsigned i = 0; i < q->count; i++) {
                    unsigned idx = (q->head + i) % TOUCH_QUEUE_CAP;
                    int t = q->ev[idx].type;
                    if (t == 4 || t == 5 || t == 6) {
                        g_ptr_x = q->ev[idx].x;
                        g_ptr_y = q->ev[idx].y;
                        g_ptr_mask = (t == 4) ? 0x100 : (t == 5) ? 0 : q->ev[idx].state;
                    }
                }
                px = g_ptr_x;
                py = g_ptr_y;
                pmask = g_ptr_mask;
                pthread_mutex_unlock(&q->lock);
            }
            if (pmask != 0) {
                fprintf(stderr, "[LiteJavaPtr] x=%d y=%d mask=%d\n", px, py, pmask);
                fflush(stderr);
            }
            }
            (*env)->CallObjectMethod(env, result, put, 0, px);
            (*env)->CallObjectMethod(env, result, put, 1, py);
            (*env)->CallObjectMethod(env, result, put, 2, pmask);
            (*env)->CallObjectMethod(env, result, put, 3, 0);
        }

        (*env)->DeleteLocalRef(env, buffer_cls);
    }

    return 0;
}

#include <dlfcn.h>
#include <stdint.h>

static void *g_gl_handle = NULL;

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_GLContext_nLoadOpenGLLibrary(JNIEnv *env, jclass cls) {
    (void)cls;
    if (g_gl_handle != NULL) return;
    const char *path = getenv("LITEJAVA_LIBGL");
    if (path != NULL) g_gl_handle = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    if (g_gl_handle == NULL) g_gl_handle = dlopen("libGL.so", RTLD_NOW | RTLD_GLOBAL);
    if (g_gl_handle == NULL) {
        jclass ex = (*env)->FindClass(env, "org/lwjgl/LWJGLException");
        (*env)->ThrowNew(env, ex, dlerror());
    }
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_GLContext_nUnloadOpenGLLibrary(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    if (g_gl_handle != NULL) {
        dlclose(g_gl_handle);
        g_gl_handle = NULL;
    }
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_GLContext_ngetFunctionAddress(JNIEnv *env, jclass cls, jlong name) {
    (void)env;
    (void)cls;
    if (g_gl_handle == NULL) return 0;
    const char *n = (const char *)(intptr_t)name;
    if (strstr(n, "Framebuffer") || strstr(n, "Renderbuffer") || strstr(n, "GenerateMipmap")) return 0;
    void *p = dlsym(g_gl_handle, n);
    return (jlong)(intptr_t)p;
}
STUB_INT(LinuxAWTGLCanvasPeerInfo, getScreenFromSurfaceInfo)
STUB_VOID(LinuxAWTGLCanvasPeerInfo, nInitHandle)
STUB_INT(LinuxCanvasImplementation, nFindVisualIDFromFormat)
STUB_LONG(LinuxKeyboard, getModifierMapping)
STUB_VOID(LinuxKeyboard, freeModifierMapping)
STUB_INT(LinuxKeyboard, getMaxKeyPerMod)
STUB_INT(LinuxKeyboard, lookupModifierMap)
STUB_LONG(LinuxKeyboard, keycodeToKeySym)
STUB_LONG(LinuxKeyboard, openIM)
STUB_LONG(LinuxKeyboard, createIC)
STUB_VOID(LinuxKeyboard, setupIMEventMask)
STUB_BUF(LinuxKeyboard, allocateComposeStatus)
STUB_BOOL(LinuxKeyboard, nSetDetectableKeyRepeat)
STUB_VOID(LinuxKeyboard, destroyIC)
STUB_VOID(LinuxKeyboard, closeIM)
STUB_INT(LinuxKeyboard, lookupString)
STUB_INT(LinuxKeyboard, utf8LookupString)
STUB_LONG(LinuxKeyboard, lookupKeysym)
STUB_LONG(LinuxKeyboard, toUpper)
STUB_VOID(LinuxMouse, nSendWarpEvent)
STUB_VOID(LinuxMouse, nWarpCursor)
STUB_VOID(LinuxPbufferPeerInfo, nInitHandle)
STUB_VOID(LinuxPbufferPeerInfo, nDestroy)

/* ---- LinuxEvent: real event source fed by the touch queue (see touch_queue.h) ---- */

#define XEVENT_SIZE 96

static unsigned char *event_ptr(JNIEnv *env, jobject buf) {
    if (buf == NULL) return NULL;
    if ((*env)->GetDirectBufferCapacity(env, buf) < XEVENT_SIZE) return NULL;
    return (unsigned char *)(*env)->GetDirectBufferAddress(env, buf);
}

static jint event_int(JNIEnv *env, jobject buf, size_t off) {
    unsigned char *p = event_ptr(env, buf);
    jint v = 0;
    if (p) memcpy(&v, p + off, sizeof v);
    return v;
}

static jlong event_long(JNIEnv *env, jobject buf, size_t off) {
    unsigned char *p = event_ptr(env, buf);
    jlong v = 0;
    if (p) memcpy(&v, p + off, sizeof v);
    return v;
}

/* Offsets follow the 64-bit Xlib XEvent layout (XButtonEvent / XMotionEvent). */
#define EV_TYPE 0
#define EV_WINDOW 32
#define EV_ROOT 40
#define EV_TIME 56
#define EV_X 64
#define EV_Y 68
#define EV_X_ROOT 72
#define EV_Y_ROOT 76
#define EV_STATE 80
#define EV_BUTTON 84
#define EV_SAME_SCREEN 88
#define TOUCH_WINDOW_ID 1

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_getPending(JNIEnv *env, jclass cls, jlong display) {
    (void)env; (void)cls; (void)display;
    touch_queue_t *q = touch_queue();
    if (q == NULL) return 0;
    pthread_mutex_lock(&q->lock);
    jint n = (jint)q->count;
    pthread_mutex_unlock(&q->lock);
    return n;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nNextEvent(JNIEnv *env, jclass cls, jlong display, jobject buf) {
    (void)cls; (void)display;
    unsigned char *p = event_ptr(env, buf);
    touch_queue_t *q = touch_queue();
    if (p == NULL || q == NULL) return;
    touch_xevent_t e;
    pthread_mutex_lock(&q->lock);
    if (q->count == 0) {
        pthread_mutex_unlock(&q->lock);
        memset(p, 0, XEVENT_SIZE);
        return;
    }
    e = q->ev[q->head];
    q->head = (q->head + 1) % TOUCH_QUEUE_CAP;
    q->count--;
    pthread_mutex_unlock(&q->lock);

    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    jlong now_ms = (jlong)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
    jlong window = TOUCH_WINDOW_ID;
    jint one = 1;
    memset(p, 0, XEVENT_SIZE);
    memcpy(p + EV_TYPE, &e.type, sizeof(jint));
    memcpy(p + EV_WINDOW, &window, sizeof(jlong));
    memcpy(p + EV_ROOT, &window, sizeof(jlong));
    memcpy(p + EV_TIME, &now_ms, sizeof(jlong));
    memcpy(p + EV_X, &e.x, sizeof(jint));
    memcpy(p + EV_Y, &e.y, sizeof(jint));
    memcpy(p + EV_X_ROOT, &e.x, sizeof(jint));
    memcpy(p + EV_Y_ROOT, &e.y, sizeof(jint));
    memcpy(p + EV_STATE, &e.state, sizeof(jint));
    memcpy(p + EV_BUTTON, &e.button, sizeof(jint));
    memcpy(p + EV_SAME_SCREEN, &one, sizeof(jint));
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetType(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_int(env, buf, EV_TYPE);
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetWindow(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_long(env, buf, EV_WINDOW);
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetButtonType(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_int(env, buf, EV_TYPE);
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetButtonState(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_int(env, buf, EV_STATE);
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetButtonButton(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_int(env, buf, EV_BUTTON);
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetButtonX(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_int(env, buf, EV_X);
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetButtonY(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_int(env, buf, EV_Y);
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetButtonXRoot(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_int(env, buf, EV_X_ROOT);
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetButtonYRoot(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_int(env, buf, EV_Y_ROOT);
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetButtonRoot(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_long(env, buf, EV_ROOT);
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetButtonTime(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_long(env, buf, EV_TIME);
}

/* The mouse window size must match the game surface (854x480): LWJGL flips Y using it. */
#define GAME_WINDOW_WIDTH 854
#define GAME_WINDOW_HEIGHT 480

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxMouse_nGetWindowWidth(JNIEnv *env, jclass cls, jlong display, jlong window) {
    (void)env; (void)cls; (void)display; (void)window;
    return GAME_WINDOW_WIDTH;
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxMouse_nGetWindowHeight(JNIEnv *env, jclass cls, jlong display, jlong window) {
    (void)env; (void)cls; (void)display; (void)window;
    return GAME_WINDOW_HEIGHT;
}

/* Key events share the touch queue; for keys the keycode sits where button is stored. */
#define EV_KEYCODE 84

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetKeyType(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    jint t = event_int(env, buf, EV_TYPE);
    fprintf(stderr, "[LiteJavaKey] nGetKeyType=%d\n", (int)t);
    fflush(stderr);
    return t;
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetKeyKeyCode(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    jint kc = event_int(env, buf, EV_KEYCODE);
    fprintf(stderr, "[LiteJavaKey] nGetKeyKeyCode=%d\n", (int)kc);
fflush(stderr);
    return kc;
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetKeyState(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    jint st = event_int(env, buf, EV_STATE);
    fprintf(stderr, "[LiteJavaKey] nGetKeyState=%d\n", (int)st);
    fflush(stderr);
    return st;
}
