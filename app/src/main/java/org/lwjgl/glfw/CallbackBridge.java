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

    public static void onGrabStateChanged(boolean grabbing) {
        // The launcher's touch overlay manages its own pointer state.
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

    static {
        System.loadLibrary("pojavexec");
    }
}
