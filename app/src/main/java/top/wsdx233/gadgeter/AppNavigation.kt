package top.wsdx233.gadgeter

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import top.wsdx233.gadgeter.ui.GadgetVaultScreen
import top.wsdx233.gadgeter.ui.HistoryScreen
import top.wsdx233.gadgeter.ui.HomeScreen
import top.wsdx233.gadgeter.ui.KeystoreScreen
import top.wsdx233.gadgeter.ui.LanguageScreen
import top.wsdx233.gadgeter.ui.OnboardingScreen
import top.wsdx233.gadgeter.ui.PermissionsScreen
import top.wsdx233.gadgeter.ui.ProcessingScreen
import top.wsdx233.gadgeter.ui.ResultScreen
import top.wsdx233.gadgeter.ui.SettingsScreen
import top.wsdx233.gadgeter.ui.components.AppUpdateDialog
import top.wsdx233.gadgeter.ui.components.DevInspectorOverlay
import top.wsdx233.gadgeter.ui.components.GadgeterMotion
import top.wsdx233.gadgeter.util.AppPreferences
import top.wsdx233.gadgeter.util.AppUpdater
import top.wsdx233.gadgeter.util.CacheCleaner

private data class RootDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
    val testTag: String
)

private val ROOT_DESTINATIONS = listOf(
    RootDestination(
        route = "home",
        labelRes = R.string.nav_workshop,
        icon = Icons.Default.Build,
        testTag = "nav_tab_workshop"
    ),
    RootDestination(
        route = "history_tab",
        labelRes = R.string.nav_history,
        icon = Icons.AutoMirrored.Filled.List,
        testTag = "nav_tab_history"
    ),
    RootDestination(
        route = "vault_tab",
        labelRes = R.string.nav_vault,
        icon = Icons.Default.Lock,
        testTag = "nav_tab_vault"
    ),
    RootDestination(
        route = "settings_tab",
        labelRes = R.string.nav_settings,
        icon = Icons.Default.Settings,
        testTag = "nav_tab_settings"
    )
)

private val ROOT_ROUTE_SET = ROOT_DESTINATIONS.map { it.route }.toSet()

@Composable
fun AppNavigation(
    onLanguageSelected: (String) -> Unit = {}
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val onboardingSeen by AppPreferences.onboardingSeen.collectAsStateWithLifecycle()
    val permissionsSetupSeen by AppPreferences.permissionsSetupSeen.collectAsStateWithLifecycle()
    if (!onboardingSeen) {
        OnboardingScreen(
            onFinished = { AppPreferences.markOnboardingSeen(context) }
        )
        return
    }
    if (!permissionsSetupSeen) {
        PermissionsScreen(
            showBackButton = false,
            onContinue = { AppPreferences.markPermissionsSetupSeen(context) }
        )
        return
    }
    val haptics = LocalHapticFeedback.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showTopLevelNav = currentRoute in ROOT_ROUTE_SET
    val isProcessing = currentRoute?.startsWith("processing") == true

    val updateState by AppUpdater.state.collectAsStateWithLifecycle()
    val devInspectorEnabled by AppPreferences.devInspectorEnabled.collectAsStateWithLifecycle()
    var installPermissionHint by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        AppUpdater.checkForUpdates(context, manual = false)
    }

    if (!isProcessing) {
        AppUpdateDialog(
            state = updateState,
            installPermissionHint = installPermissionHint,
            onUpdateNow = { info ->
                installPermissionHint = false
                AppUpdater.downloadAndPrepareInstall(context, info)
            },
            onLater = {
                installPermissionHint = false
                AppUpdater.dismissForLater(context)
            },
            onCancelDownload = {
                AppUpdater.cancelDownload()
            },
            onInstallNow = { _, apkFile ->
                val launched = AppUpdater.launchInstaller(context, apkFile)
                installPermissionHint = !launched
            },
            onRetry = { info ->
                installPermissionHint = false
                if (info != null) {
                    AppUpdater.downloadAndPrepareInstall(context, info)
                } else {
                    AppUpdater.checkForUpdates(context, manual = true)
                }
            }
        )
    }

    fun clearTransientCache() {
        CacheCleaner.clearTransientCache(context)
    }

    fun navigateRootTab(route: String) {
        if (currentRoute == route) return
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val useRail = maxWidth >= 600.dp

        if (useRail) {
            Row(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = showTopLevelNav,
                    enter = fadeIn(tween(GadgeterMotion.TAB_FADE_MS)) +
                        slideInHorizontally(
                            initialOffsetX = { if (isRtl) it else -it },
                            animationSpec = tween(GadgeterMotion.SCREEN_SLIDE_MS)
                        ),
                    exit = fadeOut(tween(150)) +
                        slideOutHorizontally(
                            targetOffsetX = { if (isRtl) it else -it },
                            animationSpec = tween(180)
                        )
                ) {
                    Row(modifier = Modifier.fillMaxHeight()) {
                        GadgeterNavigationRail(
                            currentRoute = currentRoute,
                            onSelectTab = ::navigateRootTab
                        )
                        VerticalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outline
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    GadgeterNavHost(
                        navController = navController,
                        isRtl = isRtl,
                        onLanguageSelected = onLanguageSelected,
                        onClearCache = ::clearTransientCache,
                        onNavigateRootTab = ::navigateRootTab
                    )
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    AnimatedVisibility(
                        visible = showTopLevelNav,
                        enter = fadeIn(tween(GadgeterMotion.TAB_FADE_MS)) +
                            slideInVertically(
                                initialOffsetY = { it / 2 },
                                animationSpec = tween(GadgeterMotion.SCREEN_SLIDE_MS)
                            ),
                        exit = fadeOut(tween(140)) +
                            slideOutVertically(
                                targetOffsetY = { it / 2 },
                                animationSpec = tween(180)
                            )
                    ) {
                        GadgeterBottomNavBar(
                            currentRoute = currentRoute,
                            onSelectTab = ::navigateRootTab
                        )
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .then(
                            if (showTopLevelNav) {
                                Modifier.consumeWindowInsets(WindowInsets.navigationBars)
                            } else {
                                Modifier
                            }
                        )
                ) {
                    GadgeterNavHost(
                        navController = navController,
                        isRtl = isRtl,
                        onLanguageSelected = onLanguageSelected,
                        onClearCache = ::clearTransientCache,
                        onNavigateRootTab = ::navigateRootTab
                    )
                }
            }
        }

        if (devInspectorEnabled) {
            DevInspectorOverlay(
                modifier = Modifier.align(Alignment.TopEnd)
            )
        }
    }
}

