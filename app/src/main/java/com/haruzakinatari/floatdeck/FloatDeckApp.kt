package com.haruzakinatari.floatdeck

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.haruzakinatari.floatdeck.data.AppRepository
import com.haruzakinatari.floatdeck.data.SettingsStore
import com.haruzakinatari.floatdeck.engine.AppBubbles
import com.haruzakinatari.floatdeck.engine.ShizukuManager
import com.haruzakinatari.floatdeck.ui.theme.DeckColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class FloatDeckApp : Application() {

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var settings: SettingsStore
        private set
    lateinit var apps: AppRepository
        private set
    lateinit var shizuku: ShizukuManager
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        DeckColors.select(settings.current.theme)
        settings.onChanged = { DeckColors.select(it.theme) }
        apps = AppRepository(this, scope)
        shizuku = ShizukuManager(this)
        createNotificationChannel()
        AppBubbles.createChannel(this)
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_FLOATING,
            getString(R.string.channel_floating_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.channel_floating_desc)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val CHANNEL_FLOATING = "floating"
    }
}

val Context.floatDeck: FloatDeckApp
    get() = applicationContext as FloatDeckApp
