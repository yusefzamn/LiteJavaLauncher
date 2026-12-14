package com.litejava.launcher.minecraft;

import android.content.Context;
import android.os.Build;
import java.io.File;

/** Reports runtime readiness without pretending a desktop JRE can run on Android. */
public final class RuntimeStatus {
    private RuntimeStatus() {}
    public static String describe(Context context) {
        String abi = Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "unknown";
        File runtimes = new File(context.getFilesDir(), "LiteJavaLauncherData/runtimes");
        return "معمارية الجهاز: " + abi + "\n" +
                "مجلد runtimes: " + (runtimes.exists() ? "موجود" : "غير مثبت") + "\n" +
                "حالة Java: لا يوجد Android JRE متوافق مضمّن.\n" +
                "حالة Renderer: لا يوجد محرك GLES/LWJGL مضمّن.\n" +
                "التشغيل معطّل عمداً حتى دمج واختبار محرك Android متوافق.";
    }
}
