# ProGuard 规则 - 学霸帝AI

# ── 通用 ────────────────────────────────────────────────────
-keepattributes *Annotation*
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature
-keepattributes Exceptions

# ── Kotlin ──────────────────────────────────────────────────
-keep class kotlin.Metadata { *; }
-dontwarn kotlin.**
-keepclassmembers class **$WhenMappings {
    <fields>;
}

# ── MNN 保留 ────────────────────────────────────────────────
-keep class com.alibaba.mnn.** { *; }
-keep class com.xuebaodi.ai.engine.** { *; }

# ── AndroidX ─────────────────────────────────────────────────
-keep class androidx.** { *; }
-keep interface androidx.** { *; }

# ── Material Design ──────────────────────────────────────────
-keep class com.google.android.material.** { *; }

# ── 序列化 ──────────────────────────────────────────────────
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# ── JNI ─────────────────────────────────────────────────────
-keepclasseswithmembernames class * {
    native <methods>;
}

# ── OkHttp ──────────────────────────────────────────────────
-dontwarn okhttp3.**
-dontwarn okio.**
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }

# ── 资源文件 ────────────────────────────────────────────────
-keep raw resources (e.g., raw/*)