@Composable
private fun GadgeterBottomNavBar(
    currentRoute: String?,
    onSelectTab: (String) -> Unit
) {
    Column(modifier = Modifier.background(MaterialTheme.colorScheme.background)) {
        HorizontalDivider(
            thickness = 1.dp,
            color = MaterialTheme.colorScheme.outline
        )
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            tonalElevation = 0.dp,
            windowInsets = NavigationBarDefaults.windowInsets
        ) {
            ROOT_DESTINATIONS.forEach { dest ->
                val selected = currentRoute == dest.route
                NavigationBarItem(
                    selected = selected,
                    onClick = { onSelectTab(dest.route) },
                    modifier = Modifier.testTag(dest.testTag),
                    icon = {
                        Icon(
                            imageVector = dest.icon,
                            contentDescription = stringResource(dest.labelRes),
                            modifier = Modifier.size(22.dp)
                        )
                    },
                    label = {
                        Text(
                            text = stringResource(dest.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                        selectedTextColor = MaterialTheme.colorScheme.onBackground,
                        indicatorColor = MaterialTheme.colorScheme.primary,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }
    }
}

@Composable
private fun GadgeterNavigationRail(
    currentRoute: String?,
    onSelectTab: (String) -> Unit
) {
    NavigationRail(
        modifier = Modifier
            .width(84.dp)
            .fillMaxHeight()
            .statusBarsPadding(),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
        header = {
            Spacer(modifier = Modifier.height(10.dp))
            Surface(
                modifier = Modifier.size(38.dp),
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primary
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "G",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    ) {
        ROOT_DESTINATIONS.forEach { dest ->
            val selected = currentRoute == dest.route
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectTab(dest.route) },
                modifier = Modifier.testTag(dest.testTag),
                icon = {
                    Icon(
                        imageVector = dest.icon,
                        contentDescription = stringResource(dest.labelRes),
                        modifier = Modifier.size(22.dp)
                    )
                },
                label = {
                    Text(
                        text = stringResource(dest.labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                    selectedTextColor = MaterialTheme.colorScheme.onBackground,
                    indicatorColor = MaterialTheme.colorScheme.primary,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

@Composable
private fun GadgeterNavHost(
    navController: NavHostController,
    isRtl: Boolean,
    onLanguageSelected: (String) -> Unit,
    onClearCache: () -> Unit,
    onNavigateRootTab: (String) -> Unit
) {
    NavHost(
        navController = navController,
        startDestination = "home",
        enterTransition = {
            val fromRoot = initialState.destination.route in ROOT_ROUTE_SET
            val toRoot = targetState.destination.route in ROOT_ROUTE_SET
            if (fromRoot && toRoot) {
                fadeIn(tween(GadgeterMotion.TAB_FADE_MS)) +
                    scaleIn(
                        initialScale = 0.985f,
                        animationSpec = tween(GadgeterMotion.TAB_FADE_MS)
                    )
            } else {
                slideInHorizontally(
                    initialOffsetX = {
                        GadgeterMotion.directionalOffsetPx(it, 0.14f, forward = true, isRtl = isRtl)
                    },
                    animationSpec = tween(GadgeterMotion.SCREEN_SLIDE_MS)
                ) + fadeIn(tween(GadgeterMotion.SCREEN_FADE_MS))
            }
        },
        exitTransition = {
            val fromRoot = initialState.destination.route in ROOT_ROUTE_SET
            val toRoot = targetState.destination.route in ROOT_ROUTE_SET
            if (fromRoot && toRoot) {
                fadeOut(tween(120))
            } else {
                slideOutHorizontally(
                    targetOffsetX = {
                        GadgeterMotion.directionalOffsetPx(it, 0.08f, forward = false, isRtl = isRtl)
                    },
                    animationSpec = tween(GadgeterMotion.SCREEN_FADE_MS)
                ) + fadeOut(tween(150))
            }
        },
        popEnterTransition = {
            val fromRoot = initialState.destination.route in ROOT_ROUTE_SET
            val toRoot = targetState.destination.route in ROOT_ROUTE_SET
            if (fromRoot && toRoot) {
                fadeIn(tween(GadgeterMotion.TAB_FADE_MS)) +
                    scaleIn(
                        initialScale = 0.985f,
                        animationSpec = tween(GadgeterMotion.TAB_FADE_MS)
                    )
            } else {
                slideInHorizontally(
                    initialOffsetX = {
                        GadgeterMotion.directionalOffsetPx(it, 0.08f, forward = false, isRtl = isRtl)
                    },
                    animationSpec = tween(GadgeterMotion.SCREEN_SLIDE_MS)
                ) + fadeIn(tween(GadgeterMotion.SCREEN_FADE_MS))
            }
        },
        popExitTransition = {
            val fromRoot = initialState.destination.route in ROOT_ROUTE_SET
            val toRoot = targetState.destination.route in ROOT_ROUTE_SET
            if (fromRoot && toRoot) {
                fadeOut(tween(120))
            } else {
                slideOutHorizontally(
                    targetOffsetX = {
                        GadgeterMotion.directionalOffsetPx(it, 0.14f, forward = true, isRtl = isRtl)
                    },
                    animationSpec = tween(GadgeterMotion.SCREEN_FADE_MS)
                ) + fadeOut(tween(150))
            }
        }
    ) {
        composable("home") {
            HomeScreen(
                onStartProcessing = { apkPath ->
                    navController.navigate("processing?apkPath=${Uri.encode(apkPath)}")
                },
                onOpenSettings = {
                    onNavigateRootTab("settings_tab")
                }
            )
        }
        composable("history_tab") {
            HistoryScreen(
                onBack = { onNavigateRootTab("home") },
                showBackButton = false
            )
        }
        composable("vault_tab") {
            GadgetVaultScreen(
                onBack = { onNavigateRootTab("home") },
                showBackButton = false
            )
        }
        composable("settings_tab") {
            SettingsScreen(
                onBack = { onNavigateRootTab("home") },
                onOpenLanguage = { navController.navigate("language") },
                onOpenHistory = { navController.navigate("history") },
                onOpenVault = { navController.navigate("vault") },
                onOpenKeystore = { navController.navigate("keystore") },
                onOpenPermissions = { navController.navigate("permissions") },
                showBackButton = false
            )
        }
        composable("settings") {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenLanguage = { navController.navigate("language") },
                onOpenHistory = { navController.navigate("history") },
                onOpenVault = { navController.navigate("vault") },
                onOpenKeystore = { navController.navigate("keystore") },
                onOpenPermissions = { navController.navigate("permissions") },
                showBackButton = true
            )
        }
        composable("permissions") {
            PermissionsScreen(
                showBackButton = true,
                onContinue = { navController.popBackStack() }
            )
        }
        composable("keystore") {
            KeystoreScreen(
                onBack = { navController.popBackStack() }
            )
        }
        composable("vault") {
            GadgetVaultScreen(
                onBack = { navController.popBackStack() },
                showBackButton = true
            )
        }
        composable("history") {
            HistoryScreen(
                onBack = { navController.popBackStack() },
                showBackButton = true
            )
        }
        composable("language") {
            LanguageScreen(
                onBack = { navController.popBackStack() },
                onLanguageSelected = { code ->
                    onLanguageSelected(code)
                }
            )
        }
        composable("processing?apkPath={apkPath}") { backStackEntry ->
            val apkPath = Uri.decode(backStackEntry.arguments?.getString("apkPath") ?: "")
            ProcessingScreen(
                apkPath = apkPath,
                onComplete = { resultApkPath ->
                    navController.navigate("result?apkPath=${Uri.encode(resultApkPath)}") {
                        popUpTo("home") { inclusive = false }
                    }
                },
                onError = { _ ->
                    onClearCache()
                    navController.popBackStack()
                }
            )
        }
        composable("result?apkPath={apkPath}") { backStackEntry ->
            val apkPath = Uri.decode(backStackEntry.arguments?.getString("apkPath") ?: "")
            ResultScreen(
                apkPath = apkPath,
                onBackHome = {
                    onClearCache()
                    navController.navigate("home") {
                        popUpTo("home") { inclusive = true }
                    }
                }
            )
        }
    }
}
