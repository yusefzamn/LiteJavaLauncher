package net.kdt.pojavlaunch.utils;

/**
 * Minimal JNI compatibility facade for the release of PojavExec bundled
 * with LiteJavaLauncher. This native method releases PojavExec's ANativeWindow.
 */
public final class JREUtils {
    private JREUtils() {}

    // Exact JNI API exported by Amethyst/PojavExec's libpojavexec.so.
    public static native void setupBridgeWindow(Object surface);
    public static native void releaseBridgeWindow();

    static {
        System.loadLibrary("pojavexec");
    }
}
