package com.haruzakinatari.floatdeck.translation

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.haruzakinatari.floatdeck.R

/** Explains the one-shot capture and lets Android obtain explicit user consent. */
class ScreenTranslateActivity : ComponentActivity() {
    private val captureRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            runCatching {
                ContextCompat.startForegroundService(this, Intent(this, ScreenTranslateService::class.java)
                    .putExtra(ScreenTranslateService.EXTRA_RESULT, result.resultCode)
                    .putExtra(ScreenTranslateService.EXTRA_CAPTURE_DATA, data))
            }.onFailure { Toast.makeText(this, R.string.screen_translate_error, Toast.LENGTH_LONG).show() }
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, R.string.screen_translate_no_overlay, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.screen_translate_consent_title)
            .setMessage(R.string.screen_translate_consent)
            .setPositiveButton(R.string.screen_translate_continue) { _, _ ->
                val manager = getSystemService(MediaProjectionManager::class.java)
                captureRequest.launch(manager.createScreenCaptureIntent())
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }
}
