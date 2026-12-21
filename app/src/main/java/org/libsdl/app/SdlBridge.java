package org.libsdl.app;

import android.app.Activity;
import android.util.Log;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.ViewGroup;

/** SDL3 Android lifecycle and input adapter for LiteJavaLauncher. */
public final class SdlBridge {
    private static volatile boolean enabled;
    private static volatile boolean mouseGrabbed;
    private static volatile int width = 854;
    private static volatile int height = 480;
    private static volatile float cursorX;
    private static volatile float cursorY;

    private SdlBridge() {}

    public static boolean isEnabled() { return enabled; }
    public static boolean isGrabbed() { return mouseGrabbed; }

    // SDLActivity calls this when Minecraft enables or disables relative mouse mode.
    static void setMouseGrabbed(boolean grabbed) { mouseGrabbed = grabbed; }

    public static synchronized void initialize(Activity activity, ViewGroup layout,
                                               Surface surface, int surfaceWidth,
                                               int surfaceHeight) {
        if (activity == null || layout == null || surface == null || !surface.isValid()) {
            throw new IllegalStateException("SDL3 requires a valid Android Surface and layout");
        }
        if (enabled) {
            onSurfaceCreated(surface);
            onSurfaceChanged(null, 0, surfaceWidth, surfaceHeight);
            return;
        }
        width = Math.max(2, surfaceWidth);
        height = Math.max(2, surfaceHeight);
        cursorX = width * 0.5f;
        cursorY = height * 0.5f;
        try {
            SDL.initialize();
            SDL.setContext(activity);
            SDL.loadLibrary("SDL3", activity);
            SDL.setupJNI();
            String nativeVersion = SDLActivity.nativeGetVersion();
            if (!"3.4.14".equals(nativeVersion)) {
                throw new IllegalStateException("SDL Java bridge 3.4.14 does not match native SDL "
                        + nativeVersion);
            }
            SDLSurface sdlSurface = new SDLSurface(activity);
            SDLActivity.mBrokenLibraries = false;
            enabled = true;
            SDLActivity.externalInitialize(sdlSurface, layout, surface);
            sdlSurface.surfaceChanged(null, 0, width, height);
            Log.i("LiteJavaSDL", "SDL3 " + nativeVersion + " Android bridge ready: "
                    + width + "x" + height);
        } catch (Throwable error) {
            enabled = false;
            mouseGrabbed = false;
            Log.e("LiteJavaSDL", "SDL3 bridge initialization failed", error);
            throw new IllegalStateException("SDL3 bridge initialization failed: "
                    + error.getClass().getSimpleName() + ": " + error.getMessage(), error);
        }
    }

    public static void onSurfaceCreated(Surface surface) {
        if (enabled && surface != null && surface.isValid()) SDLSurface.setNativeSurface(surface);
    }

    public static void onSurfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        if (!enabled || SDLActivity.getSDLSurface() == null || w <= 0 || h <= 0) return;
        width = w;
        height = h;
        SDLActivity.getSDLSurface().surfaceChanged(holder, format, w, h);
    }

    public static void onSurfaceDestroyed(SurfaceHolder holder) {
        if (!enabled || SDLActivity.getSDLSurface() == null) return;
        SDLActivity.getSDLSurface().surfaceDestroyed(holder);
        mouseGrabbed = false;
    }

    public static void setFocused(boolean focused) {
        if (enabled) SDLActivity.nativeFocusChanged(focused);
    }

    public static void sendKey(int glfwKey, boolean down) {
        if (!enabled) return;
        int keyCode = androidKeyCode(glfwKey);
        if (keyCode == 0) return;
        if (down) SDLActivity.onNativeKeyDown(keyCode);
        else SDLActivity.onNativeKeyUp(keyCode);
    }

    private static int androidKeyCode(int key) {
        if (key >= 65 && key <= 90) return 29 + key - 65;
        if (key >= 49 && key <= 57) return 8 + key - 49;
        if (key == 48) return 7;
        if (key >= 290 && key <= 301) return 131 + key - 290;
        switch (key) {
            case 256: return 111;
            case 257: return 66;
            case 258: return 61;
            case 259: return 67;
            case 260: return 124;
            case 261: return 112;
            case 262: return 22;
            case 263: return 21;
            case 264: return 20;
            case 265: return 19;
            case 266: return 92;
            case 267: return 93;
            case 268: return 122;
            case 269: return 123;
            case 280: return 115;
            case 32: return 62;
            case 340: return 59;
            case 341: return 113;
            case 342: return 57;
            case 344: return 60;
            case 345: return 114;
            case 346: return 58;
            case 39: return 75;
            case 44: return 55;
            case 45: return 69;
            case 46: return 56;
            case 47: return 76;
            case 59: return 74;
            case 61: return 70;
            case 91: return 71;
            case 92: return 73;
            case 93: return 72;
            case 96: return 68;
            default: return 0;
        }
    }

    public static void sendTouch(int pointerId, int action, int x, int y, float pressure) {
        if (!enabled) return;
        cursorX = clampX(x);
        cursorY = clampY(y);
        SDLActivity.onNativeTouch(0, pointerId, action,
                cursorX / Math.max(1, width), cursorY / Math.max(1, height),
                Math.max(0.0f, Math.min(1.0f, pressure)));
    }

    public static void sendMousePosition(int x, int y) {
        if (!enabled) return;
        cursorX = clampX(x);
        cursorY = clampY(y);
        SDLActivity.onNativeMouse(0, MotionEvent.ACTION_MOVE, cursorX, cursorY, false);
    }

    public static void sendMouseMove(int dx, int dy) {
        if (!enabled) return;
        cursorX = clampX(cursorX + dx);
        cursorY = clampY(cursorY + dy);
        SDLActivity.onNativeMouse(0, MotionEvent.ACTION_MOVE, dx, dy, true);
    }

    /** button uses GLFW values: 0=left, 1=right, 2=middle. */
    public static void sendMouseButton(int button, boolean down) {
        if (!enabled) return;
        // Android BUTTON_PRIMARY/SECONDARY/TERTIARY masks map to SDL left/right/middle.
        int mask = button == 0 ? 1 : (button == 1 ? 2 : (button == 2 ? 4 : 0));
        if (mask == 0) return;
        SDLActivity.onNativeMouse(down ? mask : 0,
                down ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_UP,
                cursorX, cursorY, false);
    }

    public static void onPause() {
        if (enabled) {
            mouseGrabbed = false;
            SDLActivity.nativePause();
        }
    }

    public static void onResume() {
        if (enabled) SDLActivity.nativeResume();
    }

    private static float clampX(float x) {
        return Math.max(0.0f, Math.min(Math.max(1, width - 1), x));
    }

    private static float clampY(float y) {
        return Math.max(0.0f, Math.min(Math.max(1, height - 1), y));
    }
}
