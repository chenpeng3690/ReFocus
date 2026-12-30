# ---------------- Shizuku ----------------
# Shizuku API 通过 Binder / 反射与 Shizuku 服务通信，整体保留
-keep class rikka.shizuku.** { *; }
-keep interface rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**

# ---------------- 系统组件与回调 ----------------
# 清单中声明的 Activity / Service / Receiver / Provider 由 R8 自动保留；
# 这里额外保留无障碍服务与广播接收器的入口方法，避免被内联/改名后系统无法回调
-keep class com.refocus.app.core.RefocusAccessibilityService { *; }
-keep class com.refocus.app.core.EventReceiver { *; }
-keep class com.refocus.app.core.ActionReceiver { *; }
-keep class com.refocus.app.core.BootReceiver { *; }

# 保留行号，便于线上崩溃定位；隐藏原始源文件名
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# 移除日志调用
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
