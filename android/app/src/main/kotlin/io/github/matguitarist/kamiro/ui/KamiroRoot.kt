package io.github.matguitarist.kamiro.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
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

private const val HOME = "home"
private const val SETTINGS = "settings"
private const val LOG = "log"
private const val TRASH = "trash"

private fun folderRoute(path: String, show: String? = null) =
    "folder?path=${Uri.encode(path)}" + if (show == null) "" else "&show=${Uri.encode(show)}"

/** The page that asks for access while it's off, then the app's screens. */
@Composable
fun KamiroRoot(snapshot: Snapshot?) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(Storage.isOpen()) }
    var asked by rememberSaveable { mutableStateOf(false) }
    // Asked again each time Kamiro comes back: the switch lives in Android's settings.
    LifecycleResumeEffect(Unit) {
        open = Storage.isOpen()
        onPauseOrDispose { }
    }
    Surface(
        Modifier.fillMaxSize().semantics { testTagsAsResourceId = true },
        color = MaterialTheme.colorScheme.surface,
    ) {
        if (!open || snapshot?.page == "access") {
            AccessScreen(stillOff = asked, onAllow = {
                asked = true
                context.startActivity(Storage.accessSettings(context))
            })
        } else {
            Screens(snapshot)
        }
    }
}

@Composable
private fun Screens(snapshot: Snapshot?) {
    val nav = rememberNavController()
    val still = rememberReduceMotion()
    val work = (LocalContext.current.applicationContext as KamiroApp).work
    val here by nav.currentBackStackEntryAsState()
    CompositionLocalProvider(LocalBars provides remember { BottomBars() }) {
    Box {
    NavHost(
        navController = nav,
        startDestination = HOME,
        enterTransition = {
            if (still) fadeIn() else slideInHorizontally(tween(MOVE)) { it / 4 } + fadeIn(tween(MOVE))
        },
        exitTransition = {
            if (still) fadeOut() else slideOutHorizontally(tween(MOVE)) { -it / 8 } + fadeOut(tween(MOVE))
        },
        popEnterTransition = {
            if (still) fadeIn() else slideInHorizontally(tween(MOVE)) { -it / 8 } + fadeIn(tween(MOVE))
        },
        // The back gesture drags this one along: the folder shrinks away and the one before shows behind it.
        popExitTransition = {
            if (still) fadeOut() else slideOutHorizontally(tween(MOVE)) { it / 3 } + scaleOut(tween(MOVE), 0.9f) + fadeOut(tween(MOVE / 2, MOVE / 2))
        },
    ) {
        composable(HOME) {
            Page {
                HomeScreen(
                    work,
                    onOpenFolder = { nav.navigate(folderRoute(it)) },
                    onOpenTrash = { nav.navigate(TRASH) { launchSingleTop = true } },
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
                    onOpenFolder = { path, show -> nav.navigate(folderRoute(path, show)) },
                )
            }
        }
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
        pasteBar = here?.destination?.route.let { it == HOME || it?.startsWith("folder") == true },
    )
    }
    }
    // Once: a restart (the dark theme, a turn of the phone) already comes back to the page.
    var there by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val wanted = snapshot.takeIf { !there } ?: return@LaunchedEffect
        there = true
        when (wanted.page) {
            "home" -> Unit
            "trash" -> nav.navigate(TRASH)
            "settings" -> nav.navigate(SETTINGS)
            "log" -> nav.navigate(LOG)
            else -> nav.navigate(folderRoute(wanted.path ?: Storage.home))
        }
    }
}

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
                    shadowElevation = 16.dp.toPx() * lifted
                }
            }
            .drawWithContent {
                drawContent()
                if (away > 0f) drawRoundRect(edge, cornerRadius = CornerRadius(CORNER.toPx()), style = Stroke(1.dp.toPx() * 2))
            },
    ) { content() }
}

private const val MOVE = 300
private val CORNER = 28.dp
