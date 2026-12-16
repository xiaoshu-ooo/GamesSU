package com.sukisu.nova.ui.screen.modulebackground

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import com.sukisu.nova.R
import com.sukisu.nova.data.model.Module
import com.sukisu.nova.data.repository.ModuleRepositoryImpl
import com.sukisu.nova.ui.LocalUiMode
import com.sukisu.nova.ui.UiMode
import com.sukisu.nova.ui.navigation3.LocalNavigator
import com.sukisu.nova.ui.screen.module.ModuleBannerEditor
import com.sukisu.nova.ui.theme.Shapes
import com.sukisu.nova.ui.theme.ThemeController
import com.sukisu.nova.ui.theme.Typography
import com.sukisu.nova.ui.theme.animateAsState
import com.sukisu.nova.ui.theme.rememberKernelSUColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ModuleBackgroundScreen() {
    val navigator = LocalNavigator.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember { ModuleRepositoryImpl() }
    var modules by remember { mutableStateOf<List<Module>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refresh by remember { mutableIntStateOf(0) }
    var pendingModule by remember { mutableStateOf<Module?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val module = pendingModule
        pendingModule = null
        if (uri != null && module != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    ModuleBannerEditor.import(context, module, uri)
                }
                result.onSuccess {
                    Toast.makeText(context, "已设置背景", Toast.LENGTH_SHORT).show()
                    refresh++
                }.onFailure {
                    Toast.makeText(context, "设置失败: ${it.message ?: "未知错误"}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(refresh) {
        loading = true
        modules = withContext(Dispatchers.IO) {
            repo.getModules().getOrDefault(emptyList())
        }
        loading = false
    }

    val content: @Composable () -> Unit = {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = dropUnlessResumed { navigator.pop() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                    Text(
                        text = stringResource(R.string.module_background_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                if (loading) {
                    Text(
                        text = stringResource(R.string.module_background_loading),
                        modifier = Modifier.padding(16.dp),
                    )
                } else if (modules.isEmpty()) {
                    Text(
                        text = stringResource(R.string.module_background_empty),
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(modules, key = { it.id }) { module ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Text(module.name.ifBlank { module.id }, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = if (ModuleBannerEditor.isCustomBanner(module)) {
                                            stringResource(R.string.module_background_custom)
                                        } else if (!module.bannerPath.isNullOrBlank()) {
                                            stringResource(R.string.module_background_builtin)
                                        } else {
                                            stringResource(R.string.module_background_default)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                    Row(
                                        modifier = Modifier.padding(top = 10.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(onClick = {
                                            pendingModule = module
                                            picker.launch(arrayOf("image/*"))
                                        }) {
                                            Text(stringResource(R.string.module_background_pick))
                                        }
                                        if (ModuleBannerEditor.isCustomBanner(module)) {
                                            OutlinedButton(onClick = {
                                                scope.launch {
                                                    val result = withContext(Dispatchers.IO) {
                                                        ModuleBannerEditor.remove(module)
                                                    }
                                                    result.onSuccess {
                                                        Toast.makeText(context, "已恢复默认背景", Toast.LENGTH_SHORT).show()
                                                        refresh++
                                                    }.onFailure {
                                                        Toast.makeText(context, "恢复失败: ${it.message ?: "未知错误"}", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            }) {
                                                Text(stringResource(R.string.module_background_reset))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    when (LocalUiMode.current) {
        UiMode.Material -> content()
        UiMode.Miuix -> MiuixSkinMaterialTheme(content)
    }
}

@Composable
private fun MiuixSkinMaterialTheme(content: @Composable () -> Unit) {
    val appSettings = remember { ThemeController.getAppSettings() }
    val colorMode = appSettings.colorMode
    val darkTheme = colorMode.isDark || (colorMode.isSystem && isSystemInDarkTheme())
    val seedColor = when {
        appSettings.keyColor != 0 -> Color(appSettings.keyColor)
        colorMode.isMonet -> Color.Unspecified
        else -> Color(0xFF3482FF)
    }
    val colorScheme = rememberKernelSUColorScheme(
        seedColor = seedColor,
        isDark = darkTheme,
        isAmoled = colorMode.isAmoled,
        paletteStyle = appSettings.paletteStyle,
        colorSpec = appSettings.colorSpec,
    )
    MaterialExpressiveTheme(
        colorScheme = colorScheme.animateAsState(),
        motionScheme = MotionScheme.expressive(),
        shapes = Shapes,
        typography = Typography,
        content = content,
    )
}
