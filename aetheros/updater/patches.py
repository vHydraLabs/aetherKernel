"""aetherOS' changes to the code of LineageOS' Updater (smali, lineage-24.0),
the "Software update" page.

Format as in aetheros/systemui/patches.py: (smali file, exact old text, new
text, why); the old text must occur exactly once, or the build stops.

Source: packages/apps/Updater (Compose): deviceinfo/UpdaterCard.kt,
deviceinfo/actions/DeviceInfoActionButtons.kt, updates/button/ActionBar.kt,
updatescheck/UpdatesCheck.kt. The helpers are in java/dev/aetheros/updater/Hero.java.

- The card at the top shows aetherOS' picture (/product/etc/aetheros/update-hero.webp)
  in place of LineageOS' dot pattern, with a dark fade under the version, build and
  security patch chips; it is 150 dp taller; the wordmark and version row at its top
  is hidden (the picture has the name).
- Buttons in iOS 26 blue: "Check for updates", the update's main action (download,
  install, reboot) and "Changelog" filled, white text; the others blue text.
"""

H = "Ldev/aetheros/updater/Hero;"
CARD = "org/lineageos/updater/deviceinfo/UpdaterCardKt$$ExternalSyntheticLambda5.smali"
ROW = "org/lineageos/updater/deviceinfo/UpdaterCardKt$$ExternalSyntheticLambda0.smali"
ACT = "org/lineageos/updater/deviceinfo/actions/DeviceInfoActionButtonsKt.smali"
BAR = "org/lineageos/updater/updates/button/ActionBarKt.smali"
CHECK = "org/lineageos/updater/updatescheck/UpdatesCheckKt.smali"
CS = "Lorg/lineageos/updater/deviceinfo/actions/ComposableSingletons$DeviceInfoActionButtonsKt;"

PATCHES = [
    (CARD,
     "    invoke-virtual {v6, v7, p0, v5}, Landroid/graphics/RuntimeShader;->setFloatUniform(Ljava/lang/String;FF)V\n",
     "    invoke-virtual {v6, v7, p0, v5}, Landroid/graphics/RuntimeShader;->setFloatUniform(Ljava/lang/String;FF)V\n\n"
     "    move v8, p0    # aetherOS: card width, for Hero.shader\n",
     "keep the card width"),
    (CARD,
     "    new-instance p0, Landroidx/compose/ui/graphics/BrushKt$ShaderBrush$1;\n",
     f"    invoke-static {{v6, v8, v5}}, {H}->shader(Landroid/graphics/Shader;FF)Landroid/graphics/Shader;\n\n"
     "    move-result-object v6    # aetherOS: the picture instead of the pattern\n\n"
     "    new-instance p0, Landroidx/compose/ui/graphics/BrushKt$ShaderBrush$1;\n",
     "picture as the card background"),
    (ROW,
     "    const/high16 v13, 0x42400000    # 48.0f\n",
     "    const/high16 v13, 0x43160000    # aetherOS: 48 dp -> 150 dp, room for the picture\n",
     "taller card"),
    (ROW,
     "    const/16 v25, 0x28\n",
     "    const/16 v25, 0x8    # aetherOS: alpha given (v21 = 0f): wordmark hidden\n",
     "wordmark hidden"),
    (ROW,
     "    const/4 v10, 0x1\n\n    invoke-static/range {v11 .. v31}, Landroidx/compose/material3/TextKt;->Text-Nvy7gAk(",
     "    const/4 v10, 0x1\n\n    const-string v11, \"\"    # aetherOS: version next to the wordmark hidden\n\n"
     "    invoke-static/range {v11 .. v31}, Landroidx/compose/material3/TextKt;->Text-Nvy7gAk(",
     "row text hidden"),
    (ACT,
     f"    sget-object v6, {CS}->lambda$1301253371:Landroidx/compose/runtime/internal/ComposableLambdaImpl;\n",
     f"    sget-object v6, {CS}->lambda$1301253371:Landroidx/compose/runtime/internal/ComposableLambdaImpl;\n\n"
     f"    invoke-static {{}}, {H}->filled()Landroidx/compose/material3/ButtonColors;\n\n"
     "    move-result-object v4    # aetherOS: Changelog, blue filled\n",
     "changelog button blue"),
    (ACT,
     f"    sget-object v6, {CS}->lambda$-1013928156:Landroidx/compose/runtime/internal/ComposableLambdaImpl;\n",
     f"    sget-object v6, {CS}->lambda$-1013928156:Landroidx/compose/runtime/internal/ComposableLambdaImpl;\n\n"
     f"    invoke-static {{}}, {H}->text()Landroidx/compose/material3/ButtonColors;\n\n"
     "    move-result-object v4    # aetherOS: Report issues, blue text\n",
     "report button blue"),
    (BAR,
     "    const/4 v6, 0x0\n\n    const/4 v7, 0x0\n\n    const/4 v8, 0x0\n\n"
     "    invoke-static/range {v2 .. v11}, Landroidx/compose/material3/ButtonKt;->FilledTonalButton(",
     f"    invoke-static {{}}, {H}->filled()Landroidx/compose/material3/ButtonColors;\n\n"
     "    move-result-object v6    # aetherOS: main action, blue filled\n\n"
     "    const/4 v7, 0x0\n\n    const/4 v8, 0x0\n\n"
     "    invoke-static/range {v2 .. v11}, Landroidx/compose/material3/ButtonKt;->FilledTonalButton(",
     "main action blue"),
    (BAR,
     "    const/4 v6, 0x0\n\n    const/4 v7, 0x0\n\n    const/4 v8, 0x0\n\n"
     "    invoke-static/range {v2 .. v11}, Landroidx/compose/material3/ButtonKt;->OutlinedButton(",
     f"    invoke-static {{}}, {H}->text()Landroidx/compose/material3/ButtonColors;\n\n"
     "    move-result-object v6    # aetherOS: other actions, blue text\n\n"
     "    const/4 v7, 0x0\n\n    const/4 v8, 0x0\n\n"
     "    invoke-static/range {v2 .. v11}, Landroidx/compose/material3/ButtonKt;->OutlinedButton(",
     "other actions blue"),
    (CHECK,
     "    invoke-virtual/range {v10 .. v18}, Landroidx/compose/material3/ButtonColors;->copy-jRlVdoo(JJJJ)Landroidx/compose/material3/ButtonColors;\n\n"
     "    move-result-object v4\n",
     "    invoke-virtual/range {v10 .. v18}, Landroidx/compose/material3/ButtonColors;->copy-jRlVdoo(JJJJ)Landroidx/compose/material3/ButtonColors;\n\n"
     "    move-result-object v4\n\n"
     f"    invoke-static {{}}, {H}->filled()Landroidx/compose/material3/ButtonColors;\n\n"
     "    move-result-object v4    # aetherOS: Check for updates, blue filled\n",
     "check button blue"),
]

JAVA = [
    ("dev/aetheros/updater/Hero.java", "classes.dex"),
]

ADD = []
