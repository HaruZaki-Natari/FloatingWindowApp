package com.haruzakinatari.floatdeck.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.haruzakinatari.floatdeck.FloatDeckApp
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.AppEntry
import com.haruzakinatari.floatdeck.engine.BubbleState
import com.haruzakinatari.floatdeck.engine.Engine
import com.haruzakinatari.floatdeck.engine.LaunchResult
import com.haruzakinatari.floatdeck.engine.Launcher
import com.haruzakinatari.floatdeck.engine.ShizukuState
import com.haruzakinatari.floatdeck.engine.resolveEngine
import com.haruzakinatari.floatdeck.overlay.FloatingService
import com.haruzakinatari.floatdeck.ui.components.AppTile
import com.haruzakinatari.floatdeck.ui.components.BrandMark
import com.haruzakinatari.floatdeck.ui.components.DeckCard
import com.haruzakinatari.floatdeck.ui.components.GradientButton
import com.haruzakinatari.floatdeck.ui.components.IconBadge
import com.haruzakinatari.floatdeck.ui.components.AddressField
import com.haruzakinatari.floatdeck.ui.components.WebShortcutRow
import com.haruzakinatari.floatdeck.ui.components.SearchField
import com.haruzakinatari.floatdeck.ui.components.SectionTitle
import com.haruzakinatari.floatdeck.ui.components.matching
import com.haruzakinatari.floatdeck.ui.theme.DeckColors

