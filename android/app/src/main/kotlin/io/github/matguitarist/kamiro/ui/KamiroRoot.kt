package io.github.matguitarist.kamiro.ui

import io.github.matguitarist.kamiro.server.ServerPath
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.rememberNavigationEventDispatcherOwner
import io.github.matguitarist.androidlib.log.LogViewerScreen
import io.github.matguitarist.androidlib.shell.rememberReduceMotion
import io.github.matguitarist.kamiro.BuildConfig
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.KindGroup
import io.github.matguitarist.kamiro.model.Over
import io.github.matguitarist.kamiro.model.SearchQuery
import io.github.matguitarist.kamiro.model.Since

const val HOME = "home"
private const val SETTINGS = "settings"
private const val LOG = "log"
private const val TRASH = "trash"
private const val RENAME = "rename"

const val FOLDER = "folder?path={path}&show={show}"

fun folderRoute(path: String, show: String? = null) =
    "folder?path=${Uri.encode(path)}" + if (show == null) "" else "&show=${Uri.encode(show)}"

private fun readRoute(path: String) = "read?file=${Uri.encode(path)}"

private fun usageRoute(path: String) = "usage?path=${Uri.encode(path)}"

private fun zipRoute(path: String, inside: String = "") = "zip?file=${Uri.encode(path)}&inside=${Uri.encode(inside)}"

private fun serverRoute(host: String?) = "server?host=${Uri.encode(host.orEmpty())}"

private fun searchRoute(query: SearchQuery) = "search?" + query.saved().entries.joinToString("&") { (key, value) -> "$key=${Uri.encode(value)}" }

/** The app's screens. With [picking], they serve to choose a file for another app, and [onClose] gives up. */
@Composable
fun KamiroRoot(snapshot: Snapshot?, picking: Picking? = null, onClose: () -> Unit = {}) {
    CompositionLocalProvider(LocalPicking provides picking) {
        AccessGate(ask = snapshot?.page == "access") {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { Screens(snapshot, onClose) }
        }
    }
}

