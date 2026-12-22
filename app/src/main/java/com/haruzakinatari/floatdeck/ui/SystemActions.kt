package com.haruzakinatari.floatdeck.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.net.toUri
import com.haruzakinatari.floatdeck.engine.AppBubbles
import com.haruzakinatari.floatdeck.engine.BubbleState
import com.haruzakinatari.floatdeck.engine.ShizukuManager
import com.haruzakinatari.floatdeck.engine.SystemFreeform

@Immutable
data class DevicePermissions(
    val overlay: Boolean,
    val notifications: Boolean,
    val systemFreeform: Boolean,
    val bubbles: BubbleState,
) {
    companion object {
        fun read(context: Context) = DevicePermissions(
            overlay = Settings.canDrawOverlays(context),
            notifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            systemFreeform = SystemFreeform.isSupported(context),
            bubbles = AppBubbles.state(context),
        )
    }
}

private fun Context.tryStart(vararg intents: Intent) {
    for (intent in intents) {
        try {
            startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
            // Try the next fallback; some ROMs do not ship every settings screen.
        } catch (_: SecurityException) {
            // Same: fall through to the next option.
        }
    }
}

fun Context.openOverlaySettings() = tryStart(
    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.fromParts("package", packageName, null)),
    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
    Intent(Settings.ACTION_SETTINGS),
)

fun Context.openNotificationSettings() = tryStart(
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
    Intent(Settings.ACTION_SETTINGS),
)

fun Context.openBubbleSettings() = tryStart(
    Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
    Intent(Settings.ACTION_SETTINGS),
)

fun Context.openDeveloperOptions() = tryStart(
    Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
    Intent(Settings.ACTION_DEVICE_INFO_SETTINGS),
    Intent(Settings.ACTION_SETTINGS),
)

fun Context.openUrl(url: String) = tryStart(Intent(Intent.ACTION_VIEW, url.toUri()))

fun Context.openShizuku() {
    val launch = packageManager.getLaunchIntentForPackage(ShizukuManager.PACKAGE)
    if (launch != null) tryStart(launch) else openUrl(SHIZUKU_DOWNLOAD_URL)
}

const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"
const val RELEASES_URL = "https://github.com/HaruZaki-Natari/FloatingWindowApp/releases"