@Composable
fun HomeScreen(deck: FloatDeckApp, onOpenSettings: () -> Unit, onOpenEngine: () -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val settings by deck.settings.state.collectAsStateWithLifecycle()
    val apps by deck.apps.apps.collectAsStateWithLifecycle()
    val shizukuState by deck.shizuku.state.collectAsStateWithLifecycle()
    var permissions by remember { mutableStateOf(DevicePermissions.read(context)) }
    var query by rememberSaveable { mutableStateOf("") }

    LifecycleResumeEffect(Unit) {
        deck.shizuku.refresh()
        permissions = DevicePermissions.read(context)
        // Restores the bubble if the system stopped the service while we were away.
        if (permissions.overlay) FloatingService.sync(context)
        onPauseOrDispose { }
    }

    val notificationRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        permissions = DevicePermissions.read(context)
    }

    val engine = resolveEngine(
        choice = settings.engine,
        shizukuReady = shizukuState == ShizukuState.READY,
        systemSupported = permissions.systemFreeform,
        bubblesReady = permissions.bubbles == BubbleState.READY,
    )
    val bubbleOn = settings.bubbleEnabled && permissions.overlay
    val filtered = remember(apps, query) { apps?.matching(query) }
    val pinned = remember(apps, settings.pinned) {
        settings.pinned.mapNotNull { key -> apps?.firstOrNull { it.key == key } }
    }

    fun setBubble(enabled: Boolean) {
        if (enabled && !permissions.overlay) {
            context.openOverlaySettings()
            return
        }
        deck.settings.update { it.copy(bubbleEnabled = enabled) }
        FloatingService.sync(context)
        if (enabled && !permissions.notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun openFloating(app: AppEntry) {
        // The keyboard would otherwise stay on top of the new window.
        focus.clearFocus()
        when (Launcher.openFloating(context, app)) {
            LaunchResult.NEEDS_OVERLAY -> context.openOverlaySettings()
            LaunchResult.NEEDS_ENGINE -> onOpenEngine()
            else -> Unit
        }
    }

    fun openWeb(url: String) {
        focus.clearFocus()
        if (!permissions.overlay) {
            context.openOverlaySettings()
            return
        }
        FloatingService.openWeb(context, url)
    }

    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 78.dp),
            modifier = Modifier
                .fillMaxSize()
                // Shrinks above the keyboard, which scrolls the field being typed in into view.
                .imePadding()
                .testTag("home"),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = insets.calculateTopPadding() + 12.dp,
                bottom = insets.calculateBottomPadding() + 24.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            fullWidth("top") { TopBar(onOpenSettings) }
            fullWidth("hero") { BubbleHero(enabled = bubbleOn, onChange = ::setBubble) }

            fullWidth("setup") {
                Column(
                    Modifier
                        .animateContentSize()
                        .padding(top = 4.dp),
                ) {
                    val needsSetup = !permissions.overlay || engine == null
                    if (needsSetup) SectionTitle(stringResource(R.string.setup_title))
                    if (!permissions.overlay) {
                        SetupRow(
                            icon = R.drawable.ic_layers,
                            title = stringResource(R.string.permission_overlay_title),
                            description = stringResource(R.string.permission_overlay_desc),
                            action = stringResource(R.string.action_allow),
                            tag = "allow-overlay",
                            onClick = { context.openOverlaySettings() },
                        )
                    }
                    if (engine == null) {
                        SetupRow(
                            icon = R.drawable.ic_bolt,
                            title = stringResource(R.string.engine_setup_title),
                            description = stringResource(R.string.engine_setup_desc),
                            action = stringResource(R.string.action_set_up),
                            tag = "setup-engine",
                            onClick = onOpenEngine,
                        )
                    }
                    if (!permissions.notifications && bubbleOn) {
                        SetupRow(
                            icon = R.drawable.ic_info,
                            title = stringResource(R.string.permission_notification_title),
                            description = stringResource(R.string.permission_notification_desc),
                            action = stringResource(R.string.action_allow),
                            tag = "allow-notifications",
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                        )
                    }
                    if (engine != null) EngineRow(engine, onOpenEngine)
                }
            }

            fullWidth("web") {
                Column {
                    SectionTitle(stringResource(R.string.web_title))
                    DeckCard(modifier = Modifier.padding(top = 4.dp)) {
                        Text(
                            stringResource(R.string.web_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = DeckColors.Muted,
                        )
                        Spacer(Modifier.height(8.dp))
                        WebShortcutRow(::openWeb, tagPrefix = "web")
                        Spacer(Modifier.height(8.dp))
                        AddressField(::openWeb, searchProvider = settings.searchProvider)
                    }
                }
            }

            if (pinned.isNotEmpty() && query.isBlank()) {
                fullWidth("pinned-title") { SectionTitle(stringResource(R.string.pinned_title)) }
                items(pinned, key = { "pinned:${it.key}" }) { app ->
                    AppWithMenu(deck, app, isPinned = true, onOpen = ::openFloating)
                }
            }

            fullWidth("all-title") {
                Column {
                    SectionTitle(stringResource(R.string.all_apps_title), trailing = apps?.size?.toString())
                    SearchField(query, { query = it }, Modifier.padding(top = 4.dp, bottom = 6.dp))
                }
            }

            when {
                filtered == null -> fullWidth("loading") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator(color = DeckColors.Primary) }
                }

                filtered.isEmpty() -> fullWidth("empty") {
                    Text(
                        stringResource(R.string.no_apps_found),
                        color = DeckColors.Muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                    )
                }

                else -> items(filtered, key = { it.key }) { app ->
                    AppWithMenu(deck, app, isPinned = app.key in settings.pinned, onOpen = ::openFloating)
                }
            }
        }

        // Keeps content readable when it scrolls under the status bar.
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsTopHeight(WindowInsets.statusBars)
                .background(DeckColors.Background.copy(alpha = 0.92f)),
        )
    }
}

private fun LazyGridScope.fullWidth(key: String, content: @Composable LazyGridItemScope.() -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }, content = content)
}

@Composable
private fun TopBar(onOpenSettings: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrandMark(size = 42.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                color = DeckColors.OnSurface,
            )
            Text(
                stringResource(R.string.home_tagline),
                style = MaterialTheme.typography.bodySmall,
                color = DeckColors.Muted,
            )
        }
        IconButton(onClick = onOpenSettings, modifier = Modifier.testTag("settings")) {
            Icon(
                painterResource(R.drawable.ic_settings),
                contentDescription = stringResource(R.string.settings),
                tint = DeckColors.OnSurface,
            )
        }
    }
}