/** The page that asks for access while it's off, or when told to [ask]; then what's inside. */
@Composable
fun AccessGate(ask: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(Storage.isOpen()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    // Asked again each time Kamiro comes back: the switch lives in Android's settings.
    LifecycleResumeEffect(Unit) {
        open = Storage.isOpen()
        onPauseOrDispose { }
    }
    if (open && !ask) return Box(Modifier.fillMaxSize().tagged()) { content() }
    Surface(Modifier.fillMaxSize().tagged(), color = MaterialTheme.colorScheme.surface) {
        AccessScreen(stillOff = asked, onAllow = {
            asked = true
            context.startActivity(Storage.accessSettings(context))
        })
    }
}

@Composable
private fun Screens(snapshot: Snapshot?, onClose: () -> Unit) {
    val nav = rememberNavController()
    val still = rememberReduceMotion()
    val motion = remember(still) { Motion(still) }
    val work = (LocalContext.current.applicationContext as KamiroApp).work
    val here by nav.currentBackStackEntryAsState()
    val picking = LocalPicking.current
    val pages = remember(nav) {
        Pages(
            folder = { path, show -> nav.navigate(folderRoute(path, show)) },
            read = { nav.navigate(readRoute(it)) { launchSingleTop = true } },
            zip = { path, inside -> nav.navigate(zipRoute(path, inside)) },
            usage = { nav.navigate(usageRoute(it)) },
            rename = { nav.navigate(RENAME) { launchSingleTop = true } },
            server = { nav.navigate(serverRoute(it)) { launchSingleTop = true } },
            // On top: Back returns to the folder it was asked from.
            home = { nav.navigate(HOME) { launchSingleTop = true } },
            trash = { nav.navigate(TRASH) { launchSingleTop = true } },
        )
    }
    val sides = remember { Sides() }
    val left = remember { Half(sides, Side.Left) }
    val inFolder = here?.destination?.route == FOLDER
    sides.isWide = picking == null && LocalWindowInfo.current.containerDpSize.width >= WIDE
    val split = sides.isWide && inFolder
    LaunchedEffect(split) {
        sides.isSplit = split
        if (!split) sides.active = Side.Left
    }
    val path = here?.arguments?.getString("path")
    LaunchedEffect(path, inFolder) { if (path == null || !inFolder || ServerPath.isShareList(path)) sides.folders -= Side.Left else sides.folders[Side.Left] = path }
    val roots = rememberRoots()
    SideEffect {
        sides.storages = roots.map { it.path }
        sides.onDrop = { items, drop -> work.send(items, drop.way, drop.folder) }
    }
    /** The half a page keeps to: only folders do. */
    fun halfOf(entry: NavBackStackEntry) = Side.Left.takeIf { sides.isWide && entry.destination.route == FOLDER }
    fun search(query: SearchQuery) = nav.navigate(searchRoute(query)) { launchSingleTop = true }
    val openTrash = { nav.navigate(TRASH) { launchSingleTop = true } }
    val openSettings = { nav.navigate(SETTINGS) { launchSingleTop = true } }
    val leftBack = rememberNavigationEventDispatcherOwner(enabled = left.isActive)
    val kept = rememberSaveableStateHolder()
    CompositionLocalProvider(LocalBars provides remember { BottomBars() }) {
    Box {
    // Sheets would inherit it, and lose their own back: it's only there when two sides can be.
    val provided = listOfNotNull(
        LocalHalf provides left.takeIf { picking == null }, if (sides.isWide) LocalNavigationEventDispatcherOwner provides leftBack else null,
    )
    CompositionLocalProvider(*provided.toTypedArray()) {
    NavHost(
        navController = nav,
        startDestination = HOME,
        enterTransition = { motion.open(halfOf(targetState)) },
        exitTransition = { motion.stay(this) },
        popEnterTransition = { motion.comeBack() },
        popExitTransition = { motion.leave(halfOf(initialState)) },
        // Without these two, the gesture gets Navigation's own motion, not the one of the back arrow.
        predictivePopEnterTransition = { motion.comeBack() },
        predictivePopExitTransition = { motion.leave(halfOf(initialState)) },
    ) {
        composable(HOME) {
            Page {
                HomeScreen(
                    work,
                    pages,
                    page = snapshot?.page,
                    onSearch = ::search,
                    onOpenTrash = openTrash,
                    onOpenSettings = openSettings,
                    onClose = onClose,
                )
            }
        }
        composable(
            FOLDER,
            arguments = listOf(
                navArgument("path") { type = NavType.StringType },
                navArgument("show") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { entry ->
            FolderScreen(
                show = entry.arguments?.getString("show"),
                page = snapshot?.page,
                pages = pages,
                onSearch = { nav.navigate(searchRoute(it)) },
                frame = pageFrame(left.takeIf { sides.isWide }),
            )
        }
        composable(
            "search?" + SearchQuery().saved().keys.joinToString("&") { "$it={$it}" },
            arguments = SearchQuery().saved().keys.map { navArgument(it) { type = NavType.StringType; defaultValue = "" } },
        ) {
            Page {
                SearchScreen(onBack = { nav.popBackStack() }, pages)
            }
        }
        composable("read?file={file}", arguments = listOf(navArgument("file") { type = NavType.StringType })) { entry ->
            Page {
                ReadScreen(work, checkNotNull(entry.arguments?.getString("file")), onBack = { nav.popBackStack() }, pages)
            }
        }
        composable(
            "zip?file={file}&inside={inside}",
            arguments = listOf(
                navArgument("file") { type = NavType.StringType },
                navArgument("inside") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { Page { ZipScreen(pages, snapshot?.page, onBack = { nav.popBackStack() }) } }
        composable("usage?path={path}", arguments = listOf(navArgument("path") { type = NavType.StringType })) {
            Page { UsageScreen(pages, onBack = { nav.popBackStack() }, onOpenTrash = openTrash) }
        }
        composable("server?host={host}", arguments = listOf(navArgument("host") { type = NavType.StringType; defaultValue = "" })) {
            Page {
                ServerScreen(onBack = { nav.popBackStack() }, onAdded = { server ->
                    nav.popBackStack()
                    pages.folder(server.path, null)
                })
            }
        }
        composable(RENAME) { Page { RenameScreen(onClose = { nav.popBackStack() }) } }
        composable(TRASH) { Page { TrashScreen(work, onBack = { nav.popBackStack() }) } }
        composable(SETTINGS) {
            Page { SettingsScreen(onBack = { nav.popBackStack() }, onOpenLog = { nav.navigate(LOG) { launchSingleTop = true } }) }
        }
        composable(LOG) {
            Page {
                LogViewerScreen(
                    appName = "Kamiro",
                    versionName = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE.toLong(),
                    onBack = { nav.popBackStack() },
                )
            }
        }
    }
    }
    AnimatedVisibility(
        split, Modifier.zIndex(if (sides.previewing == Side.Left) -1f else 0f), enter = fadeIn(tween(QUICK)), exit = fadeOut(tween(QUICK)),
    ) {
        // Kept while another page covers both, and when the phone is turned upright.
        kept.SaveableStateProvider("right") {
            Box(Modifier.fillMaxSize()) {
                OtherSide(
                    work, sides, motion, pages, first = snapshot?.other,
                    ::search, openTrash, openSettings, onLeave = { nav.popBackStack() },
                )
                if (sides.previewing == null) Divide()
            }
        }
    }
    CarryLabel(sides)
    WorkOverlay(
        work,
        folder = path?.takeUnless(ServerPath::isShareList),
        sides = sides,
        pasteBar = picking == null && here?.destination?.route.let { it == HOME || it?.startsWith("folder") == true || it?.startsWith("search") == true },
    )
    }
    }
    // Once: a restart (the dark theme, a turn of the phone) already comes back to the page.
    var there by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val wanted = snapshot.takeIf { !there } ?: return@LaunchedEffect
        there = true
        when (wanted.page) {
            "home", "home-edit" -> Unit
            "disk-usage" -> nav.navigate(usageRoute(wanted.path ?: Storage.home))
            "trash" -> nav.navigate(TRASH)
            "server-add" -> nav.navigate(serverRoute(null))
            "settings" -> nav.navigate(SETTINGS)
            "log" -> nav.navigate(LOG)
            "search" -> nav.navigate(searchRoute(SearchQuery("no")))
            "search-start" -> nav.navigate(searchRoute(SearchQuery()))
            "search-none" -> nav.navigate(searchRoute(SearchQuery("nothing like it")))
            "search-filters" -> nav.navigate(searchRoute(SearchQuery(groups = setOf(KindGroup.Videos, KindGroup.Archives), over = Over.OneMega)))
            "kind-images" -> nav.navigate(searchRoute(SearchQuery(groups = setOf(KindGroup.Images))))
            "preview-pdf" -> nav.navigate(readRoute("${wanted.path}/Book.pdf"))
            "preview-text" -> nav.navigate(readRoute("${wanted.path}/Notes.md"))
            "preview-long" -> nav.navigate(readRoute("${wanted.path}/Long.log"))
            "zip-browse", "zip-extract" -> nav.navigate(zipRoute("${wanted.path}/Trip.zip"))
            "recent" -> nav.navigate(searchRoute(SearchQuery(since = Since.Month)))
            else -> nav.navigate(folderRoute(wanted.path ?: Storage.home))
        }
    }
}

/** Milliseconds the right side takes to come and go. */
private const val QUICK = 150
