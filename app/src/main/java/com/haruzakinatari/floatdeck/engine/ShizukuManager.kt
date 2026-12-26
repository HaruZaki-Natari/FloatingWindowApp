package com.haruzakinatari.floatdeck.engine

import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.lifecycle.MutableStateFlow
import androidx.lifecycle.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A lightweight manager that pretends Shizuku is not available.
 * All operations that require Shizuku will be no‑ops and return null/safe defaults.
 * This allows the app to work without Root or Shizuku, using only system‑freeform windows.
 */
class ShizukuManager(private val context: Context) {

    enum class ShizukuState { NOT_INSTALLED, NOT_RUNNING, UNSUPPORTED, NEEDS_PERMISSION, READY }

    private val _state = MutableStateFlow(ShizukuState.NOT_INSTALLED)
    val state: StateFlow<ShizukuState> = _state.asStateFlow()

    // Expose a constant for code that still references it
    companion object {
        const val PACKAGE = "moe.shizuku.privileged.api"
    }

    init {
        // No Shizuku listeners; state stays NOT_INSTALLED
        refresh()
    }

    fun refresh() {
        _state.value = ShizukuState.NOT_INSTALLED
    }

    /** Always returns null – there is no shell service. */
    fun shellOrNull(): IShellService? = null

    /** Throws because Shizuku is not available; callers should use shellOrNull(). */
    suspend fun shell(): IShellService {
        throw UnsupportedOperationException("Shizuku is not enabled in this build")
    }

    fun requestPermission() {
        // No‑op: Shizuku permission is not applicable
    }

    private fun computeState(): ShizukuState = ShizukuState.NOT_INSTALLED
}