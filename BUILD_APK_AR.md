# بناء ملف APK

## عبر GitHub Actions
1. ارفع محتويات هذا المجلد إلى مستودع GitHub جديد.
2. افتح تبويب Actions وفعّل GitHub Actions إذا طُلب ذلك.
3. شغّل سير العمل Build Debug APK من Run workflow، أو ادفع commit إلى الفرع main أو master.
4. بعد نجاح البناء، افتح نتيجة التشغيل ثم قسم Artifacts.
5. نزّل LiteJavaLauncher-debug. يحتوي على app-debug.apk.

## بناء محلياً
يتطلب JDK 17 وAndroid SDK (منصة Android 34) وGradle 8.4:
```bash
gradle assembleDebug
```
الملف الناتج:
`app/build/outputs/apk/debug/app-debug.apk`

هذا مشروع Debug غير موقّع للنشر على المتجر. إنشاء APK لا يعني أن محرك Minecraft الفعلي مدمج؛ التطبيق الحالي يضم إدارة إعدادات وتجهيز تنزيل ملفات Minecraft، وليس بيئة تشغيل كاملة.


### v1.5 dependencies
The Gradle build downloads Apache Commons Compress and XZ for safe `.tar.xz` runtime extraction. Keep internet access enabled during the GitHub Actions build.
