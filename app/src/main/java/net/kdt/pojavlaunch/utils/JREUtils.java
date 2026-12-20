package net.kdt.pojavlaunch.utils;

/**
 * Minimal JNI compatibility facade for the release of PojavExec bundled
 * with LiteJavaLauncher. This native method releases PojavExec's ANativeWindow.
 */
public final class JREUtils {
    private JREUtils() {}

    public static native void releaseBridgeWindow();

    static {
        System.loadLibrary("pojavexec");
    }
}
