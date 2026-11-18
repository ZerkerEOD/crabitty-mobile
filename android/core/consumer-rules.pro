# Applied to the app when it minifies (release). Unverified until a release build runs (O6).
# JNA reflects over its own classes and over the generated binding classes that implement or
# extend its types (Library interfaces, Structure, Callback).
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-dontwarn java.awt.**
# NativeSurface: its natives are registered by class name from JNI_OnLoad, so the class name
# and the native method names must survive. The default optimize rules already contain
# `-keepclasseswithmembernames class * { native <methods>; }`; repeated here so the library
# does not depend on which default file the app picks.
-keepclasseswithmembernames class * { native <methods>; }
