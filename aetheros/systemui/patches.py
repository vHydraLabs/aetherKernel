"""aetherOS' changes to SystemUI's code (smali, lineage-24.0).

Each patch: (smali file, exact old text, new text, why). The old text must occur
exactly once in the file, or the build stops: a new LineageOS SystemUI needs the
patches looked at again.

Brightness slider (Quick Settings), ColorOS-like: a thick pill that fills up,
without the thin handle. Source: packages/SystemUI/src/com/android/systemui/
brightness/ui/compose/BrightnessSlider.kt (BrightnessSliderDimensions.Default,
InternalDimensions).
"""

D = "com/android/systemui/brightness/ui/compose/"

PATCHES = [
    (D + "BrightnessSliderDimensions.smali",
     "const/high16 v4, 0x40800000    # 4.0f",
     "const/high16 v4, 0x0    # aetherOS: thumbWidth 4 dp -> 0 (no handle)",
     "no handle"),
    (D + "BrightnessSliderDimensions.smali",
     "const/high16 v5, 0x42200000    # 40.0f",
     "const/high16 v5, 0x42500000    # aetherOS: trackHeight 40 dp -> 52 dp",
     "thicker track"),
    (D + "BrightnessSliderDimensions.smali",
     "const/high16 v8, 0x41c00000    # 24.0f",
     "const/high16 v8, 0x42000000    # aetherOS: backgroundRoundedCorner 24 dp -> 32 dp",
     "rounder frame"),
    (D + "InternalDimensions.smali",
     "const/high16 v0, 0x41400000    # 12.0f",
     "const/high16 v0, 0x41d00000    # aetherOS: SliderTrackRoundedCorner 12 dp -> 26 dp (pill)",
     "pill track"),
    (D + "InternalDimensions.smali",
     "sput v1, Lcom/android/systemui/brightness/ui/compose/InternalDimensions;->IconPadding:F\n",
     "sput v1, Lcom/android/systemui/brightness/ui/compose/InternalDimensions;->IconPadding:F\n\n"
     "    const/4 v0, 0x0    # aetherOS: ThumbTrackGapSize 6 dp -> 0 (one continuous pill)\n",
     "no gap"),
]
