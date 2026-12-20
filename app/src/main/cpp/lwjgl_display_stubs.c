#include <jni.h>
#include <stdio.h>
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
STUB_INT(LinuxEvent, nGetClientFormat)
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
STUB_VOID(LinuxDisplay, nSetViewPort)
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
    (*env)->SetObjectArrayElement(env, arr, 0, make_mode(env, 854, 480));
    return arr;
}

JNIEXPORT jobject JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nGetCurrentXRandrMode(JNIEnv *env, jclass cls, jlong display, jint screen) {
    (void)cls; (void)display; (void)screen;
    return make_mode(env, 1280, 720);
}


static void *g_peer_info_buf = NULL;

JNIEXPORT jobject JNICALL
Java_org_lwjgl_opengl_LinuxPeerInfo_createHandle(
        JNIEnv *env, jclass cls) {
    (void)cls;
    if (g_peer_info_buf == NULL)
        g_peer_info_buf = calloc(1, 256);
    if (g_peer_info_buf == NULL) {
        jclass ex = (*env)->FindClass(env, "java/lang/OutOfMemoryError");
        if (ex) (*env)->ThrowNew(env, ex, "PeerInfo allocation failed");
        return NULL;
    }
    return (*env)->NewDirectByteBuffer(env, g_peer_info_buf, 256);
}

JNIEXPORT jobject JNICALL
Java_org_lwjgl_opengl_LinuxContextImplementation_nCreate(
        JNIEnv *env, jclass cls, jobject peer,
        jobject attribs, jobject shared) {
    (void)cls;
    (void)peer;
    (void)attribs;
    (void)shared;

    void *ctx_buf = calloc(1, 256);
    if (ctx_buf == NULL) {
        jclass ex = (*env)->FindClass(env, "java/lang/OutOfMemoryError");
        if (ex) (*env)->ThrowNew(env, ex, "Context allocation failed");
        return NULL;
    }

    jobject result = (*env)->NewDirectByteBuffer(env, ctx_buf, 256);
    if (result == NULL)
        free(ctx_buf);
    return result;
}

STUB_LONG(LinuxPeerInfo, nGetDisplay)
STUB_LONG(LinuxPeerInfo, nGetDrawable)
STUB_LONG(LinuxContextImplementation, getGLXContext)
STUB_LONG(LinuxContextImplementation, getDisplay)
STUB_VOID(GLContext, resetNativeStubs)

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxMouse_nGetButtonCount(
    JNIEnv *env, jclass cls, jlong display) {
    (void)env;
    (void)cls;
    (void)display;
    return 3;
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
            const jint initial[4] = {427, 239, 427, 239};
            for (jint i = 0; i < 4; i++) {
                (*env)->CallObjectMethod(env, result, put, i, initial[i]);
            }
        }

        (*env)->DeleteLocalRef(env, buffer_cls);
    }

    return 0;
}

#include "litejava_egl.h"
#include <dlfcn.h>
#include <stdint.h>

