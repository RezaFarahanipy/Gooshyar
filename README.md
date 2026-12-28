# گوشیار (Gooshyar)
دستیار صوتی فارسی و آفلاین برای اندروید، بر پایه‌ی [tinyasr](https://github.com/dkaraush/tinyasr).

## طرح رابط (رویه)
- یک صفحه، راست‌به‌چپ، تم روشن: زمینه `#F8FAFC`، رنگ اصلی `#4F46E5`، تأکید `#14B8A6`، فونت وزیرمتن.
- بالا: نام برنامه و دکمه‌ی تنظیمات.
- وسط: گفتگو به شکل حباب (متن شما و پاسخ دستیار). متن ناتمام کم‌رنگ دیده می‌شود.
- پایین: دکمه‌ی گرد بزرگ میکروفون با موج متحرک هنگام شنیدن.
- حالت‌ها: آماده ← در حال شنیدن ← انجام فرمان ← نتیجه یا خطا.

## فرمان‌های نسخه‌ی اول
| گفتار | کار در اندروید |
|---|---|
| «زنگ بزن به علی» | `ACTION_DIAL` (نیاز به مجوز مخاطبین) |
| «ساعت هفت بیدارم کن» | `AlarmClock.ACTION_SET_ALARM` |
| «تایمر ده دقیقه» | `AlarmClock.ACTION_SET_TIMER` |
| «دوربین رو باز کن» | `getLaunchIntentForPackage` |
| «چراغ قوه روشن» | `CameraManager.setTorchMode` |
| «جستجو کن ...» | باز کردن مرورگر |

tinyasr فقط صدا را به متن تبدیل می‌کند؛ فهمیدن فرمان را باید خودمان بنویسیم (اول با قاعده‌های ساده). اعداد و «ی/ک» را قبل از تطبیق یکسان‌سازی کنید.

## ساختار
```
gooshyar/
  .github/workflows/build.yml
  app/src/main/
    AndroidManifest.xml
    assets/        (مدل‌ها؛ در CI ساخته می‌شوند)
    cpp/           CMakeLists.txt, jni.c, tinyasr.h
    jniLibs/arm64-v8a/libtinyasr.a   (در CI)
    java/ir/gooshyar/  MainActivity.kt, AsrEngine.kt, Commands.kt
```

## ساخت با GitHub Actions
نصب هیچ برنامه‌ای روی کامپیوتر لازم نیست. `build.yml`:
```yaml
name: apk
on: [push, workflow_dispatch]
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with: { distribution: temurin, java-version: 17 }
      - uses: gradle/actions/setup-gradle@v4
        with: { gradle-version: "8.9" }
      - name: tinyasr
        run: |
          git clone https://github.com/dkaraush/tinyasr
          cd tinyasr && git checkout 39021c5372df3d311c9968583c60331e03ab097b
          rustup target add aarch64-linux-android
          cargo build --release --features c-api --target aarch64-linux-android
          M=../app/src/main
          mkdir -p $M/assets $M/cpp $M/jniLibs/arm64-v8a
          gunzip -c models/fa.tzf.gz > $M/assets/fa.tzf
          gunzip -c models/silero_vad.onnx.gz > $M/assets/silero_vad.onnx
          cp include/tinyasr.h $M/cpp/
          cp target/aarch64-linux-android/release/libtinyasr.a $M/jniLibs/arm64-v8a/
      - run: gradle assembleDebug
      - uses: actions/upload-artifact@v4
        with: { name: gooshyar, path: app/build/outputs/apk/debug/*.apk }
```
در `app/build.gradle.kts` مقدار `abiFilters` را `arm64-v8a` بگذارید و CMake را با `externalNativeBuild` وصل کنید.

## پل بومی
`CMakeLists.txt`:
```cmake
cmake_minimum_required(VERSION 3.22)
project(gooshyar C)
add_library(tinyasr STATIC IMPORTED)
set_target_properties(tinyasr PROPERTIES IMPORTED_LOCATION
  ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libtinyasr.a)
add_library(gooshyar SHARED jni.c)
target_link_libraries(gooshyar tinyasr m dl log)
```
`jni.c`:
```c
#include <jni.h>
#include "tinyasr.h"
#define F(n) Java_ir_gooshyar_Native_##n

JNIEXPORT jlong JNICALL F(load)(JNIEnv *e, jobject o, jstring a, jstring v) {
    const char *ap = (*e)->GetStringUTFChars(e, a, 0);
    const char *vp = (*e)->GetStringUTFChars(e, v, 0);
    char err[256];
    tinyasr_models *m = tinyasr_load_file(ap, vp, err, sizeof err);
    if (m) tinyasr_set_threads(m, 2);
    (*e)->ReleaseStringUTFChars(e, a, ap);
    (*e)->ReleaseStringUTFChars(e, v, vp);
    return (jlong)m;
}
JNIEXPORT jlong JNICALL F(start)(JNIEnv *e, jobject o, jlong m) {
    char err[256];
    return (jlong)tinyasr_session_new((tinyasr_models *)m, "fa", 0, 0, 0, err, sizeof err);
}
JNIEXPORT jstring JNICALL F(push)(JNIEnv *e, jobject o, jlong s, jfloatArray pcm, jint n) {
    jfloat *p = (*e)->GetFloatArrayElements(e, pcm, 0);
    const char *r = tinyasr_session_push((tinyasr_session *)s, p, n);
    (*e)->ReleaseFloatArrayElements(e, pcm, p, JNI_ABORT);
    return (*e)->NewStringUTF(e, r ? r : "[]");
}
JNIEXPORT jstring JNICALL F(finish)(JNIEnv *e, jobject o, jlong s) {
    const char *r = tinyasr_session_finish((tinyasr_session *)s);
    jstring out = (*e)->NewStringUTF(e, r ? r : "[]");
    tinyasr_session_free((tinyasr_session *)s);
    return out;
}
```
`AsrEngine.kt` (بخش اصلی):
```kotlin
object Native {
    init { System.loadLibrary("gooshyar") }
    external fun load(asr: String, vad: String): Long
    external fun start(model: Long): Long
    external fun push(session: Long, pcm: FloatArray, n: Int): String
    external fun finish(session: Long): String
}
```
- فایل‌های `assets` را بار اول در `filesDir` کپی کنید و مسیرشان را به `load` بدهید.
- ضبط: `AudioRecord` با 16000Hz، mono، `ENCODING_PCM_FLOAT`، در یک thread جدا. همه‌ی فراخوانی‌های یک session روی همان thread باشد.
- خروجی JSON است: `commit` کلمات قطعی، `partial` متن موقت، `eou` با `p>0.5` پایان جمله (ضبط را متوقف و `finish` را صدا بزنید).

## فراخوانی به‌عنوان دستیار
در `AndroidManifest.xml` مجوزهای `RECORD_AUDIO` و `READ_CONTACTS`، و روی `MainActivity`:
```xml
<intent-filter>
  <action android:name="android.intent.action.ASSIST" />
  <category android:name="android.intent.category.DEFAULT" />
</intent-filter>
```
سپس گوشیار را در تنظیمات گوشی «برنامه‌ی دستیار دیجیتال» کنید (اگر در فهرست نیامد، باید `VoiceInteractionService` اضافه شود). بیدار شدن با صدا (wake word) در نسخه‌ی اول نیست. مجوز `INTERNET` لازم نیست.

## ترتیب کار
1. پروژه‌ی خالی Compose و workflow تا یک APK ساده ساخته شود.
2. پل بومی و نمایش متن گفتار.
3. `Commands.kt` و فرمان‌ها.
4. دکمه‌ی دستیار، Quick Settings tile و ظاهر نهایی.

## مجوز
tinyasr و مدل‌هایش GPL-3.0 هستند؛ اگر برنامه را منتشر کنید، کد آن هم باید با GPL-3.0 متن‌باز باشد.
