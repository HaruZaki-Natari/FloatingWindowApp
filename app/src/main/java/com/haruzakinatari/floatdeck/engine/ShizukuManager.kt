package com.haruzakinatari.floatdeck.engine

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import com.haruzakinatari.floatdeck.BuildConfig
import com.haruzakinatari.floatdeck.shell.IShellService
import com.haruzakinatari.floatdeck.shell.ShellService
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

enum class ShizukuState { NOT_INSTALLED, NOT_RUNNING, UNSUPPORTED, NEEDS_PERMISSION, READY }

/** Tracks Shizuku availability and owns the connection to our shell process. Main thread only. */
class ShizukuManager(private val context: Context) {

    private val _state = MutableStateFlow(ShizukuState.NOT_RUNNING)
    val state: StateFlow<ShizukuState> = _state.asStateFlow()

    /** Called when the shell process goes away, so floating windows can be closed. */
    var onServiceLost: (() -> Unit)? = null

    private var service: IShellService? = null
    private var pending: CompletableDeferred<IShellService>? = null

    private val serviceArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(context.packageName, ShellService::class.java.name))
            .daemon(false)
            .tag("shell")
            .processNameSuffix("shell")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder != null && binder.pingBinder()) {
                val shell = IShellService.Stub.asInterface(binder)
                service = shell
                pending?.complete(shell)
            } else {
                pending?.completeExceptionally(IllegalStateException("Shizuku returned a dead binder"))
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            pending = null
            onServiceLost?.invoke()
        }
    }

    init {
        Shizuku.addBinderReceivedListenerSticky { refresh() }
        Shizuku.addBinderDeadListener {
            service = null
            pending = null
            refresh()
            onServiceLost?.invoke()
        }
        Shizuku.addRequestPermissionResultListener { _, _ -> refresh() }
        refresh()
    }

    fun refresh() {
        _state.value = computeState()
    }

    fun requestPermission() {
        refresh()
        if (state.value == ShizukuState.NEEDS_PERMISSION) {
            Shizuku.requestPermission(REQUEST_PERMISSION)
        }
    }

    fun shellOrNull(): IShellService? = service?.takeIf { it.asBinder().isBinderAlive }

    /** Starts the shell process on first use. */
    suspend fun shell(): IShellService {
        shellOrNull()?.let { return it }
        val deferred = pending?.takeIf { it.isActive } ?: CompletableDeferred<IShellService>().also {
            // Stays null if binding throws (for example when Shizuku is not running).
            Shizuku.bindUserService(serviceArgs, connection)
            pending = it
        }
        val result = withTimeoutOrNull(BIND_TIMEOUT_MS) { deferred.await() }
        if (result == null) {
            pending = null
            error("The Shizuku service did not start in time")
        }
        return result
    }

    private fun computeState(): ShizukuState = try {
        when {
            !Shizuku.pingBinder() -> if (isInstalled()) ShizukuState.NOT_RUNNING else ShizukuState.NOT_INSTALLED
            Shizuku.isPreV11() -> ShizukuState.UNSUPPORTED
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> ShizukuState.READY
            else -> ShizukuState.NEEDS_PERMISSION
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Could not query Shizuku", e)
        ShizukuState.NOT_RUNNING
    }

    private fun isInstalled(): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    companion object {
        const val PACKAGE = "moe.shizuku.privileged.api"
        private const val TAG = "FloatDeck"
        private const val REQUEST_PERMISSION = 7
        private const val BIND_TIMEOUT_MS = 10_000L
    }
}