static void *g_gl_handle = NULL;

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_GLContext_nLoadOpenGLLibrary(JNIEnv *env, jclass cls) {
    (void)cls;
    if (g_gl_handle != NULL) return;
    if (!litejava_egl_make_current()) {
        jclass ex = (*env)->FindClass(env, "org/lwjgl/LWJGLException");
        if (ex != NULL)
            (*env)->ThrowNew(env, ex,
                "Unable to make LiteJava EGL context current before loading GL4ES");
        return;
    }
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
JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_LinuxKeyboard_getModifierMapping(
        JNIEnv *env, jclass cls, jlong display) {
    (void)env; (void)cls; (void)display;
    return 0;
}
STUB_VOID(LinuxKeyboard, freeModifierMapping)
STUB_INT(LinuxKeyboard, getMaxKeyPerMod)
STUB_INT(LinuxKeyboard, lookupModifierMap)
JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_LinuxKeyboard_openIM(
        JNIEnv *env, jclass cls, jlong display) {
    (void)env; (void)cls; (void)display;
    return 0;
}
JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_LinuxKeyboard_createIC(
        JNIEnv *env, jclass cls, jlong xim, jlong window) {
    (void)env; (void)cls; (void)xim; (void)window;
    return 0;
}
STUB_VOID(LinuxKeyboard, setupIMEventMask)
static void *g_compose_status_buf = NULL;

JNIEXPORT jobject JNICALL
Java_org_lwjgl_opengl_LinuxKeyboard_allocateComposeStatus(
        JNIEnv *env, jclass cls) {
    (void)cls;
    if (g_compose_status_buf == NULL)
        g_compose_status_buf = calloc(1, 256);

    if (g_compose_status_buf == NULL) {
        jclass ex = (*env)->FindClass(env, "java/lang/OutOfMemoryError");
        if (ex) (*env)->ThrowNew(env, ex, "ComposeStatus allocation failed");
        return NULL;
    }

    return (*env)->NewDirectByteBuffer(env, g_compose_status_buf, 256);
}
STUB_BOOL(LinuxKeyboard, nSetDetectableKeyRepeat)
STUB_VOID(LinuxKeyboard, destroyIC)
STUB_VOID(LinuxKeyboard, closeIM)
STUB_INT(LinuxKeyboard, lookupString)
STUB_INT(LinuxKeyboard, utf8LookupString)
JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_LinuxKeyboard_toUpper(
        JNIEnv *env, jclass cls, jlong keysym) {
    (void)env; (void)cls;
    if (keysym >= 'a' && keysym <= 'z')
        return keysym - ('a' - 'A');
    return keysym;
}
STUB_VOID(LinuxPbufferPeerInfo, nInitHandle)
STUB_VOID(LinuxPbufferPeerInfo, nDestroy)

/* ---- LinuxEvent: real event source fed by the touch queue (see touch_queue.h) ---- */

#define XEVENT_SIZE 96

static touch_queue_t *touch_queue(void) {
    const char *s = getenv("LITEJAVA_TOUCH");
    return s ? (touch_queue_t *)(uintptr_t)strtoull(s, NULL, 16) : NULL;
}

static void queue_warp_event(touch_queue_t *q, long long atom, int x, int y) {
    if (q == NULL) return;
    pthread_mutex_lock(&q->lock);
    if (q->count < TOUCH_QUEUE_CAP) {
        unsigned idx = (q->head + q->count) % TOUCH_QUEUE_CAP;
        touch_xevent_t *event = &q->ev[idx];
        event->type = 33;
        event->x = x;
        event->y = y;
        event->button = 0;
        event->state = 0;
        event->atom = atom;
        q->count++;
    }
    pthread_mutex_unlock(&q->lock);
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nGrabPointer(
        JNIEnv *env, jclass cls, jlong display, jlong window, jlong cursor) {
    (void)env; (void)cls; (void)display; (void)window; (void)cursor;
    touch_queue_t *q = touch_queue();
    if (q != NULL) {
        pthread_mutex_lock(&q->lock);
        q->grabbed = 1;
        q->vx = 427;
        q->vy = 240;
        pthread_mutex_unlock(&q->lock);
    }
    return 0;
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nUngrabPointer(
        JNIEnv *env, jclass cls, jlong display) {
    (void)env; (void)cls; (void)display;
    touch_queue_t *q = touch_queue();
    if (q != NULL) {
        pthread_mutex_lock(&q->lock);
        q->grabbed = 0;
        pthread_mutex_unlock(&q->lock);
    }
    return 0;
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxMouse_nSendWarpEvent(
        JNIEnv *env, jclass cls, jlong display, jlong window,
        jlong warpAtom, jint centerX, jint centerY) {
    (void)env; (void)cls; (void)display; (void)window;
    queue_warp_event(touch_queue(), (long long)warpAtom, centerX, centerY);
}

JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxMouse_nWarpCursor(
        JNIEnv *env, jclass cls, jlong display, jlong window, jint x, jint y) {
    (void)env; (void)cls; (void)display; (void)window;
    touch_queue_t *q = touch_queue();
    if (q != NULL) {
        pthread_mutex_lock(&q->lock);
        q->vx = x;
        q->vy = 479 - y;
        pthread_mutex_unlock(&q->lock);
    }
}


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
    if (e.type == 9) {
        /* XFocusChangeEvent: mode (offset 40) = NotifyNormal (0), detail (offset 44) = NotifyNonlinear (3) */
        jint detail = 3;
        memcpy(p + 44, &detail, sizeof(jint));
    }
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    jlong now_ms = (jlong)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
    jlong window = TOUCH_WINDOW_ID;
    jint one = 1;
    memset(p, 0, XEVENT_SIZE);
    memcpy(p + EV_TYPE, &e.type, sizeof(jint));
    memcpy(p + EV_WINDOW, &window, sizeof(jlong));
    if (e.type != 9) /* FocusIn uses bytes 40..47 for mode and detail instead */
        memcpy(p + EV_ROOT, &window, sizeof(jlong));
    memcpy(p + EV_TIME, &now_ms, sizeof(jlong));
    memcpy(p + EV_X, &e.x, sizeof(jint));
    memcpy(p + EV_Y, &e.y, sizeof(jint));
    memcpy(p + EV_X_ROOT, &e.x, sizeof(jint));
    memcpy(p + EV_Y_ROOT, &e.y, sizeof(jint));
    memcpy(p + EV_STATE, &e.state, sizeof(jint));
    memcpy(p + EV_BUTTON, &e.button, sizeof(jint));
    memcpy(p + EV_SAME_SCREEN, &one, sizeof(jint));
    if (e.type == 33) {
        /* XClientMessageEvent: message_type at 40, format at 48, data.l[0..1] at 56 and 64 */
        jlong atom = e.atom;
        jint format = 32;
        jlong dx = e.x, dy = e.y;
        memcpy(p + 40, &atom, sizeof atom);
        memcpy(p + 48, &format, sizeof format);
        memcpy(p + 56, &dx, sizeof dx);
        memcpy(p + 64, &dy, sizeof dy);
    }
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

/* Keep mouse coordinate conversion synchronized with the actual EGL surface. */
JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxMouse_nGetWindowWidth(JNIEnv *env, jclass cls, jlong display, jlong window) {
    (void)env; (void)cls; (void)display; (void)window;
    return (jint)litejava_egl_get_width();
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxMouse_nGetWindowHeight(JNIEnv *env, jclass cls, jlong display, jlong window) {
    (void)env; (void)cls; (void)display; (void)window;
    return (jint)litejava_egl_get_height();
}

/* Key events share the touch queue; for keys the keycode sits where button is stored. */
#define EV_KEYCODE 84

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetKeyType(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_int(env, buf, EV_TYPE);
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetKeyKeyCode(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_int(env, buf, EV_KEYCODE);
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetKeyState(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_int(env, buf, EV_STATE);
}

/* LWJGL maps keys through X keysyms: keycode -> keysym -> LWJGL key code.
   Esc is X11 keycode 9 and keysym XK_Escape (0xff1b). Other keys are not
   produced by this bridge yet, so they map to NoSymbol (0). */
#define XK_ESCAPE 0xff1b
#define KEYCODE_ESCAPE 9

JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_LinuxKeyboard_keycodeToKeySym(JNIEnv *env, jclass cls, jlong display, jint keycode) {
    (void)env; (void)cls; (void)display;
    if (keycode == KEYCODE_ESCAPE) return XK_ESCAPE;
    return 0;
}

/* LinuxEvent.getKeyAddress() must return the address of the X event struct, because
   LinuxKeyboard.lookupKeysym(address, index) reads the keycode from that struct. */
JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetKeyAddress(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    unsigned char *p = event_ptr(env, buf);
    return (jlong)(uintptr_t)p;
}

/* Generated from KeyTable: X11 keycode -> X keysym (used by lookupKeysym). */
static const struct { int kc; long ks; } KEY_SYMS[] = {
    {9, 0xff1b},  /* Esc */
    {67, 0xffbe},  /* F1 */
    {68, 0xffbf},  /* F2 */
    {69, 0xffc0},  /* F3 */
    {70, 0xffc1},  /* F4 */
    {71, 0xffc2},  /* F5 */
    {72, 0xffc3},  /* F6 */
    {73, 0xffc4},  /* F7 */
    {74, 0xffc5},  /* F8 */
    {75, 0xffc6},  /* F9 */
    {76, 0xffc7},  /* F10 */
    {95, 0xffc8},  /* F11 */
    {96, 0xffc9},  /* F12 */
    {23, 0xff09},  /* Tab */
    {36, 0xff0d},  /* Enter */
    {22, 0xff08},  /* Backspace */
    {118, 0xff63},  /* Insert */
    {119, 0xffff},  /* Delete */
    {114, 0xff53},  /* Right */
    {113, 0xff51},  /* Left */
    {116, 0xff54},  /* Down */
    {111, 0xff52},  /* Up */
    {112, 0xff55},  /* PageUp */
    {117, 0xff56},  /* PageDown */
    {110, 0xff50},  /* Home */
    {115, 0xff57},  /* End */
    {66, 0xffe5},  /* CapsLock */
    {65, 0x20},  /* Space */
    {50, 0xffe1},  /* Shift */
    {37, 0xffe3},  /* Ctrl */
    {64, 0xffe9},  /* Alt */
    {62, 0xffe2},  /* Shift (يمين) */
    {105, 0xffe4},  /* Ctrl (يمين) */
    {108, 0xffea},  /* Alt (يمين) */
    {10, 0x31},  /* 1 */
    {11, 0x32},  /* 2 */
    {12, 0x33},  /* 3 */
    {13, 0x34},  /* 4 */
    {14, 0x35},  /* 5 */
    {15, 0x36},  /* 6 */
    {16, 0x37},  /* 7 */
    {17, 0x38},  /* 8 */
    {18, 0x39},  /* 9 */
    {19, 0x30},  /* 0 */
    {24, 0x71},  /* Q */
    {25, 0x77},  /* W */
    {26, 0x65},  /* E */
    {27, 0x72},  /* R */
    {28, 0x74},  /* T */
    {29, 0x79},  /* Y */
    {30, 0x75},  /* U */
    {31, 0x69},  /* I */
    {32, 0x6f},  /* O */
    {33, 0x70},  /* P */
    {38, 0x61},  /* A */
    {39, 0x73},  /* S */
    {40, 0x64},  /* D */
    {41, 0x66},  /* F */
    {42, 0x67},  /* G */
    {43, 0x68},  /* H */
    {44, 0x6a},  /* J */
    {45, 0x6b},  /* K */
    {46, 0x6c},  /* L */
    {52, 0x7a},  /* Z */
    {53, 0x78},  /* X */
    {54, 0x63},  /* C */
    {55, 0x76},  /* V */
    {56, 0x62},  /* B */
    {57, 0x6e},  /* N */
    {58, 0x6d},  /* M */
    {20, 0x2d},  /* - */
    {21, 0x3d},  /* = */
    {34, 0x5b},  /* [ */
    {35, 0x5d},  /* ] */
    {47, 0x3b},  /* ; */
    {48, 0x27},  /* ' */
    {59, 0x2c},  /* , */
    {60, 0x2e},  /* . */
    {61, 0x2f},  /* / */
    {51, 0x5c},  /* \ */
    {49, 0x60},  /* ` */
};

static jlong keysym_for_keycode(int kc) {
    for (size_t i = 0; i < sizeof KEY_SYMS / sizeof KEY_SYMS[0]; i++) {
        if (KEY_SYMS[i].kc == kc) return (jlong)KEY_SYMS[i].ks;
    }
    return 0;
}

/* keyAddress points at the event struct; the keycode is at offset 84 (XKeyEvent.keycode). */
JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_LinuxKeyboard_lookupKeysym(JNIEnv *env, jclass cls, jlong keyAddress, jint index) {
    (void)env; (void)cls; (void)index;
    if (keyAddress == 0) return 0;
    jint keycode = 0;
    memcpy(&keycode, (unsigned char *)(uintptr_t)keyAddress + EV_KEYCODE, sizeof keycode);
    return keysym_for_keycode((int)keycode);
}

/* LWJGL warps the pointer to the center while the mouse is grabbed. Only move the virtual cursor
   and remember the time. No motion event is reported: LWJGL would count it as movement and bounce the camera. */
JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxMouse_nWarpCursor(JNIEnv *env, jclass cls, jlong display, jlong window, jint x, jint y) {
    (void)env; (void)cls; (void)display; (void)window;
    touch_queue_t *q = touch_queue();
    if (q == NULL) return;
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    pthread_mutex_lock(&q->lock);
    q->vx = x;
    q->vy = y;
    q->last_warp_ms = (long long)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
    pthread_mutex_unlock(&q->lock);
}

/* Warp notification. LWJGL uses it to reset its last pointer position after a warp; without it
   the next motion is measured from the old position and the camera jumps back. */
JNIEXPORT void JNICALL
Java_org_lwjgl_opengl_LinuxMouse_nSendWarpEvent(JNIEnv *env, jclass cls, jlong display, jlong window, jlong atom, jint x, jint y) {
    (void)env; (void)cls; (void)display; (void)window;
    touch_queue_t *q = touch_queue();
    if (q == NULL) return;
    pthread_mutex_lock(&q->lock);
    if (q->count < TOUCH_QUEUE_CAP) {
        unsigned idx = (q->head + q->count) % TOUCH_QUEUE_CAP;
        touch_xevent_t *e = &q->ev[idx];
        e->type = 33;
        e->x = x;
        e->y = y;
        e->button = 0;
        e->state = 0;
        e->atom = atom;
        q->count++;
    }
    pthread_mutex_unlock(&q->lock);
}

JNIEXPORT jlong JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetClientMessageType(JNIEnv *env, jclass cls, jobject buf) {
    (void)cls;
    return event_long(env, buf, 40);
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxEvent_nGetClientData(JNIEnv *env, jclass cls, jobject buf, jint index) {
    (void)cls;
    return (jint)event_long(env, buf, 56 + 8 * (size_t)index);
}

/* LWJGL grabs the pointer when the game takes the mouse and releases it in menus. */
JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nGrabPointer(JNIEnv *env, jclass cls) {
    (void)env; (void)cls;
    touch_queue_t *q = touch_queue();
    if (q) {
        pthread_mutex_lock(&q->lock);
        q->grabbed = 1;
        pthread_mutex_unlock(&q->lock);
    }
    return 0; /* GrabSuccess */
}

JNIEXPORT jint JNICALL
Java_org_lwjgl_opengl_LinuxDisplay_nUngrabPointer(JNIEnv *env, jclass cls) {
    (void)env; (void)cls;
    touch_queue_t *q = touch_queue();
    if (q) {
        pthread_mutex_lock(&q->lock);
        q->grabbed = 0;
        pthread_mutex_unlock(&q->lock);
    }
    return 0;
}
