# Keep JNI entry points available to the native Rust library.
-keep class com.callguard.NativeFilter { *; }
# libphonenumber loads serialized metadata by package-relative resource names.
-keep class com.google.i18n.phonenumbers.** { *; }
-keepclassmembers enum com.callguard.** { *; }
