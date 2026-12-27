package io.github.matguitarist.kamiro.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.matguitarist.androidlib.log.LogViewerScreen
import io.github.matguitarist.androidlib.shell.rememberReduceMotion
import io.github.matguitarist.kamiro.BuildConfig
import io.github.matguitarist.kamiro.KamiroApp
import io.github.matguitarist.kamiro.data.Storage
import io.github.matguitarist.kamiro.model.KindGroup
import io.github.matguitarist.kamiro.model.Over
import io.github.matguitarist.kamiro.model.SearchQuery
import io.github.matguitarist.kamiro.model.Since

private const val HOME = "home"
private const val SETTINGS = "settings"
private const val LOG = "log"
private const val TRASH = "trash"
private const val RENAME = "rename"

private fun folderRoute(path: String, show: String? = null) =
    "folder?path=${Uri.encode(path)}" + if (show == null) "" else "&show=${Uri.encode(show)}"

private fun readRoute(path: String) = "read?file=${Uri.encode(path)}"

private fun usageRoute(path: String) = "usage?path=${Uri.encode(path)}"

private fun zipRoute(path: String, inside: String = "") = "zip?file=${Uri.encode(path)}&inside=${Uri.encode(inside)}"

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
        )
    }
    CompositionLocalProvider(LocalBars provides remember { BottomBars() }) {
    Box {
    NavHost(
        navController = nav,
        startDestination = HOME,
        // Android's own motion between pages: the one you leave shrinks to a card, over the one before, and fades at the
        // end. The back gesture drives it; opening is the same the other way around. Nothing slides.
        enterTransition = { if (still) fadeIn() else scaleIn(tween(MOVE, easing = SYSTEM), SMALL) + fadeIn(tween(FADE, easing = LinearEasing)) },
        exitTransition = { if (still) fadeOut() else ExitTransition.KeepUntilTransitionsFinished },
        popEnterTransition = { if (still) fadeIn() else EnterTransition.None },
        popExitTransition = { if (still) fadeOut() else shrinkAway() },
        // Without these two, the gesture gets Navigation's own motion, not the one of the back arrow.
        predictivePopEnterTransition = { if (still) fadeIn() else EnterTransition.None },
        predictivePopExitTransition = { if (still) fadeOut() else shrinkAway() },
    ) {
        composable(HOME) {
            Page {
                HomeScreen(
                    work,
                    pages,
                    page = snapshot?.page,
                    onSearch = { nav.navigate(searchRoute(it)) { launchSingleTop = true } },
                    onOpenTrash = { nav.navigate(TRASH) { launchSingleTop = true } },
                    onClose = onClose,
                    onOpenSettings = { nav.navigate(SETTINGS) { launchSingleTop = true } },
                )
            }
        }
        composable(
            "folder?path={path}&show={show}",
            arguments = listOf(
                navArgument("path") { type = NavType.StringType },
                navArgument("show") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { entry ->
            Page {
                FolderScreen(
                    show = entry.arguments?.getString("show"),
                    page = snapshot?.page,
                    onBack = { nav.popBackStack() },
                    pages = pages,
                    onSearch = { nav.navigate(searchRoute(it)) },
                )
            }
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
            Page { UsageScreen(pages, onBack = { nav.popBackStack() }, onOpenTrash = { nav.navigate(TRASH) { launchSingleTop = true } }) }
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
    WorkOverlay(
        work,
        folder = here?.arguments?.getString("path"),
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

private fun shrinkAway() =
    scaleOut(tween(MOVE, easing = SYSTEM), SMALL) + fadeOut(tween(LAST, MOVE - LAST, LinearEasing))

/** A screen that gets a card's edge while it moves, so it stands out from the one behind it. */
@Composable
private fun AnimatedContentScope.Page(content: @Composable () -> Unit) {
    val away by transition.animateFloat(label = "edge") { if (it == EnterExitState.Visible) 0f else 1f }
    val edge = MaterialTheme.colorScheme.outlineVariant
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                // Full corners right from the start of the gesture.
                val lifted = (away * 8).coerceAtMost(1f)
                if (lifted > 0f) {
                    shape = RoundedCornerShape(CORNER * lifted)
                    clip = true
                }
            }
            .drawWithContent {
                drawContent()
                if (away > 0f) drawRoundRect(edge, cornerRadius = CornerRadius(CORNER.toPx()), style = Stroke(1.dp.toPx() * 2))
            }
            .background(MaterialTheme.colorScheme.surface),
    ) { content() }
}

// The sizes and the curve of developer.android.com/design/ui/mobile/guides/patterns/predictive-back.
private const val MOVE = 300
private const val FADE = MOVE * 35 / 100
/** Late, so a finger that goes far doesn't leave two pages showing through each other. */
private const val LAST = MOVE / 5
private const val SMALL = 0.9f
private val SYSTEM = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)
private val CORNER = 28.dp
