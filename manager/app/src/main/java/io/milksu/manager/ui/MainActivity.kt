package io.milksu.manager.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults.flingBehavior
import androidx.compose.foundation.pager.PagerDefaults.pageNestedScrollConnection
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.focusGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import io.milksu.manager.Natives
import io.milksu.manager.ksuApp
import io.milksu.manager.data.model.MainTab
import io.milksu.manager.ui.screen.kpm.KpmPager
import io.milksu.manager.ui.screen.kpm.RootUnavailableContent
import io.milksu.manager.ui.component.bottombar.BottomBar
import io.milksu.manager.ui.component.bottombar.MainPagerState
import io.milksu.manager.ui.component.bottombar.NavigationBadgeState
import io.milksu.manager.ui.component.bottombar.SideRail
import io.milksu.manager.ui.component.bottombar.rememberMainPagerState
import io.milksu.manager.ui.component.bottombar.useNavigationRail
import io.milksu.manager.ui.navigation3.IntentDispatcher
import io.milksu.manager.ui.navigation3.LocalNavigator
import io.milksu.manager.ui.navigation3.Navigator
import io.milksu.manager.ui.navigation3.Route
import io.milksu.manager.ui.navigation3.rememberNavigator
import io.milksu.manager.ui.screen.about.AboutScreen
import io.milksu.manager.ui.screen.appprofile.AppProfileScreen
import io.milksu.manager.ui.screen.colorpalette.ColorPaletteScreen
import io.milksu.manager.ui.screen.executemoduleaction.ExecuteModuleActionScreen
import io.milksu.manager.ui.screen.filemanager.FileManagerScreen
import io.milksu.manager.ui.screen.flash.FlashScreen
import io.milksu.manager.ui.screen.home.HomePager
import io.milksu.manager.ui.screen.install.InstallScreen
import io.milksu.manager.ui.screen.module.ModulePager
import io.milksu.manager.ui.screen.modulerepo.ModuleRepoDetailScreen
import io.milksu.manager.ui.screen.modulerepo.ModuleRepoScreen
import io.milksu.manager.ui.screen.scriptrun.ScriptRunScreen
import io.milksu.manager.ui.screen.settings.SettingPager
import io.milksu.manager.ui.screen.sulog.SulogScreen
import io.milksu.manager.ui.screen.superuser.SuperUserPager
import io.milksu.manager.ui.screen.template.AppProfileTemplateScreen
import io.milksu.manager.ui.screen.templateeditor.TemplateEditorScreen
import io.milksu.manager.ui.theme.KernelSUTheme
import io.milksu.manager.ui.theme.LocalColorMode
import io.milksu.manager.ui.theme.LocalEnableBlur
import io.milksu.manager.ui.theme.LocalEnableFloatingBottomBar
import io.milksu.manager.ui.theme.LocalEnableFloatingBottomBarBlur
import io.milksu.manager.ui.theme.LocalEnableNavigationBadge
import io.milksu.manager.ui.theme.LocalModuleDescriptionMaxLines
import io.milksu.manager.ui.util.getSuperuserCount
import io.milksu.manager.ui.util.ManagerHiding
import io.milksu.manager.ui.util.install
import io.milksu.manager.ui.util.rememberBlurBackdrop
import io.milksu.manager.ui.util.rememberContentReady
import io.milksu.manager.ui.component.LocalWallpaperBackdrop
import io.milksu.manager.ui.component.LocalScreenBackdrop
import io.milksu.manager.ui.component.WallpaperBackground
import io.milksu.manager.data.system.WallpaperManager
import io.milksu.manager.ui.viewmodel.MainActivityViewModel
import io.milksu.manager.ui.viewmodel.KpmViewModel
import io.milksu.manager.ui.viewmodel.ModuleViewModel
import io.milksu.manager.ui.viewmodel.SuperUserViewModel
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PagerGestureNestedScrollConnection
import top.yukonga.miuix.kmp.utils.PagerInterceptionMode
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import top.yukonga.miuix.kmp.utils.pagerGestureOverride

