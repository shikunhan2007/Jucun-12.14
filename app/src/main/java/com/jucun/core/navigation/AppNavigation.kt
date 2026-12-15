
package com.jucun.core.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import com.jucun.core.scanner.rememberPhoneAccess
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.jucun.core.ui.home.HomeScreen
import com.jucun.core.scanner.FolderScanPanel
import com.jucun.core.ui.files.FilesScreen
import com.jucun.core.ui.duplicate.DuplicateScreen
import com.jucun.core.ui.log.OperationLogScreen
import com.jucun.core.ui.settings.SettingsScreen
import com.jucun.core.ui.profile.ProfileScreen
import com.jucun.core.database.JucunDao






@Composable
fun AppNavigation(dao: JucunDao, tools: @Composable () -> Unit) {

    val navController = rememberNavController()

    val directoryStack = remember(rememberPhoneAccess()) {
        mutableStateListOf<String>()
    }
    fun openResult(id: String) { navController.navigate("result/$id") }
    fun locate(parent: String) {
        directoryStack.clear()
        directoryStack.add(parent)
        navController.navigate(Screen.Files.route)
    }
    var checking by remember { mutableStateOf(false) }
    fun openTool(route: String, folder: android.net.Uri?) {
        navController.currentBackStackEntry?.savedStateHandle?.set("scope",folder?.toString().orEmpty())
        navController.navigate(route) { launchSingleTop = true }
    }

    val bottomItems = listOf(
        Triple(Screen.Home.route, "首页", Icons.Rounded.Home),
        Triple(Screen.Files.route, "文件", Icons.Rounded.Folder),
        Triple(Screen.Cleanup.route, "查重", Icons.Rounded.ContentCopy),
        Triple(Screen.Profile.route, "我的", Icons.Rounded.Person)
    )

    val backStackEntry by
    navController.currentBackStackEntryAsState()

    val currentRoute = backStackEntry?.destination?.route

    val showBottomBar = bottomItems.any {
        it.first == currentRoute
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar && !checking) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
                    bottomItems.forEach { item ->

                        NavigationBarItem(
                            selected = currentRoute == item.first,

                            onClick = {
                                if (currentRoute != item.first) {
                                    navController.navigate(item.first) {
                                        popUpTo(
                                            navController.graph
                                                .findStartDestination().id
                                        ) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            },

                            icon = {
                                Icon(item.third, contentDescription = null)
                            },
                            colors = NavigationBarItemDefaults.colors(
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedTextColor = MaterialTheme.colorScheme.primary
                            ),
                            label = {
                                Text(item.second)
                            }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->

        NavHost(
            navController = navController,
            startDestination = Screen.Home.route,
            modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)
        ) {

            // 首页
            composable(Screen.Home.route) {
                HomeScreen(dao = dao, openScan = ::openResult, scans = { navController.navigate("scans") },
                    onOpenFiles = {
                        navController.navigate(Screen.Files.route)
                    },
                    onOpenScanner = {
                        openTool(Screen.Scanner.route,null)
                    },
                    onOpenDuplicate = {
                        navController.navigate(Screen.Cleanup.route)
                    },
                    onOpenHistory = {
                        navController.navigate(Screen.CleanupHistory.route)
                    },
                    onOpenSettings = {
                        navController.navigate(Screen.Settings.route)
                    }
                )
            }

            // 文件管理
            composable(Screen.Files.route) {
                FilesScreen(dao = dao, openResult = ::openResult,
                    directoryStack = directoryStack,
                    classify = { openTool(Screen.Scanner.route,it) },
                    duplicates = { openTool(Screen.Duplicate.route,it) },
                    onBack = {
                        navController.popBackStack()
                    }
                )
            }


            // 清理中心
            composable(Screen.Cleanup.route) {
                DuplicateScreen(onBusy = { checking = it }) { navController.popBackStack() }
            }

            // 个人中心
            composable(Screen.Profile.route) {
                ProfileScreen(
                    onOpenRules = { openTool(Screen.Scanner.route,null) },
                    dao = dao,
                    onOpenFiles = {
                        navController.navigate(Screen.Files.route)
                    },
                    onOpenHistory = {
                        navController.navigate(Screen.CleanupHistory.route)
                    },
                    onOpenSettings = {
                        navController.navigate(Screen.Settings.route)
                    }
                )
            }

            // 文件扫描
            composable(Screen.Scanner.route) {
                val folder = navController.previousBackStackEntry?.savedStateHandle?.get<String>("scope")
                    ?.takeIf { it.isNotEmpty() }?.let(android.net.Uri::parse)
                FolderScanPanel(initialFolder = folder,locate = ::locate,history = { navController.navigate("scans") }) { navController.popBackStack() }
            }
            composable("scans") {
                com.jucun.core.ui.home.ScanHistory(dao,::openResult) { navController.popBackStack() }
            }
            composable("result/{id}") { entry ->
                FolderScanPanel(initialId = entry.arguments?.getString("id"), locate = ::locate,
                    history = { if (navController.previousBackStackEntry?.destination?.route == "scans") navController.popBackStack()
                        else navController.navigate("scans") }) { navController.popBackStack() }
            }

            // 重复文件检测
            composable(Screen.Duplicate.route) {
                val folder = navController.previousBackStackEntry?.savedStateHandle?.get<String>("scope")
                    ?.takeIf { it.isNotEmpty() }?.let(android.net.Uri::parse)
                DuplicateScreen(initialFolder = folder) { navController.popBackStack() }
            }

            // 清理历史
            composable(Screen.CleanupHistory.route) {
                OperationLogScreen(
                    onBack = { navController.popBackStack() }
                )
            }


            // 个性化设置
            composable(Screen.Settings.route) {
                SettingsScreen(tools = tools,
                    onBack = {
                        navController.popBackStack()
                    }
                )
            }

        }
    }
}
