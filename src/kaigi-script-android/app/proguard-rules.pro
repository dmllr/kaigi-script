# Keep JNI entry points and native bridge classes
-keep class com.eillance.kaigiscript.engine.** { *; }

# Keep Room entities/DAOs and Kotlin serialization classes
-keepattributes *Annotation*, InnerClasses, Signature
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}
