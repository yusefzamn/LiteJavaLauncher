package com.zhayi.qookix.tauri;

import android.view.Surface;

/**
 * JNI entry point exported by the bundled PojavExec library.
 * It connects the Activity Surface to PojavExec's own ANativeWindow.
 */
public final class TauriBridge {
    private TauriBridge() {}

    public static native void nativeSetupBridgeWindow(Surface surface);

    static {
        System.loadLibrary("pojavexec");
    }
}
