
package com.jucun.core.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import com.jucun.core.scanner.rememberPhoneAccess
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.jucun.core.ui.home.HomeScreen
import com.jucun.core.scanner.FolderScanPanel
import com.jucun.core.ui.files.*
import com.jucun.core.ui.duplicate.DuplicateScreen
import com.jucun.core.ui.log.OperationLogScreen
import com.jucun.core.ui.settings.SettingsScreen
import com.jucun.core.ui.profile.ProfileScreen
import com.jucun.core.database.JucunDao






@Composable
fun AppNavigation(dao: JucunDao, tools: @Composable () -> Unit) {

    val navController = rememberNavController()

    val positions=remember(rememberPhoneAccess()) { BrowsePositions() }
    fun openResult(id: String) { navController.navigate("result/$id") { launchSingleTop=true } }
    fun locate(parent: String) {
        navController.currentBackStackEntry?.savedStateHandle?.set("location",parent)
        navController.navigate("browse/location")
    }

    fun openTool(route: String, folder: android.net.Uri?) {
        navController.currentBackStackEntry?.savedStateHandle?.set("scope",folder?.toString().orEmpty())
        navController.navigate(route) { launchSingleTop = true }
    }

    val bottomItems = listOf(
        Triple(Screen.Home.route, "首页", Icons.Rounded.Home),
        Triple(Screen.Files.route, "文件", Icons.Rounded.Folder),
        Triple(Screen.Cleanup.route, "智能整理", Icons.Rounded.AutoAwesome),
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
            if (showBottomBar) {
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
                                indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha=.105f),
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedTextColor = MaterialTheme.colorScheme.primary
                            ),
                            label = {
                                Text(item.second,style=MaterialTheme.typography.labelMedium,fontWeight=if(currentRoute==item.first) FontWeight.Bold else FontWeight.Medium)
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
            enterTransition={ fadeIn(tween(145)) },
            exitTransition={ fadeOut(tween(95)) },
            popEnterTransition={ fadeIn(tween(130)) },
            popExitTransition={ fadeOut(tween(90)) },
            modifier = Modifier.padding(innerPadding).consumeWindowInsets(innerPadding)
        ) {

            // 首页
            composable(Screen.Home.route) {
                HomeScreen(shortcut={ navController.navigate("browse/$it") { launchSingleTop=true } },locate=::locate,dao = dao, space = { navController.navigate("space") }, organize = { navController.navigate(Screen.Cleanup.route) }, openScan = ::openResult, scans = { navController.navigate("scans") },
                    onOpenScanner = {
                        openTool(Screen.Scanner.route,it)
                    },
                    onOpenDuplicate = {
                        openTool(Screen.Duplicate.route,it)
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
                val stack=rememberStack(null)
                FilesScreen(::locate,positions,dao=dao,openResult=::openResult,directoryStack=stack,
                    classify={ openTool(Screen.Scanner.route,it) },duplicates={ openTool(Screen.Duplicate.route,it) },
                    onBack={ navController.popBackStack() })
            }
            composable("browse/{mode}") { entry ->
                val mode=entry.arguments?.getString("mode")
                val initial=remember(entry) {
                    if(mode=="location") navController.previousBackStackEntry?.savedStateHandle?.get<String>("location") else null
                }
                val stack=rememberStack(initial)
                FilesScreen(::locate,positions,initialTab=when(mode) { "recent"->"最近"; "stars"->"收藏"; else->"目录" },
                    dao=dao,openResult=::openResult,directoryStack=stack,
                    returnAtRoot=mode=="location",
                    classify={ openTool(Screen.Scanner.route,it) },duplicates={ openTool(Screen.Duplicate.route,it) },
                    onBack={ navController.popBackStack() })
            }

            // 清理中心
            composable(Screen.Cleanup.route) {
                OrganizeHub { route ->
                    when (route) {
                        "duplicates" -> openTool(Screen.Duplicate.route,null)
                        "classify" -> openTool(Screen.Scanner.route,null)
                        else -> navController.navigate(route)
                    }
                }
            }
            composable("space") { SpaceScreen(false,::locate,{ navController.navigate(it) }) { navController.popBackStack() } }
            composable("large") { SpaceScreen(true,::locate,{ navController.navigate(it) }) { navController.popBackStack() } }
            composable("bin") {
                TrashScreen({ navController.navigate("grants") }) { navController.popBackStack() }
            }

            // 个人中心
            composable(Screen.Profile.route) {
                ProfileScreen(
                    orders = { navController.navigate("orders") }, grants = { navController.navigate("grants") },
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
                FolderScanPanel(orders = { navController.navigate("orders") }, grants = { navController.navigate("grants") },initialFolder = folder,locate = ::locate,history = { navController.navigate("scans") }) { navController.popBackStack() }
            }
            composable("orders") {
                com.jucun.core.scanner.MoveHistory(::locate) { navController.popBackStack() }
            }
            composable("grants") {
                com.jucun.core.scanner.GrantCenter { navController.popBackStack() }
            }
            composable("scans") {
                com.jucun.core.ui.home.ScanHistory(dao,::openResult) { navController.popBackStack() }
            }
            composable("result/{id}") { entry ->
                FolderScanPanel(orders = { navController.navigate("orders") }, grants = { navController.navigate("grants") },initialId = entry.arguments?.getString("id"), locate = ::locate,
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

@Composable
private fun rememberStack(initial: String?): androidx.compose.runtime.snapshots.SnapshotStateList<String> {
    val phone=rememberPhoneAccess()
    return androidx.compose.runtime.saveable.rememberSaveable(phone,
        saver=androidx.compose.runtime.saveable.listSaver<androidx.compose.runtime.snapshots.SnapshotStateList<String>,String>(
            save={ it.toList() },restore={ it.toMutableStateList() })
    ) { listOfNotNull(initial).toMutableStateList() }
}
