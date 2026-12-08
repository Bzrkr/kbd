# Vosk + JNA: нативные биндинги ищут классы по имени через рефлексию/JNI
-keep class com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-dontwarn java.awt.**
-keepclasseswithmembernames class * { native <methods>; }
