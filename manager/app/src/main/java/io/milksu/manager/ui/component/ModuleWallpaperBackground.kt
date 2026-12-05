package io.milksu.manager.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.milksu.manager.data.system.WallpaperManager
import io.milksu.manager.ui.theme.isInDarkTheme

/** Draws the global module wallpaper, or a module-specific override, behind a module card. */
@Composable
fun ModuleWallpaperBackground(
    moduleId: String? = null,
    modifier: Modifier = Modifier,
    type: WallpaperManager.Type = WallpaperManager.Type.MODULE,
    blur: Boolean = true,
) {
    val revision by WallpaperManager.revision.collectAsState()
    val dark = isInDarkTheme()
    var bitmap by remember(moduleId, type) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(moduleId, type, revision) {
        bitmap = runCatching {
            WallpaperManager.bitmap(type, moduleId)
        }.getOrNull()
    }
    Box(modifier.clip(RoundedCornerShape(16.dp))) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                modifier = if (blur) Modifier.matchParentSize().blur(radius = 16.dp) else Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .background((if (dark) Color.Black else Color.White).copy(alpha = 0.24f)),
        )
    }
}
