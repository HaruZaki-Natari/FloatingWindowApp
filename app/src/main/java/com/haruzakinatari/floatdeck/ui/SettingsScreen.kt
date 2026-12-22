package com.haruzakinatari.floatdeck.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.haruzakinatari.floatdeck.BuildConfig
import com.haruzakinatari.floatdeck.FloatDeckApp
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.BubbleSize
import com.haruzakinatari.floatdeck.data.DeckSettings
import com.haruzakinatari.floatdeck.data.EngineChoice
import com.haruzakinatari.floatdeck.data.WindowSize
import com.haruzakinatari.floatdeck.overlay.FloatingService
import com.haruzakinatari.floatdeck.ui.components.DeckCard
import com.haruzakinatari.floatdeck.ui.components.IconBadge
import com.haruzakinatari.floatdeck.ui.components.PillSelector
import com.haruzakinatari.floatdeck.ui.components.ScreenHeader
import com.haruzakinatari.floatdeck.ui.components.SectionTitle
import com.haruzakinatari.floatdeck.ui.theme.DeckColors
import com.haruzakinatari.floatdeck.ui.theme.DeckThemeId

@Composable
fun SettingsScreen(deck: FloatDeckApp, onBack: () -> Unit, onOpenEngine: () -> Unit) {
    val context = LocalContext.current
    val settings by deck.settings.state.collectAsStateWithLifecycle()

    fun update(transform: (DeckSettings) -> DeckSettings) {
        deck.settings.update(transform)
        if (FloatingService.isRunning) FloatingService.sync(context)
    }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        ScreenHeader(stringResource(R.string.settings), onBack)

        SectionTitle(stringResource(R.string.section_theme))
        DeckCard {
            ThemePicker(settings.theme) { theme -> update { it.copy(theme = theme) } }
        }

        SectionTitle(stringResource(R.string.section_engine))
        DeckCard(onClick = onOpenEngine, modifier = Modifier.testTag("engine-link")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(R.drawable.ic_bolt)
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(
                        when (settings.engine) {
                            EngineChoice.AUTO -> R.string.engine_auto
                            EngineChoice.SHIZUKU -> R.string.engine_name_shizuku
                            EngineChoice.SYSTEM -> R.string.engine_name_system
                            EngineChoice.BUBBLES -> R.string.engine_name_bubbles
                        },
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    color = DeckColors.OnSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(stringResource(R.string.action_change), style = MaterialTheme.typography.labelLarge, color = DeckColors.Primary)
                Icon(painterResource(R.drawable.ic_chevron), null, tint = DeckColors.Primary)
            }
        }

        SectionTitle(stringResource(R.string.section_windows))
        DeckCard {
            Label(stringResource(R.string.window_size))
            PillSelector(
                options = WindowSize.entries,
                selected = settings.windowSize,
                label = {
                    stringResource(
                        when (it) {
                            WindowSize.COMPACT -> R.string.size_compact
                            WindowSize.MEDIUM -> R.string.size_medium
                            WindowSize.LARGE -> R.string.size_large
                        },
                    )
                },
                onSelect = { size -> update { it.copy(windowSize = size) } },
            )
            Divider()
            Label(stringResource(R.string.content_scale), stringResource(R.string.content_scale_desc))
            PillSelector(
                options = listOf(0.7f, 0.85f, 1f),
                selected = settings.contentScale,
                label = { "${(it * 100).toInt()}%" },
                onSelect = { scale -> update { it.copy(contentScale = scale) } },
            )
        }

        SectionTitle(stringResource(R.string.section_bubble))
        DeckCard {
            Label(stringResource(R.string.bubble_size))
            PillSelector(
                options = BubbleSize.entries,
                selected = settings.bubbleSize,
                label = {
                    stringResource(
                        when (it) {
                            BubbleSize.SMALL -> R.string.size_small
                            BubbleSize.MEDIUM -> R.string.size_medium
                            BubbleSize.LARGE -> R.string.size_large
                        },
                    )
                },
                onSelect = { size -> update { it.copy(bubbleSize = size) } },
            )
            Divider()
            Label(stringResource(R.string.bubble_opacity))
            PillSelector(
                options = listOf(0.4f, 0.65f, 1f),
                selected = settings.bubbleIdleAlpha,
                label = { "${(it * 100).toInt()}%" },
                onSelect = { alpha -> update { it.copy(bubbleIdleAlpha = alpha) } },
            )
            Divider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.start_on_boot),
                    style = MaterialTheme.typography.titleSmall,
                    color = DeckColors.OnSurface,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = settings.startOnBoot,
                    onCheckedChange = { value -> update { it.copy(startOnBoot = value) } },
                    modifier = Modifier.testTag("start-on-boot"),
                )
            }
        }

        SectionTitle(stringResource(R.string.section_about))
        DeckCard {
            Row(Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.about_version),
                    style = MaterialTheme.typography.titleSmall,
                    color = DeckColors.OnSurface,
                    modifier = Modifier.weight(1f),
                )
                Text("v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium, color = DeckColors.Muted)
            }
            Divider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.about_source),
                    style = MaterialTheme.typography.titleSmall,
                    color = DeckColors.Primary,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("releases"),
                )
                androidx.compose.material3.IconButton(onClick = { context.openUrl(RELEASES_URL) }) {
                    Icon(painterResource(R.drawable.ic_open_in_new), stringResource(R.string.about_source), tint = DeckColors.Primary)
                }
            }
            Text(stringResource(R.string.about_licenses), style = MaterialTheme.typography.bodySmall, color = DeckColors.Muted)
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** A swatch per theme: its gradient around its background colour. */
@Composable
private fun ThemePicker(selected: DeckThemeId, onSelect: (DeckThemeId) -> Unit) {
    DeckThemeId.entries.chunked(4).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { theme ->
                val palette = theme.palette
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { onSelect(theme) }
                        .testTag("theme:${theme.name.lowercase()}")
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .border(2.dp, if (theme == selected) DeckColors.Primary else Color.Transparent, CircleShape)
                            .padding(5.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(palette.brand)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(palette.background),
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(theme.label),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (theme == selected) DeckColors.OnSurface else DeckColors.Muted,
                        maxLines = 1,
                    )
                }
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Label(title: String, description: String? = null) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = DeckColors.OnSurface)
    if (description != null) {
        Text(description, style = MaterialTheme.typography.bodySmall, color = DeckColors.Muted)
    }
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun Divider() {
    HorizontalDivider(Modifier.padding(vertical = 14.dp), color = DeckColors.Outline)
}