@Composable
private fun BubbleHero(enabled: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(DeckColors.brandBrush())
            .drawBehind {
                drawCircle(Color.White.copy(alpha = 0.1f), radius = size.height * 0.7f, center = Offset(size.width * 0.92f, size.height * 0.05f))
                drawCircle(Color.White.copy(alpha = 0.08f), radius = size.height * 0.42f, center = Offset(size.width * 0.74f, size.height * 1.05f))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.16f))))
            }
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(R.drawable.ic_logo), contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.weight(1f))
            Switch(
                checked = enabled,
                onCheckedChange = onChange,
                modifier = Modifier.testTag("bubble-switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = DeckColors.Primary,
                    checkedTrackColor = Color.White,
                    checkedBorderColor = Color.White,
                    uncheckedThumbColor = Color.White,
                    uncheckedTrackColor = Color.White.copy(alpha = 0.22f),
                    uncheckedBorderColor = Color.White.copy(alpha = 0.55f),
                ),
            )
        }
        Spacer(Modifier.height(18.dp))
        Text(stringResource(R.string.bubble_title), style = MaterialTheme.typography.headlineSmall, color = Color.White)
        Spacer(Modifier.height(2.dp))
        Text(
            stringResource(if (enabled) R.string.bubble_subtitle_on else R.string.bubble_subtitle_off),
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White.copy(alpha = 0.85f),
        )
    }
}

@Composable
private fun SetupRow(
    icon: Int,
    title: String,
    description: String,
    action: String,
    tag: String,
    onClick: () -> Unit,
) {
    DeckCard(Modifier.padding(top = 8.dp), highlight = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = DeckColors.OnSurface)
                Text(description, style = MaterialTheme.typography.bodySmall, color = DeckColors.Muted)
            }
            Spacer(Modifier.width(10.dp))
            GradientButton(action, onClick, Modifier.testTag(tag))
        }
    }
}

@Composable
private fun EngineRow(engine: Engine, onClick: () -> Unit) {
    val name = when (engine) {
        Engine.SHIZUKU -> stringResource(R.string.engine_name_shizuku)
        Engine.SYSTEM -> stringResource(R.string.engine_name_system)
        Engine.BUBBLES -> stringResource(R.string.engine_name_bubbles)
    }
    DeckCard(
        modifier = Modifier
            .padding(top = 8.dp)
            .testTag("engine-row"),
        onClick = onClick,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val icon = when (engine) {
                Engine.SHIZUKU -> R.drawable.ic_bolt
                Engine.SYSTEM -> R.drawable.ic_layers
                Engine.BUBBLES -> R.drawable.ic_bubble
            }
            IconBadge(icon, tint = DeckColors.Accent)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.engine_ready), style = MaterialTheme.typography.bodySmall, color = DeckColors.Muted)
                Text(name, style = MaterialTheme.typography.titleSmall, color = DeckColors.OnSurface)
                // Bubbles are Android's own; say how to get windows like the web ones.
                if (engine == Engine.BUBBLES) {
                    Text(
                        stringResource(R.string.engine_hint_shizuku),
                        style = MaterialTheme.typography.bodySmall,
                        color = DeckColors.Accent,
                    )
                }
            }
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(DeckColors.Success),
            )
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.engine_status_ready), style = MaterialTheme.typography.labelMedium, color = DeckColors.Success)
            Spacer(Modifier.width(4.dp))
            Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = DeckColors.Muted)
        }
    }
}

@Composable
private fun LazyGridItemScope.AppWithMenu(
    deck: FloatDeckApp,
    app: AppEntry,
    isPinned: Boolean,
    onOpen: (AppEntry) -> Unit,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.animateItem()) {
        AppTile(
            app = app,
            onClick = { onOpen(app) },
            onLongClick = { menu = true },
            modifier = Modifier.testTag("app:${app.packageName}"),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_open_floating)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_layers), null) },
                onClick = {
                    menu = false
                    onOpen(app)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(if (isPinned) R.string.menu_unpin else R.string.menu_pin)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_pin), null) },
                onClick = {
                    menu = false
                    deck.settings.togglePinned(app.key)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_open_normally)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_open_in_new), null) },
                onClick = {
                    menu = false
                    Launcher.openNormally(context, app.component)
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.menu_app_info)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_info), null) },
                onClick = {
                    menu = false
                    Launcher.openAppInfo(context, app.packageName)
                },
            )
        }
    }
}
