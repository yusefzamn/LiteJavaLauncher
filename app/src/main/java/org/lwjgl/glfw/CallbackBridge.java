package org.lwjgl.glfw;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.Resources;
import android.util.DisplayMetrics;

/**
 * Android-ART side of the PojavExec dual-VM JNI contract.
 *
 * The game runtime has its own org.lwjgl.glfw.CallbackBridge class. This
 * launcher-side class must be loaded first so PojavExec records ART as the
 * Android VM before the embedded HotSpot VM loads the same native library.
 */
public final class CallbackBridge {
    private static volatile Context applicationContext;
    private static volatile boolean grabbing;
    public static volatile int windowWidth = 854;
    public static volatile int windowHeight = 480;
    public static volatile float mouseX = 427.0f;
    public static volatile float mouseY = 240.0f;

    private CallbackBridge() {}

    public static void setApplicationContext(Context context) {
        applicationContext = context == null ? null : context.getApplicationContext();
    }

    public static String accessAndroidClipboard(int type, String value) {
        Context context = applicationContext;
        if (context == null) return "";
        try {
            ClipboardManager clipboard =
                    (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard == null) return "";
            if (type == 2000) {
                clipboard.setPrimaryClip(ClipData.newPlainText("Minecraft", value == null ? "" : value));
                return null;
            }
            if (type == 2001) {
                if (!clipboard.hasPrimaryClip()) return "";
                ClipData data = clipboard.getPrimaryClip();
                if (data == null || data.getItemCount() == 0) return "";
                CharSequence text = data.getItemAt(0).coerceToText(context);
                return text == null ? "" : text.toString();
            }
        } catch (Throwable ignored) {
            // Clipboard access must never crash game startup.
        }
        return "";
    }

    public static void onGrabStateChanged(boolean value) {
        grabbing = value;
        if (value) {
            mouseX = windowWidth / 2.0f;
            mouseY = windowHeight / 2.0f;
        }
    }

    public static boolean isGrabbing() {
        return grabbing;
    }

    private static int cursorDiagnosticCount;

    /** Send absolute game-window coordinates through PojavExec's real GLFW event bridge. */
    public static void sendCursorPos(float x, float y) {
        mouseX = x;
        mouseY = y;
        int count = ++cursorDiagnosticCount;
        if (count == 1 || (count % 32) == 0) {
            android.util.Log.i("LiteJavaTouch", "TOUCH_GLFW mapped=(" + x + "," + y
                    + ") grabbed=" + grabbing + " eventCount=" + count);
        }
        nativeSendCursorPos(x, y);
    }

    /** Apply a relative touch delta to the virtual GLFW cursor. */
    public static void moveCursorBy(float dx, float dy) {
        float x = mouseX + dx;
        float y = mouseY + dy;
        // In grabbed mode the cursor is virtual and must continue past window edges.
        if (!grabbing) {
            x = Math.max(0.0f, Math.min(windowWidth - 1.0f, x));
            y = Math.max(0.0f, Math.min(windowHeight - 1.0f, y));
        }
        sendCursorPos(x, y);
    }

    /** GLFW mouse button indices: 0=left, 1=right, 2=middle. */
    public static void sendMouseButton(int button, boolean down) {
        nativeSendMouseButton(button, down ? 1 : 0, 0);
    }

    /** GLFW key event with no character/text payload. */
    public static void sendKeycode(int key, boolean down) {
        nativeSendKey(key, 0, down ? 1 : 0, 0);
    }

    /** Keep the Java GLFW window's focus attribute in sync with Android. */
    public static void setWindowFocused(boolean focused) {
        nativeSetWindowAttrib(0x00020001, focused ? 1 : 0);
    }

    /** Set the logical Minecraft window size used by GLFW cursor coordinates. */
    public static void sendScreenSize(int width, int height) {
        windowWidth = Math.max(2, width);
        windowHeight = Math.max(2, height);
        mouseX = windowWidth / 2.0f;
        mouseY = windowHeight / 2.0f;
        nativeSendScreenSize(windowWidth, windowHeight);
    }

    public static void onDirectInputEnable() {
        // Direct gamepad input is not wired to this minimal launcher bridge yet.
    }

    private static float getAndroidDPI() {
        DisplayMetrics metrics = Resources.getSystem().getDisplayMetrics();
        return metrics == null ? 1.0f : metrics.density;
    }

    public static boolean notifyLauncher(int type, int[] action) {
        return false;
    }

    // Native methods registered by PojavExec's Android-side JNI_OnLoad.
    public static native void nativeSetUseInputStackQueue(boolean enabled);
    private static native boolean nativeSendChar(char codepoint);
    private static native boolean nativeSendCharMods(char codepoint, int modifiers);
    private static native void nativeSendKey(int key, int scancode, int action, int modifiers);
    private static native void nativeSendCursorPos(float x, float y);
    private static native void nativeSendMouseButton(int button, int action, int modifiers);
    private static native void nativeSendScroll(double xOffset, double yOffset);
    private static native void nativeSendScreenSize(int width, int height);
    public static native void nativeSetWindowAttrib(int attrib, int value);

    static {
        System.loadLibrary("pojavexec");
    }
}
