# LiteJava Launcher 1.5 — Automatic ARM64 Java setup

واجهة عربية خفيفة لإعدادات الأداء وفهرس إصدارات Minecraft الرسمي.

## الجديد في 1.3
- جلب كامل قائمة Mojang من `version_manifest_v2.json`.
- عرض إصدارات `release` و`snapshot` و`old_beta` و`old_alpha` المتاحة في الفهرس.
- مربع بحث/اختيار قابل للكتابة لتصفية الإصدارات حسب رقمها.
- اختيار أحدث إصدار مستقر افتراضياً، مع إمكانية اختيار إصدار آخر أو لقطة تجريبية.
- تنزيل بيانات الإصدار وملف Client JAR والمكتبات العامة والأصول العامة للإصدار المختار، مع التحقق من SHA-1 حيث يوفره الفهرس.
- إبقاء التنزيل في worker thread مع تسجيل التقدم.

## حدود مهمة
هذه النسخة تدعم **عرض واختيار كل الإدخالات الموجودة في فهرس Mojang ومحاولة تنزيل ملفات الإصدار المحدد**. لا يعني ظهور إصدار في القائمة أنه قابل للتشغيل على Android. قد تكون بعض الإدخالات التاريخية بلا Client download في الفهرس، وقد تتطلب الإصدارات المختلفة Java 8 أو 17 أو 21 ومكتبات native خاصة بمحرك Android.

لا تشغّل هذه النسخة Minecraft حتى الآن. لا يوجد Android JRE مضمّن، ولا دمج LWJGL/GLFW أو Renderer، ولا تنزيل/تهيئة native runtime، ولا تسجيل دخول Microsoft. زر التشغيل يعرض حالة الجاهزية فقط. كما أن تنزيل المكتبات العامة لا يجهز ملفات native المكتبية لتعمل على Android.

## المرحلة الهندسية التالية
النهج العملي هو دمج محرك Android قائم بدلاً من محاولة بناء JVM ورسوميات من الصفر. مستودع PojavLauncher القديم مؤرشف؛ المشروع اللاحق الذي ينبغي تقييمه هو Amethyst Android. يجب مراجعة توافقه مع المشروع، تعليمات البناء، تراخيص LGPL-3.0 وتراخيص كل مكون، وعدم اعتباره dependency بسيطة.

مراجع: https://github.com/AngelAuraMC/Amethyst-Android و https://github.com/TeamPojavLauncher/PojavLauncher

## البناء
يتطلب JDK 17 وAndroid SDK 34 وGradle 8.4:
```bash
gradle assembleDebug
```
الناتج: `app/build/outputs/apk/debug/app-debug.apk`.

## تنبيه تنزيل
قد تكون ملفات الأصول كبيرة جداً حسب الإصدار. اختر إصداراً واحداً فقط في كل مرة، وتأكد من توفر مساحة واتصال مستقر. الملفات تحفظ داخل مساحة التطبيق الخاصة في `files/LiteJavaLauncherData/game`.


## v1.4 — Progress, component file pickers, and artwork
- Added a per-file download progress bar and percentage during downloads. When a server does not provide a content length, the UI shows an indeterminate progress state.
- Added Android Storage Access Framework pickers for a Java Runtime archive, LWJGL file, and Renderer file.
- Selected document URIs and display names are persisted in app preferences.
- Added original voxel-world artwork to the app header.
- Important: selecting a file only saves its URI. This does not extract, validate, install, or execute Java/LWJGL/Renderer components. A compatible runtime integration and renderer bridge are still required before Minecraft can launch.


## v1.5 — Automatic ARM64 Java runtime download (first integration milestone)
- Added an in-app Java 17 / Java 21 selector and automatic downloader for Android ARM64.
- Downloads use the published AngelAuraMC OpenJDK release assets and verify the archive with pinned SHA-256 values before extraction.
- Extracts `.tar.xz` archives into app-private storage, preserving executable bits and symbolic/hard links, with path traversal checks.
- The runtime archive is downloaded and unpacked only. It is **not yet registered with an Android JVM bootstrapper**. LWJGL and Renderer automatic installation and the actual game launch bridge remain subsequent integration work; the app must not claim Minecraft is launch-ready yet.
- Manual component pickers remain as a fallback.

## v1.6 — Full visual redesign ("midnight sunset")
- New design system: deep indigo night surfaces, sunset amber primary actions, mint/sky/violet accents, glass cards and rounded corners.
- Reworked home lobby chrome: glass top bar with icon tabs and brand mark, redesigned play dock (version / RAM chip / profile / gradient play button), glass welcome plate, restyled missing-files banner.
- Redesigned the 3D lobby station cards (MODS / SHADERS / RESOURCE PACKS / WORLDS) with the new glass look, and added a faint star field to the sunset sky.
- Restyled every screen: page headers, section labels, settings cards, sliders, checkboxes, spinners, dialogs and navigation states.
- Added an adaptive app icon (indigo night background with the amber voxel cube) and replaced the placeholder launcher icon.
