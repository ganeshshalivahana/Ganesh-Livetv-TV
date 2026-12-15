# Release (R8) rules.
#
# Kotlin stdlib/coroutines internals are reached reflectively and across
# package boundaries (e.g. androidx.startup Class.forName during process
# start). Shrinking/obfuscating kotlin.** crashes the app at launch with
# IllegalAccessError, so keep those packages intact. Media3 and Compose
# ship their own consumer rules and are optimized normally.
-keep class kotlin.** { *; }
-keep class kotlinx.coroutines.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,AnnotationDefault
-dontwarn kotlin.**
-dontwarn kotlinx.coroutines.**
