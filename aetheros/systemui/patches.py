"""aetherOS' changes to SystemUI's code (smali, lineage-24.0).

Each patch: (smali file, exact old text, new text, why). The old text must occur
exactly once in the file, or the build stops: a new LineageOS SystemUI needs the
patches looked at again. ADD: new classes (smali files of aetheros/systemui/smali),
with the dex file they go into; JAVA: the same, written in Java.

Brightness slider (Quick Settings), ColorOS-like: a thick pill that fills up,
without the thin handle. Source: packages/SystemUI/src/com/android/systemui/
brightness/ui/compose/BrightnessSlider.kt (BrightnessSliderDimensions.Default,
InternalDimensions).
"""

D = "com/android/systemui/brightness/ui/compose/"
C = "com/android/systemui/shared/clocks/"
K = "com/android/systemui/keyguard/domain/interactor/"
M = "com/android/systemui/media/controls/ui/controller/"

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

    # Lock screen clock (customization/.../FlexClockController.kt FONT_AXES): bolder by
    # default, as ColorOS' (a weight picked in Wallpaper & style still wins).
    (C + "controller/FlexClockController.smali",
     "const/high16 v2, 0x43fa0000    # 500.0f",
     "const/high16 v2, 0x442f0000    # aetherOS: default clock weight 500 -> 700",
     "bold clock"),
    # Its font (DefaultClockProvider.FLEX_TYPEFACE, the lazy Typeface.create(
    # "google-sans-flex-clock")): the one picked in aetherSettings, if any (ClockFont).
    (C + "DefaultClockProvider$$ExternalSyntheticLambda0.smali",
     "invoke-static {p0, v0}, Landroid/graphics/Typeface;->create(Ljava/lang/String;I)Landroid/graphics/Typeface;",
     "invoke-static {p0, v0}, Lcom/android/systemui/aetheros/ClockFont;->typeface(Ljava/lang/String;I)Landroid/graphics/Typeface;",
     "clock font from aetherSettings"),
    # Notification cards, liquid glass rim (Glass.rim): drawn right after the card's
    # background, in its bounds and clip (NotificationBackgroundView.onDraw).
    ("com/android/systemui/statusbar/notification/row/NotificationBackgroundView.smali",
     "    invoke-virtual {v0, p1}, Landroid/graphics/drawable/Drawable;->draw(Landroid/graphics/Canvas;)V\n",
     "    invoke-virtual {v0, p1}, Landroid/graphics/drawable/Drawable;->draw(Landroid/graphics/Canvas;)V\n\n"
     "    invoke-static {p1, v0}, Lcom/android/systemui/aetheros/Glass;->rim(Landroid/graphics/Canvas;"
     "Landroid/graphics/drawable/Drawable;)V    # aetherOS: glass rim\n",
     "notification glass rim"),
    # Media player, liquid glass: its background artwork blurred and refracted at the
    # card's edge (Glass.artwork), right
    # where MediaControlPanel binds it (bindArtworkAndColors' lambda, on the main thread).
    (M + "MediaControlPanel$$ExternalSyntheticLambda23.smali",
     "    invoke-virtual {v2, v5, v5, v5, v5}, Landroid/widget/ImageView;->setPadding(IIII)V\n",
     "    invoke-virtual {v2, v5, v5, v5, v5}, Landroid/widget/ImageView;->setPadding(IIII)V\n\n"
     "    invoke-static {v2}, Lcom/android/systemui/aetheros/Glass;->artwork(Landroid/view/View;)V"
     "    # aetherOS: frosted artwork\n",
     "glass media player"),
    # Now Bar (NowBar.java): the lock screen (KeyguardRootView, inflated with the
    # notification shade window, and made for the picker's lock screen previews) adds
    # it as its first child, right after ConstraintLayout's constructor.
    ("com/android/systemui/keyguard/ui/view/KeyguardRootView.smali",
     "    invoke-direct {p0, p1, p2}, Landroidx/constraintlayout/widget/ConstraintLayout;-><init>"
     "(Landroid/content/Context;Landroid/util/AttributeSet;)V\n",
     "    invoke-direct {p0, p1, p2}, Landroidx/constraintlayout/widget/ConstraintLayout;-><init>"
     "(Landroid/content/Context;Landroid/util/AttributeSet;)V\n\n"
     "    invoke-static {p0}, Lcom/android/systemui/aetheros/NowBar;->attach(Landroid/view/ViewGroup;)V"
     "    # aetherOS: Now Bar\n",
     "Now Bar on the lock screen"),
    # Long press on the lock screen (KeyguardTouchHandlingInteractor.onLongPress, with
    # showMenu() inlined): open the wallpaper picker at once, as HyperOS does, instead
    # of showing AOSP's "Customize lock screen" button first. The flag set instead,
    # _shouldOpenSettings, is what that button sets (showSettings()); the settings menu
    # binder, always attached to the lock screen, then opens the picker.
    (K + "KeyguardTouchHandlingInteractor.smali",
     "    sget-object v0, Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;\n\n"
     "    iget-object v1, p0, Lcom/android/systemui/keyguard/domain/interactor/KeyguardTouchHandlingInteractor;"
     "->_isMenuVisible:Lkotlinx/coroutines/flow/StateFlowImpl;",
     "    sget-object v0, Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;\n\n"
     "    # aetherOS: long press opens the picker (showSettings), not the menu (showMenu)\n"
     "    iget-object v1, p0, Lcom/android/systemui/keyguard/domain/interactor/KeyguardTouchHandlingInteractor;"
     "->_shouldOpenSettings:Lkotlinx/coroutines/flow/StateFlowImpl;",
     "long press to the picker"),
]

# New classes written in Java (aetheros/systemui/java): compiled against the
# public SDK (android.jar) with javac and d8, then added like the smali ones.
JAVA = [
    ("com/android/systemui/aetheros/Glass.java", "classes3.dex"),
    ("com/android/systemui/aetheros/NowBar.java", "classes3.dex"),
]

ADD = [
    # (smali file under aetheros/systemui/smali, dex file it goes into)
    ("com/android/systemui/aetheros/ClockFont.smali", "classes3.dex"),
]
