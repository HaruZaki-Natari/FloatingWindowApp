package com.haruzakinatari.floatdeck.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
data class AppEntry(
    val label: String,
    val component: ComponentName,
    val icon: Bitmap,
) {
    val key: String get() = component.flattenToString()
    val packageName: String get() = component.packageName
}

/** Launchable apps, loaded once in the background and refreshed when packages change. */
class AppRepository(private val context: Context, private val scope: CoroutineScope) {

    private val _apps = MutableStateFlow<List<AppEntry>?>(null)

    /** `null` while the first load is still running. */
    val apps: StateFlow<List<AppEntry>?> = _apps.asStateFlow()

    private var job: Job? = null

    private val packageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refresh()
    }

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(context, packageReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        refresh()
    }

    fun refresh() {
        job?.cancel()
        job = scope.launch {
            _apps.value = withContext(Dispatchers.IO) { load() }
        }
    }

    suspend fun awaitApp(key: String): AppEntry? =
        apps.filterNotNull().first().firstOrNull { it.key == key }

    private fun load(): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        val iconSize = (48 * context.resources.displayMetrics.density).toInt()
        val collator = Collator.getInstance(Locale.getDefault())
        return activities
            .asSequence()
            .filter { it.activityInfo.packageName != context.packageName }
            .map { info ->
                AppEntry(
                    label = info.loadLabel(pm).toString(),
                    component = ComponentName(info.activityInfo.packageName, info.activityInfo.name),
                    icon = info.loadIcon(pm).toBitmap(iconSize, iconSize),
                )
            }
            .toList()
            .sortedWith { a, b -> collator.compare(a.label, b.label) }
    }
}
