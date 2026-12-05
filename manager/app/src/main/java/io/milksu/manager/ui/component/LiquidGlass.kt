package io.milksu.manager.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.milksu.manager.ui.component.liquid.lens
import io.milksu.manager.ui.component.liquid.vibrancy
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.blur
import top.yukonga.miuix.kmp.blur.drawBackdrop

/**
 * The live wallpaper layer captured as a backdrop. Cards apply [liquidGlass] to blur/refract the
 * wallpaper behind them, so the wallpaper itself stays sharp while the cards look like glass.
 */
val LocalWallpaperBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** 整屏合成层（壁纸 + 内容），供底栏等「看背后全部内容」的玻璃采样。 */
val LocalScreenBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/**
 * Liquid-glass surface: samples the wallpaper behind this node, applies vibrancy + blur, then draws
 * the node's own content on top. No-op when no wallpaper backdrop is available.
 */
@Composable
fun Modifier.liquidGlass(
    shape: Shape = RectangleShape,
    blurRadius: Dp = 2.5.dp,
    refraction: Dp = 24.dp,
): Modifier {
    val backdrop = LocalWallpaperBackdrop.current ?: return this
    return this.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            blur(blurRadius.toPx(), blurRadius.toPx())
            lens(refraction.toPx(), refraction.toPx())
        },
        highlight = { null },
        layerBlock = {},
        onDrawSurface = { drawRect(Color.Transparent) },
    )
}
