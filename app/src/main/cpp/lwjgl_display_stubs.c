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
STUB_BOOL(LinuxDisplay, nIsXrandrSupported)
STUB_BOOL(LinuxDisplay, nIsXF86VidModeSupported)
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
STUB_OBJ(LinuxDisplay, nGetCurrentXRandrMode)
STUB_VOID(LinuxDisplay, nSetTitle)
STUB_VOID(LinuxDisplay, nSetClassHint)
STUB_VOID(LinuxDisplay, nReshape)
STUB_OBJ(LinuxDisplay, nGetAvailableDisplayModes)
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
