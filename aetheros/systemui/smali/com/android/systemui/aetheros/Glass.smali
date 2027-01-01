.class public final Lcom/android/systemui/aetheros/Glass;
.super Ljava/lang/Object;
.source "Glass.smali"

# aetherOS: frosted glass media player.
#
# artwork(view): blurs the media player's background artwork (MediaViewHolder.albumView,
# the album art with SystemUI's dark gradient over it) by 28 dp, with
# RenderEffect (public API since Android 12, drawn by the GPU). The player's text
# and buttons are other views and stay sharp. Called each time the artwork is
# bound; on any error the artwork stays as it was.

.method private constructor <init>()V
    .registers 1
    invoke-direct {p0}, Ljava/lang/Object;-><init>()V
    return-void
.end method

.method public static artwork(Landroid/view/View;)V
    .registers 4

    :try_start_0
    if-eqz p0, :done

    invoke-virtual {p0}, Landroid/view/View;->getResources()Landroid/content/res/Resources;
    move-result-object v0
    invoke-virtual {v0}, Landroid/content/res/Resources;->getDisplayMetrics()Landroid/util/DisplayMetrics;
    move-result-object v0
    iget v0, v0, Landroid/util/DisplayMetrics;->density:F
    const/high16 v1, 0x41e00000    # 28.0f
    mul-float/2addr v0, v1

    sget-object v1, Landroid/graphics/Shader$TileMode;->CLAMP:Landroid/graphics/Shader$TileMode;
    invoke-static {v0, v0, v1}, Landroid/graphics/RenderEffect;->createBlurEffect(FFLandroid/graphics/Shader$TileMode;)Landroid/graphics/RenderEffect;
    move-result-object v0
    invoke-virtual {p0, v0}, Landroid/view/View;->setRenderEffect(Landroid/graphics/RenderEffect;)V
    :try_end_0
    .catchall {:try_start_0 .. :try_end_0} :catch_0

    :done
    return-void

    :catch_0
    move-exception v0
    const-string v1, "aetherOS"
    const-string v2, "glass artwork"
    invoke-static {v1, v2, v0}, Landroid/util/Log;->w(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Throwable;)I
    return-void
.end method
