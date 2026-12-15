#include <jni.h>
#include <stdlib.h>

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

STUB_INT(LinuxEvent, getPending)
STUB_VOID(LinuxEvent, nSendEvent)
STUB_BOOL(LinuxEvent, nFilterEvent)
STUB_VOID(LinuxEvent, nNextEvent)
STUB_INT(LinuxEvent, nGetType)
STUB_LONG(LinuxEvent, nGetWindow)
STUB_VOID(LinuxEvent, nSetWindow)
STUB_INT(LinuxEvent, nGetFocusMode)
STUB_INT(LinuxEvent, nGetFocusDetail)
STUB_LONG(LinuxEvent, nGetClientMessageType)
STUB_INT(LinuxEvent, nGetClientData)
STUB_INT(LinuxEvent, nGetClientFormat)
STUB_LONG(LinuxEvent, nGetButtonTime)
STUB_INT(LinuxEvent, nGetButtonState)
STUB_INT(LinuxEvent, nGetButtonType)
STUB_INT(LinuxEvent, nGetButtonButton)
STUB_LONG(LinuxEvent, nGetButtonRoot)
STUB_INT(LinuxEvent, nGetButtonXRoot)
STUB_INT(LinuxEvent, nGetButtonYRoot)
STUB_INT(LinuxEvent, nGetButtonX)
STUB_INT(LinuxEvent, nGetButtonY)
STUB_LONG(LinuxEvent, nGetKeyAddress)
STUB_INT(LinuxEvent, nGetKeyTime)
STUB_INT(LinuxEvent, nGetKeyType)
STUB_INT(LinuxEvent, nGetKeyKeyCode)
STUB_INT(LinuxEvent, nGetKeyState)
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
STUB_INT(LinuxDisplay, nGetWidth)
STUB_INT(LinuxDisplay, nGetHeight)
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
STUB_VOID(LinuxContextImplementation, nSwapBuffers)
STUB_VOID(LinuxContextImplementation, nReleaseCurrentContext)
STUB_VOID(LinuxContextImplementation, nMakeCurrent)
STUB_BOOL(LinuxContextImplementation, nIsCurrent)
STUB_VOID(LinuxContextImplementation, nSetSwapInterval)
STUB_VOID(LinuxContextImplementation, nDestroy)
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
            for (jint i = 0; i < 4; i++) {
                (*env)->CallObjectMethod(env, result, put, i, 0);
            }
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
    void *p = dlsym(g_gl_handle, (const char *)(intptr_t)name);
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
STUB_INT(LinuxMouse, nGetWindowHeight)
STUB_INT(LinuxMouse, nGetWindowWidth)
STUB_INT(LinuxMouse, nGetButtonCount)
STUB_LONG(LinuxMouse, nQueryPointer)
STUB_VOID(LinuxMouse, nWarpCursor)
STUB_VOID(LinuxPbufferPeerInfo, nInitHandle)
STUB_VOID(LinuxPbufferPeerInfo, nDestroy)
