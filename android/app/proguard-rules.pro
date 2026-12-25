# R8 for the release build: code shrunk and renamed (harder to read), nothing that is called by name is touched.
-repackageclasses
-ignorewarnings
-dontwarn **
-dontnote **

# Readable error lines in the dashboard (decoded with the private mapping file from the build).
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,Exceptions,*Annotation*
-renamesourcefileattribute SourceFile

# Called from web pages (YouTube player and search): the methods keep their names.
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Called from native code / by name inside the libraries: kept whole.
-keep class org.webrtc.** { *; }
-keep class livekit.org.webrtc.** { *; }
# The call engine's native code finds these Java classes / methods by name (JNI). A renamed or removed
# one makes the native side abort the whole app the moment a call starts (no Java error, no report).
-keep class org.jni_zero.** { *; }
-keep class J.** { *; }
-keep class org.chromium.** { *; }
-keep @interface **.CalledByNative
-keep @interface **.CalledByNativeUnchecked
-keepclasseswithmembers,includedescriptorclasses class * { @**.CalledByNative *; }
-keepclasseswithmembers,includedescriptorclasses class * { @**.CalledByNativeUnchecked *; }
-keepclasseswithmembers,includedescriptorclasses class * { native <methods>; }
-keep class com.huawei.hms.** { *; }
-keep class com.huawei.agconnect.** { *; }
-keep class com.huawei.hianalytics.** { *; }
-keep class com.huawei.updatesdk.** { *; }
-keep class com.huawei.android.hms.** { *; }
-keep interface com.huawei.hms.analytics.type.HAEventType { *; }
-keep class com.google.firebase.** { *; }
-keep class com.airbnb.lottie.** { *; }
-keep class androidx.media3.** { *; }

# Native methods, enums and Parcelables (the usual rules, stated again to be safe).
-keepclasseswithmembernames class * { native <methods>; }
-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }
-keepclassmembers class * implements android.os.Parcelable { public static final ** CREATOR; }

# Every screen, service, receiver and provider of the app is started by name.
-keep class * extends android.app.Activity
-keep class * extends android.app.Service
-keep class * extends android.content.BroadcastReceiver
-keep class * extends android.content.ContentProvider
-keep class * extends android.app.Application
-keep class com.Passkalchannel.MlsNative { *; }
