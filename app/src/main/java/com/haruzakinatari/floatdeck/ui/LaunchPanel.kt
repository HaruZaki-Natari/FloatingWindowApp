package com.haruzakinatari.floatdeck.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.haruzakinatari.floatdeck.FloatDeckApp
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.AppEntry
import com.haruzakinatari.floatdeck.ui.components.AppTile
import com.haruzakinatari.floatdeck.ui.components.BrandMark
import com.haruzakinatari.floatdeck.ui.components.QuietButton
import com.haruzakinatari.floatdeck.ui.components.SearchField
import com.haruzakinatari.floatdeck.ui.components.WebShortcutRow
import com.haruzakinatari.floatdeck.ui.components.SectionTitle
import com.haruzakinatari.floatdeck.ui.components.matching
import com.haruzakinatari.floatdeck.ui.theme.DeckColors

data class OpenWindow(val key: String, val title: String, val minimized: Boolean)

/** Full screen overlay with a card of apps; tapping outside closes it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LaunchPanel(
    deck: FloatDeckApp,
    dismissing: Boolean,
    onDismiss: () -> Unit,
    onLaunch: (AppEntry) -> Unit,
    onOpenWeb: (String) -> Unit,
    onOpenDeck: () -> Unit,
    onScreenTranslate: () -> Unit,
    openWindows: List<OpenWindow>,
    onOpenWindow: (String) -> Unit,
    onMinimizeAll: () -> Unit,
    onRestoreAll: () -> Unit,
    onCloseAll: () -> Unit,
) {
    val settings by deck.settings.state.collectAsStateWithLifecycle()
    val apps by deck.apps.apps.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var confirmClose by remember { mutableStateOf(false) }
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val progress by animateFloatAsState(
        targetValue = if (appeared && !dismissing) 1f else 0f,
        animationSpec = if (dismissing) tween<Float>(160) else spring<Float>(dampingRatio = 0.78f, stiffness = 420f),
        label = "panel",
    )
    val filtered = remember(apps, query) { apps.orEmpty().matching(query) }
    val pinned = remember(apps, settings.pinned) {
        settings.pinned.mapNotNull { key -> apps?.firstOrNull { it.key == key } }
    }
    val shape = RoundedCornerShape(28.dp)

    Box(
        Modifier
            .fillMaxSize()
            .semantics { testTagsAsResourceId = true }
            .background(Color.Black.copy(alpha = 0.5f * progress.coerceIn(0f, 1f)))
            .pointerInput(Unit) { detectTapGestures { onDismiss() } },
    ) {
        Column(
            Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(start = 14.dp, end = 14.dp, top = 28.dp)
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.72f)
                .graphicsLayer {
                    alpha = progress.coerceIn(0f, 1f)
                    val scale = 0.9f + 0.1f * progress
                    scaleX = scale
                    scaleY = scale
                    translationY = (1f - progress) * 60f
                }
                .clip(shape)
                .background(DeckColors.Surface.copy(alpha = 0.97f))
                .border(1.dp, DeckColors.Outline, shape)
                // Taps on the card itself must not reach the scrim.
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(horizontal = 14.dp, vertical = 14.dp)
                .testTag("panel"),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(size = 34.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    stringResource(R.string.panel_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = DeckColors.OnSurface,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("panel-close")) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.action_close),
                        tint = DeckColors.Muted,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            SearchField(query, { query = it })
            Spacer(Modifier.height(6.dp))
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 74.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 8.dp),
            ) {
                if (query.isBlank() && openWindows.isNotEmpty()) {
                    item(key = "open-windows", span = { GridItemSpan(maxLineSpan) }) {
                        Column {
                            SectionTitle(stringResource(R.string.panel_open_windows))
                            Row {
                                TextButton(onClick = onMinimizeAll) { Text(stringResource(R.string.panel_minimize_all)) }
                                TextButton(onClick = onRestoreAll) { Text(stringResource(R.string.panel_restore_all)) }
                            }
                            if (confirmClose) {
                                Text(stringResource(R.string.panel_close_all_confirm),
                                    color = DeckColors.Muted, style = MaterialTheme.typography.bodySmall)
                                Row {
                                    TextButton(onClick = { confirmClose = false; onCloseAll() }) { Text(stringResource(R.string.action_close)) }
                                    TextButton(onClick = { confirmClose = false }) { Text(stringResource(android.R.string.cancel)) }
                                }
                            } else {
                                TextButton(onClick = { confirmClose = true }) { Text(stringResource(R.string.panel_close_all)) }
                            }
                            openWindows.forEach { window ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { onOpenWindow(window.key) }
                                        .padding(horizontal = 8.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(window.title, Modifier.weight(1f), maxLines = 1,
                                        color = DeckColors.OnSurface, style = MaterialTheme.typography.bodyMedium)
                                    if (window.minimized) Text(stringResource(R.string.panel_minimized),
                                        color = DeckColors.Muted, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
                if (query.isBlank()) {
                    item(key = "web", span = { GridItemSpan(maxLineSpan) }) {
                        WebShortcutRow(onOpenWeb, tagPrefix = "panel-web")
                    }
                }
                if (pinned.isNotEmpty() && query.isBlank()) {
                    item(key = "pinned-title", span = { GridItemSpan(maxLineSpan) }) {
                        SectionTitle(stringResource(R.string.pinned_title))
                    }
                    items(pinned, key = { "pinned:${it.key}" }) { app ->
                        AppTile(app, { onLaunch(app) }, Modifier.testTag("panel-app:${app.packageName}"))
                    }
                    item(key = "all-title", span = { GridItemSpan(maxLineSpan) }) {
                        SectionTitle(stringResource(R.string.all_apps_title))
                    }
                }
                items(filtered, key = { it.key }) { app ->
                    AppTile(app, { onLaunch(app) }, Modifier.testTag("panel-app:${app.packageName}"))
                }
            }
            TextButton(onClick = onScreenTranslate, modifier = Modifier.fillMaxWidth().testTag("screen-translate")) {
                Text(stringResource(R.string.screen_translate_action))
            }
            QuietButton(
                stringResource(R.string.panel_manage),
                onOpenDeck,
                Modifier
                    .fillMaxWidth()
                    .testTag("panel-manage"),
            )
        }
    }
}
