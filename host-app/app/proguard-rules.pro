# No reflection or serialization is used by the host app. Keep defaults.

# Shizuku UserService: keep class and constructors (no-arg and Context) so the
# Shizuku server can instantiate it via reflection in the UID 2000 process.
-keep class com.microlinux.avflab.shizuku.UserService { <init>(); <init>(android.content.Context); }
-keep class com.microlinux.avflab.shizuku.UserService$* { *; }

# AIDL interface and Stub generated for the UserService.
-keep interface com.microlinux.avflab.shizuku.IShizukuUserService { *; }
-keep class com.microlinux.avflab.shizuku.IShizukuUserService$* { *; }

# Shizuku SDK (rikka.shizuku / moe.shizuku) must stay intact.
-keep class rikka.shizuku.** { *; }
-keep interface rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep interface moe.shizuku.** { *; }

# Keep BuildConfig (used by UserServiceArgs version/debuggable).
-keep class com.microlinux.avflab.BuildConfig { *; }