package io.github.matguitarist.kamiro.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.matguitarist.kamiro.R
import io.github.matguitarist.kamiro.model.Accent
import io.github.matguitarist.kamiro.model.Look
import io.github.matguitarist.kamiro.model.ThemeChoice
import io.github.matguitarist.kamiro.ui.theme.colorsOf

@get:StringRes
private val ThemeChoice.label: Int
    get() = when (this) {
        ThemeChoice.System -> R.string.theme_system
        ThemeChoice.Light -> R.string.theme_light
        ThemeChoice.Dark -> R.string.theme_dark
    }

@get:StringRes
private val Accent.label: Int
    get() = when (this) {
        Accent.Wallpaper -> R.string.accent_wallpaper
        Accent.Blue -> R.string.accent_blue
        Accent.Indigo -> R.string.accent_indigo
        Accent.Violet -> R.string.accent_violet
        Accent.Pink -> R.string.accent_pink
        Accent.Red -> R.string.accent_red
        Accent.Orange -> R.string.accent_orange
        Accent.Yellow -> R.string.accent_yellow
        Accent.Mint -> R.string.accent_mint
        Accent.Teal -> R.string.accent_teal
        Accent.Graphite -> R.string.accent_graphite
    }

/** Light or dark, and the app's color. Both change the page at once. */
@Composable
fun AppearanceSettings(look: Look, onChange: (Look) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        SectionTitle(stringResource(R.string.theme))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            ThemeChoice.entries.forEachIndexed { at, theme ->
                SegmentedButton(
                    selected = theme == look.theme,
                    onClick = { onChange(look.copy(theme = theme)) },
                    shape = SegmentedButtonDefaults.itemShape(at, ThemeChoice.entries.size),
                    modifier = Modifier.testTag("theme-${theme.name}"),
                ) { Text(stringResource(theme.label), maxLines = 1) }
            }
        }
        SectionTitle(stringResource(R.string.color))
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Accent.entries.chunked(SWATCHES).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { accent ->
                        Box(Modifier.weight(1f), Alignment.Center) {
                            Swatch(accent, accent == look.accent) { onChange(look.copy(accent = accent)) }
                        }
                    }
                    // A short last row keeps its colors under the ones above.
                    if (row.size < SWATCHES) Spacer(Modifier.weight((SWATCHES - row.size).toFloat()))
                }
            }
        }
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(look.accent.label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private const val SWATCHES = 6

@Composable
private fun Swatch(accent: Accent, chosen: Boolean, onClick: () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val colors = remember(accent, dark) {
        when {
            accent != Accent.Wallpaper -> colorsOf(accent, dark)
            dark -> dynamicDarkColorScheme(context)
            else -> dynamicLightColorScheme(context)
        }
    }
    val name = stringResource(accent.label)
    Box(
        Modifier
            .size(52.dp)
            .clip(CircleShape)
            .selectable(chosen, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name }
            .testTag("accent-${accent.name}")
            .then(if (chosen) Modifier.border(3.dp, colors.primary, CircleShape) else Modifier)
            .padding(7.dp)
            .background(colors.primary, CircleShape),
        Alignment.Center,
    ) {
        val icon = if (chosen) Icons.Outlined.Check else if (accent == Accent.Wallpaper) Icons.Outlined.Wallpaper else null
        if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint = colors.onPrimary)
    }
}
