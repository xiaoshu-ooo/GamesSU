package com.sukisu.nova.ui.screen.settings

import android.content.Intent

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sukisu.nova.data.disguise.DisguiseManager
import com.sukisu.nova.data.system.HideAppModule
import com.sukisu.nova.ui.LocalUiMode
import com.sukisu.nova.ui.webui.manager.ManagerWebUIActivity
import bin.mt2.plus.activity.MainActivity as Mt2FileManagerActivity
import com.sukisu.nova.ui.UiMode
import com.sukisu.nova.ui.navigation3.Navigator
import com.sukisu.nova.ui.navigation3.Route
import com.sukisu.nova.ui.viewmodel.MainActivityViewModel
import com.sukisu.nova.ui.viewmodel.MainPagerConfig
import com.sukisu.nova.ui.viewmodel.SettingsViewModel

@Composable
fun SettingPager(
    navigator: Navigator,
    bottomInnerPadding: Dp,
    isCurrentPage: Boolean = true,
) {
    val context = LocalContext.current
    val viewModel = viewModel<SettingsViewModel>()
    val activityOwner = LocalActivity.current as? ViewModelStoreOwner
    val mainViewModel: MainActivityViewModel = if (activityOwner != null) {
        viewModel(viewModelStoreOwner = activityOwner)
    } else {
        viewModel()
    }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val pageRequest by mainViewModel.pageRequest.collectAsStateWithLifecycle()
    val disguiseState by DisguiseManager.state.collectAsStateWithLifecycle()
    var hideAppEnabled by remember { androidx.compose.runtime.mutableStateOf(HideAppModule.isEnabled()) }
    val sectionRequest = pageRequest?.takeIf {
        it.page == MainPagerConfig.LAST_PAGE_INDEX && isCurrentPage
    }
    val latestIsCurrentPage by rememberUpdatedState(isCurrentPage)
    val initialResumeHandled = rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(isCurrentPage) {
        if (isCurrentPage) {
            viewModel.refresh()
        }
    }

    LifecycleResumeEffect(Unit) {
        if (initialResumeHandled.value && latestIsCurrentPage) {
            viewModel.refresh()
        }
        initialResumeHandled.value = true
        onPauseOrDispose { }
    }


    fun openManagerWebUi(page: String? = null) {
        val intent = Intent(context, ManagerWebUIActivity::class.java)
        if (page != null) intent.putExtra("page", page)
        context.startActivity(intent)
    }

    val actions = SettingsScreenActions(
        onSetCheckUpdate = viewModel::setCheckUpdate,
        onSetCheckCiUpdate = viewModel::setCheckCiUpdate,
        onSetCheckModuleUpdate = viewModel::setCheckModuleUpdate,
        onSetAutoDeleteModuleZip = viewModel::setAutoDeleteModuleZip,
        onSetAutoDeleteUpdateApk = viewModel::setAutoDeleteUpdateApk,
        onOpenTheme = { navigator.push(Route.ColorPalette()) },
        onOpenThemeStore = { navigator.push(Route.ThemeStore()) },
        onSetUiModeIndex = { index ->
            viewModel.setUiMode(if (index == 0) UiMode.Miuix.value else UiMode.Material.value)
        },
        onOpenProfileTemplate = { navigator.push(Route.AppProfileTemplate) },
        onSetLanguage = { tag -> viewModel.setLanguage(context, tag) },
        onSetSuCompatMode = viewModel::setSuCompatMode,
        onSetKernelUmountEnabled = viewModel::setKernelUmountEnabled,
        onSetSelinuxHideEnabled = viewModel::setSelinuxHideEnabled,
        onSetAvcSpoofEnabled = viewModel::setAvcSpoofEnabled,
        onSetMountHideEnabled = viewModel::setMountHideEnabled,
        onSetSulogEnabled = viewModel::setSulogEnabled,
        onSetAdbRootEnabled = viewModel::setAdbRootEnabled,
        onSetShellSuAdbOnlyEnabled = viewModel::setShellSuAdbOnlyEnabled,
        onSetDefaultUmountModules = viewModel::setDefaultUmountModules,
        onSetEnableWebDebugging = viewModel::setEnableWebDebugging,
        onSetAutoJailbreak = viewModel::setAutoJailbreak,
        onSetBuiltinZygisk = viewModel::setBuiltinZygisk,
        onDismissBuiltinZygiskFailure = viewModel::dismissBuiltinZygiskFailure,
        onSetUseSoftReboot = viewModel::setUseSoftReboot,
        onOpenAbout = { navigator.push(Route.About) },
        onOpenTools = { navigator.push(Route.Tool) },
        onOpenSusfsConfig = { navigator.push(Route.SuSFS()) },
        onOpenExtensions = { navigator.push(Route.Extensions) },
        onOpenBuiltinZygisk = { navigator.push(Route.BuiltinZygisk) },
        onOpenFileManager = { context.startActivity(Intent(context, Mt2FileManagerActivity::class.java)) },
        onOpenShExec = { openManagerWebUi("sh") },
        onOpenGuard = { openManagerWebUi("guard") },
        onOpenTerm = { openManagerWebUi("term") },
        onSetDisguiseEnabled = { enabled -> if (enabled) DisguiseManager.enable(null) else DisguiseManager.disable() },
        onOpenDisguiseWebUi = { openManagerWebUi("disguise") },
        onOpenManagerWebUi = { openManagerWebUi("disguise") },
        onSetHideAppEnabled = { enabled ->
            hideAppEnabled = HideAppModule.setEnabled(enabled)
            if (enabled && hideAppEnabled) openManagerWebUi("hide")
        },
        onOpenHideAppConfig = { openManagerWebUi("hide") },
        onOpenModuleBackground = { navigator.push(Route.ModuleBackground) },
    )
    val effectiveUiState = uiState.copy(
        disguiseEnabled = disguiseState.enabled,
        hideAppEnabled = hideAppEnabled,
    )

    when (LocalUiMode.current) {
        UiMode.Miuix -> SettingPagerMiuix(
            uiState = effectiveUiState,
            actions = actions,
            bottomInnerPadding = bottomInnerPadding,
            sectionRequest = sectionRequest,
            onSectionConsumed = { token -> mainViewModel.consumePageRequest(token) },
        )
        UiMode.Material -> SettingPagerMaterial(
            uiState = effectiveUiState,
            actions = actions,
            bottomInnerPadding = bottomInnerPadding,
            sectionRequest = sectionRequest,
            onSectionConsumed = { token -> mainViewModel.consumePageRequest(token) },
        )
    }
}
