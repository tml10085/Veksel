# Veksel 是开源的，混淆类名没有意义，还会让崩溃日志看不懂；只做删减和优化。
-dontobfuscate

# 崩溃日志里保留文件名和行号
-keepattributes SourceFile,LineNumberTable
