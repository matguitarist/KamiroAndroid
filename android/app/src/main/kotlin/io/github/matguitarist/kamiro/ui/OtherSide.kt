package io.github.matguitarist.kamiro.ui

import io.github.matguitarist.kamiro.server.ServerPath
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import io.github.matguitarist.kamiro.model.SearchQuery
import io.github.matguitarist.kamiro.work.FileWork

/**
 * The right side: a Home and folders with a history of their own. What needs the whole screen opens with [pages], over
 * both sides. [first] is a folder to start on, for screenshots. [onLeave] is the back gesture with nothing left to go
 * back to here.
 */
@Composable
fun OtherSide(
    work: FileWork, sides: Sides, motion: Motion, pages: Pages, first: String?,
    onSearch: (SearchQuery) -> Unit, onOpenTrash: () -> Unit, onOpenSettings: () -> Unit, onLeave: () -> Unit,
) {
    val nav = rememberNavController()
    val half = remember(sides) { Half(sides, Side.Right) }
    val here by nav.currentBackStackEntryAsState()
    val folder = here?.arguments?.getString("path")
    DisposableEffect(folder) {
        if (folder == null || ServerPath.isShareList(folder)) sides.folders -= Side.Right else sides.folders[Side.Right] = folder
        onDispose { sides.folders -= Side.Right }
    }
    val own = remember(nav, pages) { pages.with({ path, show -> nav.navigate(folderRoute(path, show)) }, { nav.navigate(HOME) { launchSingleTop = true } }) }
    val back = rememberNavigationEventDispatcherOwner(enabled = half.isActive)
    CompositionLocalProvider(LocalHalf provides half, LocalNavigationEventDispatcherOwner provides back) {
        BackHandler(onBack = onLeave)
        NavHost(
            navController = nav,
            startDestination = HOME,
            enterTransition = { motion.open(Side.Right) },
            exitTransition = { motion.stay(this) },
            popEnterTransition = { motion.comeBack() },
            popExitTransition = { motion.leave(Side.Right) },
            predictivePopEnterTransition = { motion.comeBack() },
            predictivePopExitTransition = { motion.leave(Side.Right) },
        ) {
            composable(HOME) {
                HomeScreen(
                    work, own, page = null, onSearch, onOpenTrash, onOpenSettings, onClose = {}, frame = pageFrame(half),
                )
            }
            composable(
                FOLDER,
                arguments = listOf(
                    navArgument("path") { type = NavType.StringType },
                    navArgument("show") { type = NavType.StringType; nullable = true; defaultValue = null },
                ),
            ) { entry ->
                FolderScreen(
                    show = entry.arguments?.getString("show"), page = null, pages = own, onSearch = onSearch,
                    frame = pageFrame(half),
                )
            }
        }
    }
    var begun by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!begun && first != null) nav.navigate(folderRoute(first))
        begun = true
    }
}
