.class public final Lcom/android/systemui/aetheros/ClockFont;
.super Ljava/lang/Object;
.source "ClockFont.smali"

# aetherOS: the lock screen and AOD clock's font.
#
# typeface(family, style): the font file named by Settings.Secure
# "aetheros_clock_font" (written by aetherSettings, with root), if it is a plain
# file name ending in .ttf, of a file in /product/fonts; otherwise, or on any
# error, Typeface.create(family, style) as before (AetherClock.ttf, Inter).
# SystemUI calls it once per process (DefaultClockProvider.FLEX_TYPEFACE is lazy),
# so aetherSettings restarts SystemUI after a change.

.method private constructor <init>()V
    .registers 1
    invoke-direct {p0}, Ljava/lang/Object;-><init>()V
    return-void
.end method

.method public static typeface(Ljava/lang/String;I)Landroid/graphics/Typeface;
    .registers 5

    :try_start_0
    invoke-static {}, Landroid/app/ActivityThread;->currentApplication()Landroid/app/Application;
    move-result-object v0
    if-eqz v0, :fallback

    invoke-virtual {v0}, Landroid/content/Context;->getContentResolver()Landroid/content/ContentResolver;
    move-result-object v0
    const-string v1, "aetheros_clock_font"
    invoke-static {v0, v1}, Landroid/provider/Settings$Secure;->getString(Landroid/content/ContentResolver;Ljava/lang/String;)Ljava/lang/String;
    move-result-object v0
    if-eqz v0, :fallback

    const-string v1, "[A-Za-z0-9_-]{1,64}\\.ttf"
    invoke-virtual {v0, v1}, Ljava/lang/String;->matches(Ljava/lang/String;)Z
    move-result v1
    if-eqz v1, :fallback

    new-instance v1, Ljava/io/File;
    const-string v2, "/product/fonts"
    invoke-direct {v1, v2, v0}, Ljava/io/File;-><init>(Ljava/lang/String;Ljava/lang/String;)V
    invoke-virtual {v1}, Ljava/io/File;->isFile()Z
    move-result v2
    if-eqz v2, :fallback

    new-instance v2, Landroid/graphics/Typeface$Builder;
    invoke-direct {v2, v1}, Landroid/graphics/Typeface$Builder;-><init>(Ljava/io/File;)V
    invoke-virtual {v2}, Landroid/graphics/Typeface$Builder;->build()Landroid/graphics/Typeface;
    move-result-object v2
    if-eqz v2, :fallback
    return-object v2
    :try_end_0
    .catch Ljava/lang/Throwable; {:try_start_0 .. :try_end_0} :fallback

    :fallback
    invoke-static {p0, p1}, Landroid/graphics/Typeface;->create(Ljava/lang/String;I)Landroid/graphics/Typeface;
    move-result-object v0
    return-object v0
.end method
