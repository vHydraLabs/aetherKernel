# Compose and Kotlin ship their own consumer rules.

# ONNX Runtime: its native code looks up these classes by name.
-keep class ai.onnxruntime.** { *; }
# Wallpaper engine: onAmbientModeChanged overrides a framework @SystemApi method
# the public SDK does not show; keep it under its own name.
-keepclassmembers class dev.aether.kernelmanager.aod.SubjectWallpaperService$SubjectEngine {
    public void onAmbientModeChanged(boolean, long);
}
