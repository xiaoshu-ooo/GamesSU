package com.sukisu.nova.ui.component.splash

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.sukisu.nova.R
import com.sukisu.nova.ui.LocalUiMode
import com.sukisu.nova.ui.UiMode
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.time.Duration.Companion.milliseconds

private const val ICON_SIZE_PX = 256

/**
 * Static launch screen — intentionally no scale/fade/exit animation.
 * The same layout is kept as the old splash, but the icon is the GamesSU app icon.
 */
@Composable
fun SplashScreen(
    isReady: Boolean,
    minDurationMs: Long = 850L,
    onDismissed: () -> Unit = {},
) {
    var splashDismissed by remember { mutableStateOf(false) }
    val currentOnDismissed by rememberUpdatedState(onDismissed)

    val miuix = LocalUiMode.current == UiMode.Miuix
    val bgColor = if (miuix) MiuixTheme.colorScheme.background else MaterialTheme.colorScheme.background
    val fgColor = if (miuix) MiuixTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onBackground
    val surfaceColor = if (miuix) MiuixTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer
    val isDark = bgColor.luminance() < 0.5f

    val context = LocalContext.current
    val appIconBitmap = remember(context, isDark) {
        loadAppIcon(context.withNightMode(isDark))
    }

    LaunchedEffect(isReady) {
        if (isReady) {
            delay(minDurationMs.milliseconds)
            if (!splashDismissed) {
                splashDismissed = true
                currentOnDismissed()
            }
        }
    }

    if (splashDismissed) return

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .shadow(12.dp, shape = RoundedCornerShape(24.dp), clip = false)
                        .clip(RoundedCornerShape(24.dp))
                        .background(surfaceColor),
                    contentAlignment = Alignment.Center,
                ) {
                    appIconBitmap?.let { bitmap ->
                        Image(
                            bitmap = bitmap,
                            contentDescription = stringResource(id = R.string.app_name),
                            modifier = Modifier
                                .size(76.dp)
                                .clip(RoundedCornerShape(20.dp)),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = stringResource(id = R.string.app_name),
                        color = fgColor,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Kernel-based Root Solution",
                        color = fgColor.copy(alpha = 0.55f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }

            Text(
                text = "What you like, you permit; what you permit, you govern.",
                color = fgColor.copy(alpha = 0.35f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private fun Context.withNightMode(isDark: Boolean): Context {
    val config = Configuration(resources.configuration)
    val nightFlag = if (isDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightFlag
    return createConfigurationContext(config)
}

private fun loadAppIcon(themedContext: Context): ImageBitmap? =
    listOf(R.drawable.ic_gamessu).firstNotNullOfOrNull { resId ->
        runCatching {
            ContextCompat.getDrawable(themedContext, resId)
                ?.toBitmap(width = ICON_SIZE_PX, height = ICON_SIZE_PX)
                ?.asImageBitmap()
        }.getOrNull()
    }
