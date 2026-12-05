package io.milksu.manager.ui.screen.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import io.milksu.manager.R
import io.milksu.manager.ksuApp
import io.milksu.manager.data.disguise.DisguiseManager
import io.milksu.manager.data.system.WallpaperManager
import io.milksu.manager.ui.LocalUiMode
import io.milksu.manager.ui.UiMode
import io.milksu.manager.ui.component.dialog.ManagerHideDialog
import io.milksu.manager.ui.component.dialog.rememberConfirmDialog
import io.milksu.manager.ui.navigation3.Navigator
import io.milksu.manager.ui.navigation3.Route
import io.milksu.manager.ui.util.ManagerHiding
import io.milksu.manager.ui.viewmodel.KpmViewModel
import io.milksu.manager.ui.viewmodel.ModuleViewModel
import io.milksu.manager.ui.viewmodel.SettingsViewModel
import io.milksu.manager.ui.webui.manager.ManagerWebUIActivity
import android.content.Intent

@Composable
fun SettingPager(
    navigator: Navigator,
    bottomInnerPadding: Dp,
    isCurrentPage: Boolean = true,
) {
    val viewModel = viewModel<SettingsViewModel>()
    val settingsState by viewModel.uiState.collectAsStateWithLifecycle()
    val managerHideState by ManagerHiding.state.collectAsStateWithLifecycle()
    val disguiseState by DisguiseManager.state.collectAsStateWithLifecycle()
    val uiState = settingsState.copy(
        managerHideSupported = managerHideState.supported,
        isManagerHidden = managerHideState.hidden,
        managerHideBusy = managerHideState.busy,
        managerHideError = managerHideState.error,
        disguiseEnabled = disguiseState.enabled,
        disguiseTargetPackage = disguiseState.targetPackage,
        disguisePassword = disguiseState.password,
    )
    val systemViewModel = viewModel<KpmViewModel>(viewModelStoreOwner = ksuApp)
    val systemState by systemViewModel.uiState.collectAsStateWithLifecycle()
    val moduleWallpaperViewModel = viewModel<ModuleViewModel>()
    val moduleWallpaperState by moduleWallpaperViewModel.uiState.collectAsStateWithLifecycle()
    var showModuleWallpaperPicker by rememberSaveable { mutableStateOf(false) }
    var moduleWallpaperPickerMode by rememberSaveable { mutableStateOf("PICK") }
    val moduleWallpaperChoices = remember(moduleWallpaperState.moduleList, moduleWallpaperState.modules) {
        (moduleWallpaperState.moduleList.ifEmpty { moduleWallpaperState.modules })
            .filterNot { it.remove }
            .distinctBy { it.id }
    }
    val latestIsCurrentPage by rememberUpdatedState(isCurrentPage)
    val initialResumeHandled = rememberSaveable { mutableStateOf(false) }
    var showManagerHideDialog by rememberSaveable { mutableStateOf(false) }

    val scope = rememberCoroutineScope()
    var wallpaperTarget by rememberSaveable { mutableStateOf<String?>(null) }
    val wallpaperLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val target = wallpaperTarget ?: return@rememberLauncherForActivityResult
        wallpaperTarget = null
        if (uri != null) {
            scope.launch {
                when {
                    target == "MODULE_ALL" -> WallpaperManager.setAllModules(uri)
                    target.startsWith("MODULE|") -> WallpaperManager.set(
                        WallpaperManager.Type.MODULE,
                        uri,
                        moduleId = target.substringAfter('|'),
                    )
                    else -> runCatching { WallpaperManager.Type.valueOf(target) }
                        .onSuccess { WallpaperManager.set(it, uri) }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        moduleWallpaperViewModel.initializePreferences()
        if (!moduleWallpaperState.hasLoaded && !moduleWallpaperState.isRefreshing) {
            moduleWallpaperViewModel.fetchModuleList()
        }
    }

    fun openManagerWebUi(page: String? = null) {
        val intent = Intent(ksuApp, ManagerWebUIActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (page != null) intent.putExtra("page", page)
        ksuApp.startActivity(intent)
    }
    val hideAppDialog = rememberConfirmDialog(onConfirm = { openManagerWebUi() })

    LaunchedEffect(isCurrentPage) {
        if (isCurrentPage) {
            viewModel.refresh()
            ManagerHiding.refresh()
            systemViewModel.refresh(includeSusfs = true, verifyIntegration = true)
        }
    }

    LifecycleResumeEffect(Unit) {
        if (initialResumeHandled.value && latestIsCurrentPage) {
            viewModel.refresh()
            ManagerHiding.refresh()
            systemViewModel.refresh(includeSusfs = true, verifyIntegration = true)
        }
        initialResumeHandled.value = true
        onPauseOrDispose { }
    }

    var pendingIntegration by rememberSaveable { mutableStateOf(false) }
    val latestSystemState by rememberUpdatedState(systemState)
    val integrationDialog = rememberConfirmDialog(onConfirm = {
        if (latestSystemState.canSetIntegration(pendingIntegration)) {
            systemViewModel.integrate(pendingIntegration)
        }
    })
    val integrationTitle = stringResource(R.string.kpm_integration)
    val hideAppOpenTitle = stringResource(R.string.settings_hide_app_open_config)
    val hideAppOpenMsg = stringResource(R.string.settings_hide_app_open_config_msg)

    ManagerHideDialog(
        show = showManagerHideDialog,
        onDismiss = { showManagerHideDialog = false },
        onConfirm = { displayName, iconUri ->
            showManagerHideDialog = false
            if (ManagerHiding.checkSupport()) {
                ManagerHiding.setHidden(true, displayName = displayName, iconUri = iconUri)
            }
        },
    )

    val actions = SettingsScreenActions(
        onSetCheckUpdate = viewModel::setCheckUpdate,
        onSetCheckModuleUpdate = viewModel::setCheckModuleUpdate,
        onOpenTheme = { navigator.push(Route.ColorPalette) },
        onSetUiModeIndex = { index ->
            viewModel.setUiMode(if (index == 0) UiMode.Miuix.value else UiMode.Material.value)
        },
        onOpenProfileTemplate = { navigator.push(Route.AppProfileTemplate) },
        onSetSuCompatMode = viewModel::setSuCompatMode,
        onSetKernelUmountEnabled = viewModel::setKernelUmountEnabled,
        onSetSelinuxHideEnabled = viewModel::setSelinuxHideEnabled,
        onSetAvcSpoofEnabled = viewModel::setAvcSpoofEnabled,
        onSetManagerHidden = { enabled ->
            if (enabled) {
                if (!managerHideState.busy && ManagerHiding.checkSupport()) {
                    showManagerHideDialog = true
                }
            } else {
                ManagerHiding.setHidden(false)
            }
        },
        onSetSulogEnabled = viewModel::setSulogEnabled,
        onSetAdbRootEnabled = viewModel::setAdbRootEnabled,
        onSetShellSuAdbOnlyEnabled = viewModel::setShellSuAdbOnlyEnabled,
        onSetDefaultUmountModules = viewModel::setDefaultUmountModules,
        onSetEnableWebDebugging = viewModel::setEnableWebDebugging,
        onSetAutoJailbreak = viewModel::setAutoJailbreak,
        onSetUseSoftReboot = viewModel::setUseSoftReboot,
        onOpenAbout = { navigator.push(Route.About) },
        onSetKpmIntegration = { enabled ->
            if (systemState.canSetIntegration(enabled)) {
                pendingIntegration = enabled
                integrationDialog.showConfirm(title = integrationTitle)
            }
        },
        onUpgradeKpmIntegration = {
            if (latestSystemState.canUpgradeIntegration) {
                systemViewModel.upgradeIntegration()
            }
        },
        onSetSusfsAutoload = { enabled ->
            if (systemState.canChangeSusfsIntegration) {
                systemViewModel.susfsAction(if (enabled) "enable" else "disable")
            }
        },
        onOpenFileManager = { openManagerWebUi("file") },
        onSetHideAppEnabled = { enabled ->
            viewModel.setHideAppEnabled(enabled)
            if (enabled) {
                hideAppDialog.showConfirm(
                    title = hideAppOpenTitle,
                    content = hideAppOpenMsg,
                )
            }
        },
        onOpenHideAppConfig = { openManagerWebUi("hide") },
        onSetDisguiseEnabled = { enabled ->
            if (enabled) DisguiseManager.enable(null) else DisguiseManager.disable()
        },
        onOpenDisguiseWebUi = { openManagerWebUi("disguise") },
        onOpenShExec = { openManagerWebUi("sh") },
        onOpenGuard = { openManagerWebUi("guard") },
        onOpenTerm = { openManagerWebUi("term") },
        onPickWallpaper = { type ->
            if (type == "MODULE_SINGLE") {
                moduleWallpaperPickerMode = "PICK"
                showModuleWallpaperPicker = true
            } else {
                wallpaperTarget = if (type == "MODULE") "MODULE_ALL" else type
                wallpaperLauncher.launch("image/*")
            }
        },
        onResetWallpaper = { type ->
            when {
                type == "MODULE_SINGLE" -> {
                    moduleWallpaperPickerMode = "RESET"
                    showModuleWallpaperPicker = true
                }
                type == "MODULE_ALL" -> {
                    scope.launch { WallpaperManager.resetAllModules() }
                }
                type.startsWith("MODULE|") -> {
                    scope.launch {
                        WallpaperManager.reset(
                            WallpaperManager.Type.MODULE,
                            moduleId = type.substringAfter('|'),
                        )
                    }
                }
                else -> {
                    scope.launch {
                        runCatching { WallpaperManager.Type.valueOf(type) }
                            .onSuccess { WallpaperManager.reset(it) }
                    }
                }
            }
        },
    )

    if (showModuleWallpaperPicker) {
        AlertDialog(
            onDismissRequest = { showModuleWallpaperPicker = false },
            title = { Text(stringResource(R.string.settings_wallpaper_module_single)) },
            text = {
                if (moduleWallpaperChoices.isEmpty()) {
                    Text(stringResource(R.string.settings_wallpaper_module_empty))
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                        items(moduleWallpaperChoices, key = { it.id }) { module ->
                            Text(
                                text = module.name,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showModuleWallpaperPicker = false
                                        if (moduleWallpaperPickerMode == "RESET") {
                                            scope.launch {
                                                WallpaperManager.reset(
                                                    WallpaperManager.Type.MODULE,
                                                    moduleId = module.id,
                                                )
                                            }
                                        } else {
                                            wallpaperTarget = "MODULE|${module.id}"
                                            wallpaperLauncher.launch("image/*")
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 14.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showModuleWallpaperPicker = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }

    when (LocalUiMode.current) {
        UiMode.Miuix -> SettingPagerMiuix(uiState, actions, bottomInnerPadding, systemState)
        UiMode.Material -> SettingPagerMaterial(uiState, actions, bottomInnerPadding, systemState)
    }
}
