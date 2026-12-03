package com.victormanuel.nozzlecast

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.victormanuel.nozzlecast.ui.camera.LiveCameraScreen
import com.victormanuel.nozzlecast.ui.detail.PrinterDetailScreen
import com.victormanuel.nozzlecast.ui.monitor.MonitorScreen
import com.victormanuel.nozzlecast.ui.settings.SettingsScreen
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.NozzleCastTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as NozzleCastApplication

        setContent {
            NozzleCastTheme {
                NozzleCastAppShell(app = app)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val app = application as NozzleCastApplication
        lifecycleScope.launch {
            app.appStore.onForeground()
        }
    }
}

private object Routes {
    const val MONITOR = "monitor"
    const val SETTINGS = "settings"
    const val PRINTER_DETAIL = "printer/{printerId}"
    const val LIVE_CAMERA = "camera/{printerId}"

    fun printerDetail(printerId: String): String = "printer/${Uri.encode(printerId)}"
    fun liveCamera(printerId: String): String = "camera/${Uri.encode(printerId)}"
}

@Composable
private fun NozzleCastAppShell(app: NozzleCastApplication) {
    val navController = rememberNavController()
    val appState by app.appStore.state.collectAsStateWithLifecycle()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    var openServerSheetOnSettings by remember { mutableStateOf(false) }

    val showBottomBar = currentRoute == Routes.MONITOR || currentRoute == Routes.SETTINGS

    Scaffold(
        containerColor = NCColor.CanvasBackground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                NavigationBar(containerColor = NCColor.SettingsBackground) {
                    NavigationBarItem(
                        selected = currentRoute == Routes.MONITOR,
                        onClick = {
                            navController.navigate(Routes.MONITOR) {
                                popUpTo(Routes.MONITOR) { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                        icon = { Icon(Icons.Filled.GridView, contentDescription = "Monitor") },
                        label = { Text("Monitor") },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = NCColor.Accent,
                            selectedTextColor = NCColor.Accent,
                            indicatorColor = NCColor.Accent.copy(alpha = 0.16f),
                            unselectedIconColor = NCColor.TextSecondary,
                            unselectedTextColor = NCColor.TextSecondary,
                        ),
                    )
                    NavigationBarItem(
                        selected = currentRoute == Routes.SETTINGS,
                        onClick = {
                            navController.navigate(Routes.SETTINGS) {
                                popUpTo(Routes.MONITOR) { inclusive = false }
                                launchSingleTop = true
                            }
                        },
                        icon = { Icon(Icons.Filled.Settings, contentDescription = "Settings") },
                        label = { Text("Settings") },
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
                    )
                }

                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        state = appState,
                        appStore = app.appStore,
                        openServerSheetInitially = openServerSheetOnSettings,
                        onServerSheetHandled = { openServerSheetOnSettings = false },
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
            title = { Text("Couldn't Complete That") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { app.appStore.clearActionError() }) {
                    Text("OK", color = NCColor.AccentLight)
                }
            },
            containerColor = NCColor.SheetBackground,
            titleContentColor = NCColor.TextPrimary,
            textContentColor = NCColor.TextSecondary,
        )
    }
}
