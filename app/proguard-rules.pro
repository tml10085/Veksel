# Veksel 是开源的，混淆类名没有意义，还会让崩溃日志看不懂；只做删减和优化。
-dontobfuscate

# 崩溃日志里保留文件名和行号
-keepattributes SourceFile,LineNumberTable

# ML Kit OCR：它的内部类有一部分是原生代码（JNI）和反射在用，R8 看不到，优化后会出空指针
# （build-54 真机：NullPointerException 读 com.google.mlkit.vision.text.internal.zzo.zza，
#  调用处被 R8 合并进了别的类的 lambda）。整个 ML Kit 和它带的 gms 内部包都原样保留。
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_** { *; }
-keep class com.google.android.gms.vision.** { *; }
-keep class com.google.android.odml.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
