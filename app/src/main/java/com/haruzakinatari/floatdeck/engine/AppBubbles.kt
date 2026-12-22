package com.haruzakinatari.floatdeck.engine

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Build
import android.service.notification.StatusBarNotification
import androidx.annotation.RequiresApi
import androidx.core.graphics.drawable.toBitmap
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.data.WindowSize
import com.haruzakinatari.floatdeck.floatDeck
import com.haruzakinatari.floatdeck.integration.OpenBubbleActivity

enum class BubbleState {
    /** Android 10 and older, and low-memory phones, have no usable bubbles. */
    UNSUPPORTED,
    NEEDS_NOTIFICATIONS,
    NEEDS_BUBBLES,
    READY,
}

/**
 * Android's own notification bubbles. The system, not this app, hosts the other app inside the
 * bubble, which is why this needs neither root nor Shizuku. The price is one notification per
 * bubbled app, and the two switches that go with notifications.
 */
object AppBubbles {

    private const val CHANNEL = "bubbles"
    private const val ID_PREFIX = "bubble:"
    private const val NOTIFICATION_ID = 1
    private const val ICON_PX = 192

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val channel = NotificationChannel(
            CHANNEL,
            context.getString(R.string.channel_bubbles_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_bubbles_desc)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            setAllowBubbles(true)
        }
        notifications(context).createNotificationChannel(channel)
    }

    fun state(context: Context): BubbleState {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return BubbleState.UNSUPPORTED
        if (context.getSystemService(ActivityManager::class.java).isLowRamDevice) return BubbleState.UNSUPPORTED
        val manager = notifications(context)
        val channel = manager.getNotificationChannel(CHANNEL)
        if (!manager.areNotificationsEnabled() || channel?.importance == NotificationManager.IMPORTANCE_NONE) {
            return BubbleState.NEEDS_NOTIFICATIONS
        }
        val allowed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            manager.areBubblesEnabled() && when (manager.bubblePreference) {
                NotificationManager.BUBBLE_PREFERENCE_ALL -> true
                NotificationManager.BUBBLE_PREFERENCE_SELECTED -> channel?.canBubble() == true
                else -> false
            }
        } else {
            @Suppress("DEPRECATION")
            manager.areBubblesAllowed()
        }
        return if (allowed) BubbleState.READY else BubbleState.NEEDS_BUBBLES
    }

    /**
     * Posts the bubble for [component], or brings the existing one forward. Call it while one of
     * our activities is on screen: only then does Android open the bubble at once instead of just
     * adding its icon.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun post(context: Context, component: ComponentName) {
        val packages = context.packageManager
        val activity = activityInfo(packages, component)
        val label = activity.loadLabel(packages)
        val icon = bubbleIcon(activity.loadIcon(packages))
        val id = idFor(component)
        val app = Person.Builder().setName(label).setKey(id).setImportant(true).build()

        // Android only lets a notification bubble when it belongs to a long-lived "conversation".
        context.getSystemService(ShortcutManager::class.java).pushDynamicShortcut(
            ShortcutInfo.Builder(context, id)
                .setShortLabel(label)
                .setIcon(icon)
                .setLongLived(true)
                .setPerson(app)
                .setIntent(OpenBubbleActivity.intent(context, component))
                .build(),
        )

        // Mutable because Android adds its own flags when it starts the app inside the bubble.
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val start = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(component)
        val open = PendingIntent.getActivity(context, 0, start, PendingIntent.FLAG_UPDATE_CURRENT or mutable)

        val bubble = Notification.BubbleMetadata.Builder(open, icon)
            .setDesiredHeight(desiredHeightDp(context.floatDeck.settings.current.windowSize))
            .setAutoExpandBubble(true)
            .setSuppressNotification(true)
            .build()
        val me = Person.Builder().setName(context.getString(R.string.app_name)).build()
        val message = Notification.MessagingStyle.Message(
            context.getString(R.string.bubble_message),
            System.currentTimeMillis(),
            app,
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_logo)
            .setShortcutId(id)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setStyle(Notification.MessagingStyle(me).addMessage(message))
            .setBubbleMetadata(bubble)
            .build()

        // A bubble the user threw away leaves a notification that would not bubble again.
        val old = posted(context, component)
        if (old != null && !old.isBubble()) cancel(context, component)
        notifications(context).notify(id, NOTIFICATION_ID, notification)
    }

    /**
     * Whether the notification posted after [since] is a bubble by now. "No" can mean "not yet":
     * Android lists a new notification before it has decided about it.
     */
    fun hasBubbled(context: Context, component: ComponentName, since: Long): Boolean =
        posted(context, component)?.let { it.postTime >= since && it.isBubble() } == true

    fun cancel(context: Context, component: ComponentName) {
        notifications(context).cancel(idFor(component), NOTIFICATION_ID)
    }

    fun cancelAll(context: Context) {
        val manager = notifications(context)
        manager.activeNotifications
            .filter { it.tag?.startsWith(ID_PREFIX) == true }
            .forEach { manager.cancel(it.tag, it.id) }
    }

    private fun notifications(context: Context) = context.getSystemService(NotificationManager::class.java)

    private fun idFor(component: ComponentName) = ID_PREFIX + component.flattenToString()

    private fun posted(context: Context, component: ComponentName): StatusBarNotification? =
        notifications(context).activeNotifications.firstOrNull { it.tag == idFor(component) && it.id == NOTIFICATION_ID }

    private fun StatusBarNotification.isBubble() = notification.flags and Notification.FLAG_BUBBLE != 0

    private fun activityInfo(packages: PackageManager, component: ComponentName) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packages.getActivityInfo(component, PackageManager.ComponentInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            packages.getActivityInfo(component, 0)
        }

    private fun bubbleIcon(drawable: Drawable): Icon {
        if (drawable !is AdaptiveIconDrawable) return Icon.createWithBitmap(drawable.toBitmap(ICON_PX, ICON_PX))
        // Keep both layers whole so Android can mask the icon to its own bubble shape.
        val bitmap = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        listOfNotNull(drawable.background, drawable.foreground).forEach {
            it.setBounds(0, 0, ICON_PX, ICON_PX)
            it.draw(canvas)
        }
        return Icon.createWithAdaptiveBitmap(bitmap)
    }

    /** Android trims this to what fits under the row of bubbles. */
    private fun desiredHeightDp(size: WindowSize) = when (size) {
        WindowSize.COMPACT -> 420
        WindowSize.MEDIUM -> 600
        WindowSize.LARGE -> 1200
    }
}