class MainActivity : ComponentActivity() {

    private val intentChannel = Channel<Intent>(capacity = Channel.BUFFERED)
    private var contentReady = false
    private var splashStartedAt = 0L
    private val splashAnimationDurationMs = 500L


    @SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashStartedAt = SystemClock.uptimeMillis()
        super.onCreate(savedInstanceState)
        io.milksu.manager.ui.util.FormatGuard.init(this)
        runCatching { io.milksu.manager.ui.util.GuardModule.applyOnStart() }
        splashScreen.setKeepOnScreenCondition {
            !contentReady || SystemClock.uptimeMillis() - splashStartedAt < splashAnimationDurationMs
        }

        val isManager = Natives.isManager
        if (isManager && Natives.kernelUAPIVersion == Natives.managerUAPIVersion) install()

        if (savedInstanceState == null) intent?.let { intentChannel.trySend(it) }

        setContent {
            val viewModel = viewModel<MainActivityViewModel>()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val selectedMainPage by viewModel.selectedMainPage.collectAsStateWithLifecycle()
            val appSettings = uiState.appSettings
            val uiMode = uiState.uiMode
            val darkMode = appSettings.colorMode.isDark || (appSettings.colorMode.isSystem && isSystemInDarkTheme())

            DisposableEffect(darkMode) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    ) { darkMode },
                    navigationBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    ) { darkMode },
                )
                window.isNavigationBarContrastEnforced = false
                onDispose { }
            }

            val navigator = rememberNavigator(Route.Main)
            val systemDensity = LocalDensity.current
            val density = remember(systemDensity, uiState.pageScale) {
                Density(systemDensity.density * uiState.pageScale, systemDensity.fontScale)
            }

            CompositionLocalProvider(
                LocalNavigator provides navigator,
                LocalDensity provides density,
                LocalColorMode provides appSettings.colorMode.value,
                LocalEnableBlur provides uiState.enableBlur,
                LocalEnableFloatingBottomBar provides uiState.enableFloatingBottomBar,
                LocalEnableFloatingBottomBarBlur provides uiState.enableFloatingBottomBarBlur,
                LocalEnableNavigationBadge provides uiState.enableNavigationBadge,
                LocalModuleDescriptionMaxLines provides uiState.moduleDescriptionMaxLines,
                LocalUiMode provides uiMode,
            ) {
                KernelSUTheme(appSettings = appSettings, uiMode = uiMode) {
                    IntentDispatcher(intentChannel = intentChannel)
                    val swipeDismiss = if (uiState.enableSwipeDismiss) {
                        if (LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl) {
                            NavSwipeDirection.RightToLeft
                        } else {
                            NavSwipeDirection.LeftToRight
                        }
                    } else {
                        NavSwipeDirection.None
                    }
                    val flashRoute = navigator.current() as? Route.Flash
                    var flashBackEnabled by remember(flashRoute) { mutableStateOf(false) }
                    val scriptRunRoute = navigator.current() as? Route.ScriptRun
                    var scriptRunBackEnabled by remember(scriptRunRoute) { mutableStateOf(true) }
                    // Read here, not inside the NavDisplay builder: NavDisplay only rebuilds its entries
                    // (and their swipeDismiss) when the builder lambda changes, so it must capture the value.
                    val scriptRunSwipeDismiss = if (scriptRunBackEnabled) swipeDismiss else NavSwipeDirection.None
                    val mainScreenEntry = @Composable {
                        MainScreen(
                            initialPage = selectedMainPage,
                            pagerInterceptionMode = uiState.pagerInterceptionMode,
                            onPageChanged = viewModel::setSelectedMainPage,
                            onContentReady = {
                                if (!contentReady) {
                                    contentReady = true
                                    window.decorView.doOnPreDraw {
                                        window.decorView.post { ManagerHiding.onMainReady() }
                                    }
                                }
                            },
                        )
                    }

                    val navDisplay = @Composable {
                        NavDisplay(
                            backStack = navigator.backStack,
                            effects = NavDisplayEffects(cornerClipRadius = rememberNavSystemCornerRadius()),
                            onBack = {
                                when (val top = navigator.current()) {
                                    is Route.TemplateEditor -> {
                                        if (!top.readOnly) {
                                            navigator.setResult("template_edit", true)
                                        } else {
                                            navigator.pop()
                                        }
                                    }

                                    else -> navigator.pop()
                                }
                            }) {
                            entry<Route.Main>(swipeDismiss = swipeDismiss) { mainScreenEntry() }
                            entry<Route.About>(swipeDismiss = swipeDismiss) { AboutScreen() }
                            entry<Route.Sulog>(swipeDismiss = swipeDismiss) { SulogScreen() }
                            entry<Route.ColorPalette>(swipeDismiss = swipeDismiss) { ColorPaletteScreen() }
                            entry<Route.AppProfileTemplate>(swipeDismiss = swipeDismiss) { AppProfileTemplateScreen() }
                            entry<Route.TemplateEditor>(swipeDismiss = swipeDismiss) { key -> TemplateEditorScreen(key.template, key.readOnly) }
                            entry<Route.AppProfile>(swipeDismiss = swipeDismiss) { key -> AppProfileScreen(key.uid) }
                            entry<Route.ModuleRepo>(swipeDismiss = swipeDismiss) { ModuleRepoScreen() }
                            entry<Route.ModuleRepoDetail>(swipeDismiss = swipeDismiss) { key -> ModuleRepoDetailScreen(key.module) }
                            entry<Route.Install>(swipeDismiss = swipeDismiss) { InstallScreen() }
                            entry<Route.Flash>(swipeDismiss = if (flashBackEnabled) swipeDismiss else NavSwipeDirection.None) { key ->
                                FlashScreen(
                                    key.flashIt,
                                    onBackEnabledChange = { enabled ->
                                        if (navigator.current() == key) flashBackEnabled = enabled
                                    },
                                )
                            }
                            entry<Route.ExecuteModuleAction>(swipeDismiss = swipeDismiss) { key ->
                                ExecuteModuleActionScreen(
                                    key.moduleId,
                                    key.fromShortcut
                                )
                            }
                            entry<Route.FileManager>(swipeDismiss = swipeDismiss) {
                                FileManagerScreen(onBack = { navigator.pop() })
                            }
                            entry<Route.ScriptRun>(swipeDismiss = scriptRunSwipeDismiss) { key ->
                                ScriptRunScreen(
                                    key.arg,
                                    onBackEnabledChange = { enabled ->
                                        if (navigator.current() == key) scriptRunBackEnabled = enabled
                                    },
                                )
                            }
                            entry<Route.Home>(swipeDismiss = swipeDismiss) { mainScreenEntry() }
                            entry<Route.SuperUser>(swipeDismiss = swipeDismiss) { mainScreenEntry() }
                            entry<Route.Module>(swipeDismiss = swipeDismiss) { mainScreenEntry() }
                            entry<Route.Settings>(swipeDismiss = swipeDismiss) { mainScreenEntry() }
                        }
                    }

                    val currentRoute = navigator.current()
                    SideEffect {
                        when (currentRoute) {
                            Route.Main, Route.Home, Route.SuperUser, Route.Module, Route.Settings -> Unit
                            else -> contentReady = true
                        }
                    }
                    val wpBackdrop = rememberLayerBackdrop { drawContent() }
                    val screenBackdrop = rememberLayerBackdrop { drawContent() }
                    CompositionLocalProvider(
                        LocalWallpaperBackdrop provides wpBackdrop,
                        LocalScreenBackdrop provides screenBackdrop,
                    ) {
                    when (uiMode) {
                        UiMode.Material -> Box(Modifier.fillMaxSize().layerBackdrop(screenBackdrop)) {
                            Box(Modifier.fillMaxSize().layerBackdrop(wpBackdrop)) {
                                WallpaperBackground(
                                    type = when (selectedMainPage) {
                                        MainTab.HOME.ordinal -> WallpaperManager.Type.CUSTOM
                                        MainTab.MODULE.ordinal -> WallpaperManager.Type.CUSTOM
                                        else -> WallpaperManager.Type.CUSTOM
                                    }
                                )
                            }
                            androidx.compose.material3.Scaffold(
                                containerColor = Color.Transparent
                            ) { navDisplay() }
                        }

                        UiMode.Miuix -> Box(Modifier.fillMaxSize().layerBackdrop(screenBackdrop)) {
                            Box(Modifier.fillMaxSize().layerBackdrop(wpBackdrop)) {
                                WallpaperBackground(
                                    type = when (selectedMainPage) {
                                        MainTab.HOME.ordinal -> WallpaperManager.Type.CUSTOM
                                        MainTab.MODULE.ordinal -> WallpaperManager.Type.CUSTOM
                                        else -> WallpaperManager.Type.CUSTOM
                                    }
                                )
                            }
                            Scaffold(containerColor = Color.Transparent) { navDisplay() }
                        }
                    }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intentChannel.trySend(intent)
        if (contentReady) ManagerHiding.onMainReady()
    }
}

val LocalMainPagerState = staticCompositionLocalOf<MainPagerState> { error("LocalMainPagerState not provided") }

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@Composable
fun MainScreen(
    initialPage: Int = 0,
    pagerInterceptionMode: Int = PagerInterceptionMode.CrossAxisInterceptor.ordinal,
    onPageChanged: (Int) -> Unit = {},
    onContentReady: () -> Unit = {},
) {
    val integrationViewModel = viewModel<KpmViewModel>(viewModelStoreOwner = ksuApp)
    val integrationState by integrationViewModel.uiState.collectAsStateWithLifecycle()
    val homeStartupState by integrationViewModel.homeStartupState.collectAsStateWithLifecycle()
    val tabs = MainTab.visible(integrationState.kpmTabEnabled)
    var selectedTab by rememberSaveable {
        mutableStateOf(MainTab.entries.getOrElse(initialPage) { MainTab.HOME }.name)
    }
    val destination = MainTab.destination(selectedTab, tabs)
    val tabStates = rememberSaveableStateHolder()
    LaunchedEffect(integrationViewModel) {
        integrationViewModel.prewarmIntegration()
    }
    LifecycleResumeEffect(Unit) {
        integrationViewModel.refresh(includeSusfs = true)
        onPauseOrDispose { }
    }
    if (!homeStartupState.awaitingContent(integrationState, selectedTab)) {
        SideEffect { onContentReady() }
        key(tabs) {
            MainScreenContent(
                initialPage = tabs.indexOf(destination),
                tabs = tabs,
                tabStates = tabStates,
                pagerInterceptionMode = pagerInterceptionMode,
                onPageChanged = { page ->
                    tabs.getOrNull(page)?.let {
                        selectedTab = it.name
                        onPageChanged(it.ordinal)
                    }
                },
            )
        }
    }
}

@SuppressLint("UnusedMaterial3ScaffoldPaddingParameter")
@Composable
private fun MainScreenContent(
    initialPage: Int,
    tabs: List<MainTab>,
    tabStates: SaveableStateHolder,
    pagerInterceptionMode: Int,
    onPageChanged: (Int) -> Unit,
) {
    val navController = LocalNavigator.current
    val enableBlur = LocalEnableBlur.current
    val enableFloatingBottomBar = LocalEnableFloatingBottomBar.current
    val enableFloatingBottomBarBlur = LocalEnableFloatingBottomBarBlur.current
    val useNavigationRail = useNavigationRail(enableFloatingBottomBar)
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { tabs.size })
    val mainPagerState = rememberMainPagerState(
        pagerState = pagerState,
        tabs = tabs,
        animatePageChanges = !useNavigationRail,
    )
    val isFullFeatured = runCatching { Natives.isFullFeatured() }.getOrDefault(false)
    val pagerMode = PagerInterceptionMode.entries.getOrElse(pagerInterceptionMode) {
        PagerInterceptionMode.Native
    }
    val interceptPagerGestures = pagerMode == PagerInterceptionMode.CrossAxisInterceptor
    var userScrollEnabled by remember { mutableStateOf(true) }

    val enableNavigationBadge = LocalEnableNavigationBadge.current
    val badgeEnabled = enableNavigationBadge && isFullFeatured
    val moduleViewModel = viewModel<ModuleViewModel>()
    val moduleUiState by moduleViewModel.uiState.collectAsStateWithLifecycle()

    val superUserViewModel = viewModel<SuperUserViewModel>()
    val grantedUidCount by remember(superUserViewModel) {
        superUserViewModel.uiState
            .map { state -> state.groupedApps.count { it.anyAllowSu } }
            .distinctUntilChanged()
    }.collectAsStateWithLifecycle(0)

    var startupPreloadStarted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(isFullFeatured) {
        if (!isFullFeatured || startupPreloadStarted) {
            return@LaunchedEffect
        }

        moduleViewModel.initializePreferences()
        val moduleState = moduleViewModel.uiState.value
        if (!moduleState.hasLoaded) {
            if (!moduleState.isRefreshing) moduleViewModel.fetchModuleList()
            moduleViewModel.uiState.first { it.hasLoaded }
        }
        moduleViewModel.syncModuleUpdateInfo(moduleViewModel.uiState.value.modules)

        val superUserState = superUserViewModel.uiState.value
        if (!superUserState.hasLoaded) {
            superUserViewModel.initializePreferences()
            if (superUserState.isRefreshing) {
                superUserViewModel.uiState.first { it.hasLoaded }
            } else {
                superUserViewModel.loadAppList().join()
            }
        }

        startupPreloadStarted = true
    }

    // Loading the app list just for a badge is too expensive; read the kernel allowlist instead.
    var superuserCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(badgeEnabled, grantedUidCount) {
        superuserCount = if (badgeEnabled) withContext(Dispatchers.IO) { getSuperuserCount() } else 0
    }

    val navigationBadge = if (badgeEnabled) {
        NavigationBadgeState(
            superuserCount = superuserCount,
            moduleEnabledCount = moduleUiState.modules.count { it.enabled },
            moduleUpdatableCount = moduleUiState.updateInfo.count { it.value.downloadUrl.isNotBlank() },
        )
    } else {
        NavigationBadgeState()
    }
    val uiMode = LocalUiMode.current
    val surfaceColor = when (uiMode) {
        UiMode.Material -> MaterialTheme.colorScheme.surface // Blur is not used in Material, this is just a placeholder
        UiMode.Miuix -> MiuixTheme.colorScheme.surface
    }
    val blurBackdrop = rememberBlurBackdrop(enableBlur)

    val backdrop = LocalScreenBackdrop.current ?: rememberLayerBackdrop {
        drawContent()
    }

    val settledPage = mainPagerState.pagerState.settledPage
    LaunchedEffect(settledPage) {
        onPageChanged(settledPage)
    }

    val currentPage = mainPagerState.pagerState.currentPage
    LaunchedEffect(currentPage) {
        mainPagerState.syncPage()
    }

    MainScreenBackHandler(mainPagerState, navController)

    CompositionLocalProvider(
        LocalMainPagerState provides mainPagerState
    ) {
        val contentReady = rememberContentReady()
        val pagerContent = @Composable { bottomInnerPadding: Dp ->
            Box(modifier = if (blurBackdrop != null) Modifier.layerBackdrop(blurBackdrop) else Modifier) {
                HorizontalPager(
                    modifier = Modifier
                        .pagerGestureOverride(
                            pagerState = mainPagerState.pagerState,
                            mode = pagerMode,
                            enabled = userScrollEnabled,
                        )
                        .then(Modifier),
                    state = mainPagerState.pagerState,
                    key = { tabs[it].name },
                    beyondViewportPageCount = if (contentReady) 1 else 0,
                    overscrollEffect = null,
                    userScrollEnabled = userScrollEnabled && !interceptPagerGestures,
                    pageNestedScrollConnection = if (interceptPagerGestures) {
                        PagerGestureNestedScrollConnection
                    } else {
                        pageNestedScrollConnection(
                            state = mainPagerState.pagerState,
                            orientation = androidx.compose.foundation.gestures.Orientation.Horizontal,
                        )
                    },
                    flingBehavior = flingBehavior(
                        state = mainPagerState.pagerState,
                        snapAnimationSpec = PagerNavigationSpringSpec,
                    ),
                ) { page ->
                    val isCurrentPage = page == settledPage
                    Box(Modifier.fillMaxSize().focusProperties {
                        onEnter = { if (!isCurrentPage) cancelFocusChange() }
                    }.focusGroup()) {
                        tabStates.SaveableStateProvider(tabs[page].name) {
                            when (tabs[page]) {
                                MainTab.HOME -> if (contentReady || isCurrentPage) HomePager(navController, bottomInnerPadding, isCurrentPage)
                                MainTab.KPM -> if (contentReady || isCurrentPage) KpmPager(bottomInnerPadding, isCurrentPage)
                                MainTab.SUPERUSER -> if (contentReady || isCurrentPage) {
                                    if (isFullFeatured) SuperUserPager(navController, bottomInnerPadding, isCurrentPage) else RootUnavailableContent()
                                }
                                MainTab.MODULE -> if (contentReady || isCurrentPage) {
                                    if (isFullFeatured) ModulePager(bottomInnerPadding, isCurrentPage) else RootUnavailableContent()
                                }
                                MainTab.SETTINGS -> if (contentReady || isCurrentPage) SettingPager(navController, bottomInnerPadding, isCurrentPage)
                            }
                        }
                    }
                }
            }
        }

        if (useNavigationRail) {
            val startInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
                .only(WindowInsetsSides.Start)
            val navBarBottomPadding = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()

            when (uiMode) {
                UiMode.Material -> androidx.compose.material3.Scaffold(
                    containerColor = Color.Transparent
                ) {
                    Row {
                        SideRail(navigationBadge)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .consumeWindowInsets(startInsets)
                        ) {
                            pagerContent(navBarBottomPadding)
                        }
                    }
                }

                UiMode.Miuix -> Scaffold(containerColor = Color.Transparent) { _ ->
                    Row {
                        SideRail(navigationBadge)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .consumeWindowInsets(startInsets)
                        ) {
                            pagerContent(navBarBottomPadding)
                        }
                    }
                }
            }
        } else {
            val bottomBar = @Composable {
                Box(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    BottomBar(
                        blurBackdrop = blurBackdrop,
                        backdrop = backdrop,
                        navigationBadge = navigationBadge,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }

            when (uiMode) {
                UiMode.Material -> androidx.compose.material3.Scaffold(
                    bottomBar = bottomBar,
                    containerColor = Color.Transparent
                ) { innerPadding ->
                    pagerContent(innerPadding.calculateBottomPadding())
                }

                UiMode.Miuix -> Scaffold(
                    containerColor = Color.Transparent,
                    bottomBar = bottomBar,
                ) { innerPadding ->
                    pagerContent(innerPadding.calculateBottomPadding())
                }
            }
        }
    }
}


@Composable
private fun MainScreenBackHandler(
    mainState: MainPagerState,
    navController: Navigator,
) {
    val isPagerBackHandlerEnabled by remember(mainState, navController) {
        derivedStateOf {
            navController.current() is Route.Main && navController.backStackSize() == 1 && mainState.selectedPage != 0
        }
    }

    val navEventState = rememberNavigationEventState(NavigationEventInfo.None)

    NavigationBackHandler(
        state = navEventState,
        isBackEnabled = isPagerBackHandlerEnabled,
        onBackCompleted = {
            mainState.animateToPage(0)
        }
    )
}
