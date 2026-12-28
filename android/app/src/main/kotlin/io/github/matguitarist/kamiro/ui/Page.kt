package io.github.matguitarist.kamiro.ui

import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedContentTransitionScope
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/**
 * Android's own motion between pages: the one you leave shrinks to a card, over the one before, and fades at the end. The
 * back gesture drives it; opening is the same the other way around. Nothing slides. [side] is the half the page is on.
 */
class Motion(private val still: Boolean) {
    fun open(side: Side?): EnterTransition =
        if (still) fadeIn() else scaleIn(tween(MOVE, easing = SYSTEM), SMALL, side.middle) + fadeIn(tween(FADE, easing = LinearEasing))

    fun stay(pages: AnimatedContentTransitionScope<*>): ExitTransition =
        if (still) fadeOut() else with(pages) { ExitTransition.KeepUntilTransitionsFinished }

    fun comeBack(): EnterTransition = if (still) fadeIn() else EnterTransition.None

    fun leave(side: Side?): ExitTransition =
        if (still) fadeOut() else scaleOut(tween(MOVE, easing = SYSTEM), SMALL, side.middle) + fadeOut(tween(LAST, MOVE - LAST, LinearEasing))

    private val Side?.middle: TransformOrigin
        get() = when (this) {
            null -> TransformOrigin.Center
            Side.Left -> TransformOrigin(0.25f, 0.5f)
            Side.Right -> TransformOrigin(0.75f, 0.5f)
        }
}

/** A screen that gets a card's edge while it moves, so it stands out from the one behind it. */
@Composable
fun AnimatedContentScope.Page(content: @Composable () -> Unit) = Box(Modifier.fillMaxSize().card(this)) { content() }

/** The card alone, for a page whose previews go past it. With [half], it keeps to its side of the screen. */
@Composable
fun AnimatedContentScope.pageFrame(half: Half?): Modifier =
    if (half == null) Modifier.fillMaxSize().card(this) else Modifier.fillMaxSize().halfOf(half.side).card(this).asSide(half)

@Composable
private fun Modifier.card(page: AnimatedContentScope): Modifier {
    val away by page.transition.animateFloat(label = "edge") { if (it == EnterExitState.Visible) 0f else 1f }
    val edge = MaterialTheme.colorScheme.outlineVariant
    return graphicsLayer {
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
        .background(MaterialTheme.colorScheme.surface)
}

// The sizes and the curve of developer.android.com/design/ui/mobile/guides/patterns/predictive-back.
private const val MOVE = 300
private const val FADE = MOVE * 35 / 100
/** Late, so a finger that goes far doesn't leave two pages showing through each other. */
private const val LAST = MOVE / 5
private const val SMALL = 0.9f
private val SYSTEM = CubicBezierEasing(0.1f, 0.1f, 0f, 1f)
private val CORNER = 28.dp
