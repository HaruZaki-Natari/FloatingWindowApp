package com.haruzakinatari.floatdeck.integration

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.overlay.FileChoice
import com.haruzakinatari.floatdeck.overlay.FilePickerBroker
import com.haruzakinatari.floatdeck.overlay.FloatingService

/**
 * The invisible step between "this page wants a file" (or "show my gallery") and the floating
 * window that does it: asks for access to photos and videos once, then opens the gallery or the
 * file picker. When access is refused, a file request falls back to the system's own picker.
 */
class MediaGateActivity : Activity() {

    private var target: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Recreated after the work was already done.
        if (savedInstanceState != null) {
            finish()
            return
        }
        target = intent.getStringExtra(EXTRA_TARGET) ?: ""
        if (target != GALLERY && target != PICK) {
            finish()
            return
        }
        if (hasAccess(this)) {
            proceed()
        } else {
            requestPermissions(requiredAccess(), REQUEST_ACCESS)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_ACCESS) return
        if (hasAccess(this)) proceed() else refuse()
    }

    private fun proceed() {
        when (target) {
            GALLERY -> FloatingService.openGallery(this)
            else -> FloatingService.openFilePick(this, intent.getStringArrayExtra(EXTRA_ACCEPT))
        }
        finish()
    }

    private fun refuse() {
        if (target == GALLERY) {
            Toast.makeText(this, R.string.toast_media_denied, Toast.LENGTH_LONG).show()
            finish()
        } else {
            pickWithoutAccess()
        }
    }

    /**
     * Without photo access the page still gets its file from Android's document picker. The
     * broker keeps the grant readable after that picker closes, which this activity finishing
     * would otherwise revoke.
     */
    private fun pickWithoutAccess() {
        val accept: Array<String> = intent.getStringArrayExtra(EXTRA_ACCEPT) ?: emptyArray()
        FilePickerBroker.pick(this, FileChoice, accept, true) { uris ->
            FileChoice.deliver(uris?.toTypedArray())
        }
        finish()
    }

    private fun requiredAccess(): Array<String> = when {
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
        )
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    companion object {
        const val GALLERY = "gallery"
        const val PICK = "pick"

        private const val EXTRA_TARGET = "target"
        private const val EXTRA_ACCEPT = "accept"
        private const val REQUEST_ACCESS = 1

        /** Opens the gate for [target]; the file request's accept list travels in [accept]. */
        fun start(context: Context, target: String, accept: Array<String>?) {
            context.startActivity(
                Intent(context, MediaGateActivity::class.java)
                    .putExtra(EXTRA_TARGET, target)
                    .putExtra(EXTRA_ACCEPT, accept)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }

        /** Whether photos and videos may be read; the gallery always wants all of them. */
        fun hasAccess(context: Context): Boolean = when {
            Build.VERSION.SDK_INT >= 33 -> listOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
            ).all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }

            else -> ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED
        }
    }
}
