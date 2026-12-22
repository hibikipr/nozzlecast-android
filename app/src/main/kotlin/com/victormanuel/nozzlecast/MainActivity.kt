package com.victormanuel.nozzlecast

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.victormanuel.nozzlecast.core.scan.SpoolDeepLink
import com.victormanuel.nozzlecast.notifications.NotificationHelper
import com.victormanuel.nozzlecast.ui.camera.LiveCameraScreen
import com.victormanuel.nozzlecast.ui.detail.PrinterDetailScreen
import com.victormanuel.nozzlecast.ui.inventory.InventoryScreen
import com.victormanuel.nozzlecast.ui.inventory.SpoolCardSheet
import com.victormanuel.nozzlecast.ui.monitor.MonitorScreen
import com.victormanuel.nozzlecast.ui.notifications.NotificationsScreen
import com.victormanuel.nozzlecast.ui.prints.PrintsScreen
import com.victormanuel.nozzlecast.ui.scan.ScanScreen
import com.victormanuel.nozzlecast.ui.settings.SettingsScreen
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.NozzleCastTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var pendingDeepLink by mutableStateOf<DeepLinkTarget?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        handleIntentDeepLink(intent)

        val app = application as NozzleCastApplication

        setContent {
            NozzleCastTheme {
                NozzleCastAppShell(
                    app = app,
                    pendingDeepLink = pendingDeepLink,
                    onDeepLinkConsumed = { pendingDeepLink = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntentDeepLink(intent)
    }

    override fun onResume() {
        super.onResume()
        val app = application as NozzleCastApplication
        lifecycleScope.launch {
            app.appStore.onForeground(app.applicationScope)
        }
    }

    override fun onStop() {
        super.onStop()
        val app = application as NozzleCastApplication
        app.appStore.onBackground()
    }

    private fun handleIntentDeepLink(intent: Intent?) {
        if (intent == null) return
        val printerId = intent.getStringExtra(NotificationHelper.EXTRA_OPEN_PRINTER_ID)
        if (!printerId.isNullOrBlank()) {
            pendingDeepLink = DeepLinkTarget.Printer(printerId)
            return
        }
        val route = intent.getStringExtra(NotificationHelper.EXTRA_OPEN_ROUTE)
        if (route == NotificationHelper.ROUTE_NOTIFICATIONS) {
            pendingDeepLink = DeepLinkTarget.Notifications
            return
        }
        // A scanned spool label (nozzlecast://spool/<id>), from the system Camera or another app.
        intent.dataString?.let(SpoolDeepLink::spoolId)?.let {
            pendingDeepLink = DeepLinkTarget.Spool(it)
        }
    }
}

private sealed interface DeepLinkTarget {
    data object Notifications : DeepLinkTarget
    data class Printer(val printerId: String) : DeepLinkTarget
    data class Spool(val spoolId: String) : DeepLinkTarget
}

private object Routes {
    const val MONITOR = "monitor"
    const val PRINTS = "prints"
    const val SCAN = "scan"
    const val INVENTORY = "inventory"
    const val SETTINGS = "settings"
    const val NOTIFICATIONS = "notifications"
    const val PRINTER_DETAIL = "printer/{printerId}"
    const val LIVE_CAMERA = "camera/{printerId}"

    fun printerDetail(printerId: String): String = "printer/${Uri.encode(printerId)}"
    fun liveCamera(printerId: String): String = "camera/${Uri.encode(printerId)}"
}

private data class TopTab(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
)

private val TopTabs = listOf(
    TopTab(Routes.MONITOR, R.string.nav_monitor, Icons.Filled.GridView),
    TopTab(Routes.PRINTS, R.string.nav_prints, Icons.AutoMirrored.Filled.ListAlt),
    TopTab(Routes.SCAN, R.string.nav_scan, Icons.Filled.QrCodeScanner),
    TopTab(Routes.INVENTORY, R.string.nav_inventory, Icons.Filled.Inventory2),
    TopTab(Routes.SETTINGS, R.string.nav_settings, Icons.Filled.Settings),
)

@Composable
private fun NozzleCastAppShell(
    app: NozzleCastApplication,
    pendingDeepLink: DeepLinkTarget?,
    onDeepLinkConsumed: () -> Unit,
) {
    val navController = rememberNavController()
    val appState by app.appStore.state.collectAsStateWithLifecycle()
    val cardLayout by app.cardLayoutPreferences.layout.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    var openServerSheetOnSettings by remember { mutableStateOf(false) }
    var focusSpoolIdOnInventory by remember { mutableStateOf<String?>(null) }
    var openSpoolCardId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(pendingDeepLink) {
        when (pendingDeepLink) {
            DeepLinkTarget.Notifications -> {
                navController.navigate(Routes.NOTIFICATIONS) {
                    launchSingleTop = true
                }
                onDeepLinkConsumed()
            }

            is DeepLinkTarget.Printer -> {
                navController.navigate(Routes.printerDetail(pendingDeepLink.printerId)) {
                    launchSingleTop = true
                }
                onDeepLinkConsumed()
            }

            is DeepLinkTarget.Spool -> {
                openSpoolCardId = pendingDeepLink.spoolId
                onDeepLinkConsumed()
            }

            null -> Unit
        }
    }

    openSpoolCardId?.let { spoolId ->
        SpoolCardSheet(
            spoolId = spoolId,
            state = appState,
            appStore = app.appStore,
            onDismiss = { openSpoolCardId = null },
        )
    }

    val showBottomBar = TopTabs.any { it.route == currentRoute }

    Scaffold(
        containerColor = NCColor.CanvasBackground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(containerColor = NCColor.SettingsBackground) {
                    TopTabs.forEach { tab ->
                        NavigationBarItem(
                            selected = currentRoute == tab.route,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(Routes.MONITOR) { inclusive = false }
                                    launchSingleTop = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                            label = { Text(stringResource(tab.labelRes)) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = NCColor.Accent,
                                selectedTextColor = NCColor.Accent,
                                indicatorColor = NCColor.Accent.copy(alpha = 0.16f),
                                unselectedIconColor = NCColor.TextSecondary,
                                unselectedTextColor = NCColor.TextSecondary,
                            ),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            NavHost(
                navController = navController,
                startDestination = Routes.MONITOR,
            ) {
                composable(Routes.MONITOR) {
                    MonitorScreen(
                        state = appState,
                        appStore = app.appStore,
                        onPrinterClick = { printerId ->
                            navController.navigate(Routes.printerDetail(printerId))
                        },
                        onConnectClick = {
                            openServerSheetOnSettings = true
                            navController.navigate(Routes.SETTINGS) {
                                popUpTo(Routes.MONITOR) { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                        onNotificationsClick = {
                            navController.navigate(Routes.NOTIFICATIONS)
                        },
                        cardLayout = cardLayout,
                        onCardLayoutChange = app.cardLayoutPreferences::setLayout,
                    )
                }

                composable(Routes.NOTIFICATIONS) {
                    NotificationsScreen(
                        state = appState,
                        appStore = app.appStore,
                        onBack = { navController.popBackStack() },
                    )
                }

                composable(Routes.PRINTS) {
                    PrintsScreen(
                        state = appState,
                        appStore = app.appStore,
                    )
                }

                composable(Routes.SCAN) {
                    ScanScreen(
                        state = appState,
                        appStore = app.appStore,
                        onOpenSpoolCard = { openSpoolCardId = it },
                        onViewInventory = { spoolId ->
                            focusSpoolIdOnInventory = spoolId
                            navController.navigate(Routes.INVENTORY) {
                                popUpTo(Routes.MONITOR) { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                    )
                }

                composable(Routes.INVENTORY) {
                    InventoryScreen(
                        state = appState,
                        appStore = app.appStore,
                        focusSpoolId = focusSpoolIdOnInventory,
                        onFocusSpoolHandled = { focusSpoolIdOnInventory = null },
                        onOpenScan = {
                            navController.navigate(Routes.SCAN) {
                                popUpTo(Routes.MONITOR) { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                    )
                }

                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        state = appState,
                        appStore = app.appStore,
                        openServerSheetInitially = openServerSheetOnSettings,
                        onServerSheetHandled = { openServerSheetOnSettings = false },
                        cardLayout = cardLayout,
                        onCardLayoutChange = app.cardLayoutPreferences::setLayout,
                    )
                }

                composable(
                    route = Routes.PRINTER_DETAIL,
                    arguments = listOf(navArgument("printerId") { type = NavType.StringType }),
                ) { entry ->
                    val printerId = entry.arguments?.getString("printerId").orEmpty()
                    PrinterDetailScreen(
                        printerId = printerId,
                        state = appState,
                        appStore = app.appStore,
                        hmsLookup = app.hmsCodeLookup,
                        onBack = { navController.popBackStack() },
                        onOpenCamera = { id ->
                            navController.navigate(Routes.liveCamera(id))
                        },
                    )
                }

                composable(
                    route = Routes.LIVE_CAMERA,
                    arguments = listOf(navArgument("printerId") { type = NavType.StringType }),
                ) { entry ->
                    val printerId = entry.arguments?.getString("printerId").orEmpty()
                    val printerName = appState.printers.firstOrNull { it.id == printerId }?.name ?: "Camera"
                    LiveCameraScreen(
                        printerId = printerId,
                        printerName = printerName,
                        appStore = app.appStore,
                        appScope = app.applicationScope,
                        onClose = { navController.popBackStack() },
                    )
                }
            }
        }
    }

    appState.actionError?.let { message ->
        AlertDialog(
            onDismissRequest = { app.appStore.clearActionError() },
            title = { Text(stringResource(R.string.error_dialog_title)) },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { app.appStore.clearActionError() }) {
                    Text(stringResource(R.string.action_ok), color = NCColor.AccentLight)
                }
            },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
        )
    }
}
