
package com.jucun.core.navigation

sealed class Screen(val route: String) {

    object Home : Screen("home")

    object Files : Screen("files")

    object Cleanup : Screen("cleanup")

    object Profile : Screen("profile")

    object Scanner : Screen("scanner")

    object Duplicate : Screen("duplicate")

    object CleanupHistory : Screen("cleanup_history")

    object Settings : Screen("settings")
}
