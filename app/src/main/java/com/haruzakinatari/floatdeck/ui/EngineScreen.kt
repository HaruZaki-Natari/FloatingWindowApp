package com.haruzakinatari.floatdeck.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.haruzakinatari.floatdeck.FloatDeckApp
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.EngineChoice
import com.haruzakinatari.floatdeck.engine.BubbleState
import com.haruzakinatari.floatdeck.engine.ShizukuState
import com.haruzakinatari.floatdeck.ui.components.DeckCard
import com.haruzakinatari.floatdeck.ui.components.GradientButton
import com.haruzakinatari.floatdeck.ui.components.IconBadge
import com.haruzakinatari.floatdeck.ui.components.QuietButton
import com.haruzakinatari.floatdeck.ui.components.ScreenHeader
import com.haruzakinatari.floatdeck.ui.components.SectionTitle
import com.haruzakinatari.floatdeck.ui.theme.DeckColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun EngineScreen(deck: FloatDeckApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by deck.settings.state.collectAsStateWithLifecycle()
    val shizuku by deck.shizuku.state.collectAsStateWithLifecycle()
    var permissions by remember { mutableStateOf(DevicePermissions.read(context)) }
    val rebootMessage = stringResource(R.string.freeform_enabled_reboot)

    LifecycleResumeEffect(Unit) {
        deck.shizuku.refresh()
        permissions = DevicePermissions.read(context)
        onPauseOrDispose { }
    }

    val notificationRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissions = DevicePermissions.read(context)
        // Once refused for good Android stops asking, and only its settings screen can change it.
        if (!granted) context.openNotificationSettings()
    }

    fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !permissions.notifications) {
            notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            context.openNotificationSettings()
        }
    }

    fun enableFreeform() {
        scope.launch {
            val error = try {
                val shell = deck.shizuku.shell()
                withContext(Dispatchers.IO) { shell.enableFreeformSettings() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message.orEmpty()
            }
            val message = error.ifEmpty { rebootMessage }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            permissions = DevicePermissions.read(context)
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("engine-screen"),
    ) {
        ScreenHeader(stringResource(R.string.sheet_title), onBack)

        val bubbles = permissions.bubbles
        val anyReady = shizuku == ShizukuState.READY || bubbles == BubbleState.READY || permissions.systemFreeform
        BubblesCard(
            state = bubbles,
            highlight = !anyReady && bubbles != BubbleState.UNSUPPORTED,
            onAllowNotifications = ::allowNotifications,
            onBubbleSettings = { context.openBubbleSettings() },
        )

        Spacer(Modifier.height(12.dp))

        DeckCard(highlight = !anyReady && bubbles == BubbleState.UNSUPPORTED) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(R.drawable.ic_bolt)
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.engine_name_shizuku),
                    style = MaterialTheme.typography.titleMedium,
                    color = DeckColors.OnSurface,
                    modifier = Modifier.weight(1f),
                )
                Badge(stringResource(R.string.sheet_shizuku_badge))
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.sheet_shizuku_desc), style = MaterialTheme.typography.bodyMedium, color = DeckColors.Muted)
            Spacer(Modifier.height(14.dp))

            val installed = shizuku != ShizukuState.NOT_INSTALLED
            val running = shizuku == ShizukuState.NEEDS_PERMISSION || shizuku == ShizukuState.READY
            Step(1, stringResource(R.string.shizuku_step_install), done = installed)
            Step(2, stringResource(R.string.shizuku_step_start), done = running)
            Step(3, stringResource(R.string.shizuku_step_allow), done = shizuku == ShizukuState.READY)
            Spacer(Modifier.height(12.dp))

            Column(Modifier.animateContentSize()) {
                when (shizuku) {
                    ShizukuState.NOT_INSTALLED -> GradientButton(
                        stringResource(R.string.action_get_shizuku),
                        { context.openUrl(SHIZUKU_DOWNLOAD_URL) },
                        Modifier.testTag("get-shizuku"),
                    )

                    ShizukuState.NOT_RUNNING -> GradientButton(
                        stringResource(R.string.action_open_shizuku),
                        { context.openShizuku() },
                        Modifier.testTag("open-shizuku"),
                    )

                    ShizukuState.UNSUPPORTED -> Text(
                        stringResource(R.string.shizuku_unsupported),
                        style = MaterialTheme.typography.bodyMedium,
                        color = DeckColors.Warning,
                    )

                    ShizukuState.NEEDS_PERMISSION -> GradientButton(
                        stringResource(R.string.action_grant_access),
                        { deck.shizuku.requestPermission() },
                        Modifier.testTag("grant-shizuku"),
                    )

                    ShizukuState.READY -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(painterResource(R.drawable.ic_check), null, tint = DeckColors.Success)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            stringResource(R.string.engine_status_ready),
                            style = MaterialTheme.typography.titleSmall,
                            color = DeckColors.Success,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.shizuku_reboot_note), style = MaterialTheme.typography.bodySmall, color = DeckColors.Muted)
            Text(stringResource(R.string.shizuku_blocked_note), style = MaterialTheme.typography.bodySmall, color = DeckColors.Muted)
        }

        Spacer(Modifier.height(12.dp))

        DeckCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(R.drawable.ic_layers, tint = DeckColors.Accent)
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.engine_name_system),
                    style = MaterialTheme.typography.titleMedium,
                    color = DeckColors.OnSurface,
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(stringResource(R.string.sheet_system_desc), style = MaterialTheme.typography.bodyMedium, color = DeckColors.Muted)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(if (permissions.systemFreeform) R.string.system_ready_note else R.string.system_missing_note),
                style = MaterialTheme.typography.labelMedium,
                color = if (permissions.systemFreeform) DeckColors.Success else DeckColors.Warning,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuietButton(stringResource(R.string.action_developer_options), { context.openDeveloperOptions() })
                if (shizuku == ShizukuState.READY) {
                    QuietButton(stringResource(R.string.action_enable_with_shizuku), ::enableFreeform)
                }
            }
        }

        SectionTitle(stringResource(R.string.section_engine), Modifier.padding(top = 8.dp))
        DeckCard {
            listOf(
                Triple(EngineChoice.AUTO, R.string.engine_auto, R.string.engine_auto_desc),
                Triple(EngineChoice.BUBBLES, R.string.engine_name_bubbles, R.string.engine_bubbles_desc),
                Triple(EngineChoice.SHIZUKU, R.string.engine_name_shizuku, R.string.engine_shizuku_desc),
                Triple(EngineChoice.SYSTEM, R.string.engine_name_system, R.string.engine_system_desc),
            ).forEach { (choice, title, description) ->
                ChoiceRow(
                    title = stringResource(title),
                    description = stringResource(description),
                    selected = settings.engine == choice,
                    tag = "engine-${choice.name.lowercase()}",
                    onClick = { deck.settings.update { it.copy(engine = choice) } },
                )
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun BubblesCard(
    state: BubbleState,
    highlight: Boolean,
    onAllowNotifications: () -> Unit,
    onBubbleSettings: () -> Unit,
) {
    DeckCard(highlight = highlight) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(R.drawable.ic_bubble)
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(R.string.engine_name_bubbles),
                style = MaterialTheme.typography.titleMedium,
                color = DeckColors.OnSurface,
                modifier = Modifier.weight(1f),
            )
            Badge(stringResource(R.string.sheet_bubbles_badge))
        }
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.sheet_bubbles_desc), style = MaterialTheme.typography.bodyMedium, color = DeckColors.Muted)
        Spacer(Modifier.height(14.dp))
        if (state == BubbleState.UNSUPPORTED) {
            Text(
                stringResource(R.string.bubbles_unsupported),
                style = MaterialTheme.typography.bodyMedium,
                color = DeckColors.Warning,
            )
            return@DeckCard
        }
        Step(1, stringResource(R.string.bubbles_step_notifications), done = state != BubbleState.NEEDS_NOTIFICATIONS)
        Step(2, stringResource(R.string.bubbles_step_allow), done = state == BubbleState.READY)
        Spacer(Modifier.height(12.dp))
        Column(Modifier.animateContentSize()) {
            when (state) {
                BubbleState.NEEDS_NOTIFICATIONS -> GradientButton(
                    stringResource(R.string.action_allow_notifications),
                    onAllowNotifications,
                    Modifier.testTag("bubble-notifications"),
                )

                BubbleState.NEEDS_BUBBLES -> GradientButton(
                    stringResource(R.string.action_bubble_settings),
                    onBubbleSettings,
                    Modifier.testTag("bubble-settings"),
                )

                else -> Row(Modifier.testTag("bubbles-ready"), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.ic_check), null, tint = DeckColors.Success)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.engine_status_ready),
                        style = MaterialTheme.typography.titleSmall,
                        color = DeckColors.Success,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.sheet_bubbles_note), style = MaterialTheme.typography.bodySmall, color = DeckColors.Muted)
    }
}

@Composable
private fun Badge(text: String) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(DeckColors.Primary.copy(alpha = 0.18f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall, color = DeckColors.Primary)
    }
}

@Composable
private fun Step(number: Int, text: String, done: Boolean) {
    Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(if (done) DeckColors.Success.copy(alpha = 0.18f) else DeckColors.SurfaceHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (done) {
                Icon(painterResource(R.drawable.ic_check), null, tint = DeckColors.Success, modifier = Modifier.size(14.dp))
            } else {
                Text(number.toString(), style = MaterialTheme.typography.labelSmall, color = DeckColors.Muted)
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (done) DeckColors.Muted else DeckColors.OnSurface,
        )
    }
}

@Composable
private fun ChoiceRow(title: String, description: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick)
            .testTag(tag)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(20.dp)
                .border(2.dp, if (selected) DeckColors.Primary else DeckColors.Muted, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (selected) DeckColors.Primary else Color.Transparent),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleSmall, color = DeckColors.OnSurface)
            Text(description, style = MaterialTheme.typography.bodySmall, color = DeckColors.Muted)
        }
    }
}
