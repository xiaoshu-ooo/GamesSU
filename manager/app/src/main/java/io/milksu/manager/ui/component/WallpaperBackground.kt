package io.milksu.manager.ui.component

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.milksu.manager.data.system.WallpaperManager

/** Global wallpaper layer, refreshed immediately after a wallpaper is changed. */
@Composable
fun WallpaperBackground(
    type: WallpaperManager.Type = WallpaperManager.Type.CUSTOM,
    dim: Float = 0.12f,
) {
    val revision by WallpaperManager.revision.collectAsState()
    var bitmap by remember(type) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(type, revision) {
        bitmap = runCatching { WallpaperManager.bitmap(type) }.getOrNull()
    }
    val image = bitmap
    Box(Modifier.fillMaxSize()) {
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(Modifier.fillMaxSize().background(Color(0xFF1A1C22)))
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)))
    }
}
