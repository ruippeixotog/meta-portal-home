-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn java.awt.**
# Vosk is called through JNA, which finds classes and fields by name.
-keep class com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-keep class net.ruippeixotog.metaportalhome.Vocabulary { *; }
