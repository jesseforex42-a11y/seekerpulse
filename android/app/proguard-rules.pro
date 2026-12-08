# Keep MWA & OkHttp classes intact for R8 release builds
-keep class com.solana.mobilewalletadapter.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**
