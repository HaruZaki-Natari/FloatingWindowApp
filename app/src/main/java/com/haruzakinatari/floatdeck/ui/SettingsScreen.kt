package com.haruzakinatari.floatdeck.ui

import android.widget.Toast
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import com.haruzakinatari.floatdeck.data.BackupFiles
import com.haruzakinatari.floatdeck.data.BrowserStore
import com.haruzakinatari.floatdeck.data.UserBackup
import com.haruzakinatari.floatdeck.data.BubbleStyle
import com.haruzakinatari.floatdeck.data.BubbleLongPress
import com.haruzakinatari.floatdeck.data.MascotStyle
import com.haruzakinatari.floatdeck.data.BubbleSize
import com.haruzakinatari.floatdeck.data.DeckSettings
import com.haruzakinatari.floatdeck.data.EngineChoice
import com.haruzakinatari.floatdeck.data.WindowSize
import com.haruzakinatari.floatdeck.data.SearchProvider
import com.haruzakinatari.floatdeck.overlay.FloatingService
import com.haruzakinatari.floatdeck.ui.components.DeckCard
import com.haruzakinatari.floatdeck.ui.components.IconBadge
import com.haruzakinatari.floatdeck.ui.components.PillSelector
import com.haruzakinatari.floatdeck.ui.components.ScreenHeader
import com.haruzakinatari.floatdeck.ui.components.SectionTitle
import com.haruzakinatari.floatdeck.ui.theme.DeckColors
import com.haruzakinatari.floatdeck.ui.theme.DeckThemeId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(deck: FloatDeckApp, onBack: () -> Unit, onOpenEngine: () -> Unit) {
    val context = LocalContext.current
    val settings by deck.settings.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var confirmRestore by remember { mutableStateOf(false) }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val current = deck.settings.current
            val bookmarks = BrowserStore(context).bookmarks()
            scope.launch {
                val success = withContext(Dispatchers.IO) {
                    runCatching {
                        val content = UserBackup.encode(current, bookmarks)
                        UserBackup.decode(content, current) // Never report success for an unreadable backup.
                        BackupFiles.write(context.contentResolver, uri, content)
                    }.isSuccess
                }
                Toast.makeText(context, if (success) R.string.backup_export_success else R.string.backup_error, Toast.LENGTH_LONG).show()
            }
        }
    }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val current = deck.settings.current
            scope.launch {
                val snapshot = withContext(Dispatchers.IO) {
                    runCatching { UserBackup.decode(BackupFiles.read(context.contentResolver, uri), current) }.getOrNull()
                }
                if (snapshot == null) {
                    Toast.makeText(context, R.string.backup_error, Toast.LENGTH_LONG).show()
                } else {
                    // Preserve the live bubble state even if it changed while the document was read.
                    deck.settings.update { snapshot.settings.copy(bubbleEnabled = it.bubbleEnabled) }
                    BrowserStore(context).replaceBookmarks(snapshot.bookmarks)
                    if (FloatingService.isRunning) FloatingService.sync(context)
                    Toast.makeText(context, R.string.backup_import_success, Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text(stringResource(R.string.backup_restore_title)) },
            text = { Text(stringResource(R.string.backup_restore_confirm)) },
            confirmButton = {
                TextButton(onClick = { confirmRestore = false; importBackup.launch(arrayOf("application/json", "text/plain")) }) {
                    Text(stringResource(R.string.backup_import))
                }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }

    fun update(transform: (DeckSettings) -> DeckSettings) {
        deck.settings.update(transform)
        if (FloatingService.isRunning) FloatingService.sync(context)
    }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("settings-screen"),
    ) {
        ScreenHeader(stringResource(R.string.settings), onBack)

        SectionTitle(stringResource(R.string.section_theme))
        DeckCard {
            ThemePicker(settings.theme) { theme -> update { it.copy(theme = theme) } }
            Divider()
            SettingSwitch(stringResource(R.string.celestial_background), stringResource(R.string.celestial_background_desc),
                settings.celestialBackground) { value -> update { it.copy(celestialBackground = value) } }
            Divider()
            SettingSwitch(stringResource(R.string.reduced_motion), stringResource(R.string.reduced_motion_desc),
                settings.reducedMotion) { value -> update { it.copy(reducedMotion = value) } }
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
            Text(stringResource(R.string.background_info), style = MaterialTheme.typography.bodySmall, color = DeckColors.Muted)
            Divider()
            SettingSwitch(stringResource(R.string.remember_web_bounds), null, settings.rememberWebBounds) { value ->
                update { it.copy(rememberWebBounds = value) }
            }
            Divider()
            SettingSwitch(stringResource(R.string.remember_app_bounds), stringResource(R.string.remember_app_bounds_desc), settings.rememberAppBounds) { value ->
                update { it.copy(rememberAppBounds = value) }
            }
            Divider()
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

        SectionTitle(stringResource(R.string.browser_settings))
        DeckCard {
            Label(stringResource(R.string.browser_search_provider), stringResource(R.string.browser_search_provider_desc))
            SearchProvider.entries.chunked(2).forEach { providers ->
                PillSelector(
                    options = providers,
                    selected = settings.searchProvider,
                    label = { when (it) {
                        SearchProvider.GOOGLE -> "Google"
                        SearchProvider.DUCKDUCKGO -> "DuckDuckGo"
                        SearchProvider.BRAVE -> "Brave"
                        SearchProvider.BING -> "Bing"
                        SearchProvider.STARTPAGE -> "Startpage"
                    } },
                    onSelect = { provider -> update { it.copy(searchProvider = provider) } },
                )
            }
            Divider()
            SettingSwitch(stringResource(R.string.browser_record_history), stringResource(R.string.browser_record_history_desc),
                settings.recordBrowserHistory) { value -> update { it.copy(recordBrowserHistory = value) } }
            Divider()
            SettingSwitch(stringResource(R.string.browser_block_ads), stringResource(R.string.browser_block_ads_desc),
                settings.blockAds) { value -> update { it.copy(blockAds = value) } }
        }

        SectionTitle(stringResource(R.string.section_bubble))
        DeckCard {
            Label(stringResource(R.string.bubble_appearance))
            PillSelector(
                options = BubbleStyle.entries,
                selected = settings.bubbleStyle,
                label = { stringResource(when (it) {
                    BubbleStyle.CLASSIC -> R.string.bubble_style_classic
                    BubbleStyle.CAT -> R.string.mascot_cat
                    BubbleStyle.BUNNY -> R.string.mascot_bunny
                }) },
                onSelect = { style -> update { it.copy(bubbleStyle = style) } },
            )
            Divider()
            Label(stringResource(R.string.bubble_hold), stringResource(R.string.bubble_hold_desc))
            PillSelector(
                options = BubbleLongPress.entries,
                selected = settings.bubbleLongPress,
                label = { stringResource(if (it == BubbleLongPress.NONE) R.string.bubble_hold_none else R.string.web_translate) },
                onSelect = { action -> update { it.copy(bubbleLongPress = action) } },
            )
            Divider()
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

        SectionTitle(stringResource(R.string.mascot_section))
        DeckCard {
            SettingSwitch(stringResource(R.string.mascot_enabled), stringResource(R.string.mascot_enabled_desc), settings.mascotEnabled) { enabled ->
                if (enabled && !Settings.canDrawOverlays(context)) {
                    context.openOverlaySettings()
                } else {
                    deck.settings.update { it.copy(mascotEnabled = enabled) }
                    FloatingService.sync(context)
                }
            }
            Divider()
            Label(stringResource(R.string.mascot_appearance))
            PillSelector(
                options = MascotStyle.entries,
                selected = settings.mascotStyle,
                label = { stringResource(if (it == MascotStyle.CAT) R.string.mascot_cat else R.string.mascot_bunny) },
                onSelect = { style -> update { it.copy(mascotStyle = style) } },
            )
            Divider()
            Label(stringResource(R.string.mascot_size))
            PillSelector(
                options = BubbleSize.entries,
                selected = settings.mascotSize,
                label = { stringResource(when (it) {
                    BubbleSize.SMALL -> R.string.size_small
                    BubbleSize.MEDIUM -> R.string.size_medium
                    BubbleSize.LARGE -> R.string.size_large
                }) },
                onSelect = { size -> update { it.copy(mascotSize = size) } },
            )
            Divider()
            SettingSwitch(stringResource(R.string.mascot_walk), stringResource(R.string.mascot_walk_desc), settings.mascotWalk) { value ->
                update { it.copy(mascotWalk = value) }
            }
            Divider()
            Text(stringResource(R.string.mascot_translation_limit), style = MaterialTheme.typography.bodySmall, color = DeckColors.Muted)
        }

        SectionTitle(stringResource(R.string.backup_title))
        DeckCard {
            Text(stringResource(R.string.backup_description), style = MaterialTheme.typography.bodySmall, color = DeckColors.Muted)
            Row {
                TextButton(onClick = { exportBackup.launch("FloatDeck-backup.json") }) {
                    Text(stringResource(R.string.backup_export))
                }
                TextButton(onClick = { confirmRestore = true }) {
                    Text(stringResource(R.string.backup_import))
                }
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

@Composable
private fun SettingSwitch(title: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = DeckColors.OnSurface)
            if (description != null) Text(description, style = MaterialTheme.typography.bodySmall, color = DeckColors.Muted)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
