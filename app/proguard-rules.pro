# WAudioSticker ProGuard / R8 rules
-keep class com.stiksound.studio.service.WhatsAppEngineService { native <methods>; }
-keep class com.stiksound.studio.engine.SimpleStickerNativeEncoder { native <methods>; }
-keep class com.arthenica.ffmpegkit.** { *; }
-dontwarn com.arthenica.ffmpegkit.**
