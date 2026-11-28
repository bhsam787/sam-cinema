# FFmpeg decoder is loaded reflectively by Media3 and calls back from JNI
-keep class androidx.media3.decoder.ffmpeg.** { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keep class androidx.media3.extractor.mkv.SamMatroskaExtractor { *; }
