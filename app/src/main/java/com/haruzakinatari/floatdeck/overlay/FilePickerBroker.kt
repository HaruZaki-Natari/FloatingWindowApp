package com.haruzakinatari.floatdeck.overlay

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.haruzakinatari.floatdeck.R

/** Only the document picker can grant access; no broad storage permission is requested. */
internal object FilePickerBroker {
    private data class Pending(val token: Long, val owner: Any, val multiple: Boolean, val callback: (List<Uri>?) -> Unit)
    var onPickerState: ((Boolean) -> Unit)? = null
    private var pending: Pending? = null
    private var nextToken = 0L
    private val held = mutableMapOf<Uri, MutableSet<Any>>()

    fun pick(context: Context, owner: Any, accept: Array<String>, multiple: Boolean, callback: (List<Uri>?) -> Unit) {
        val previous = pending
        pending = null
        if (previous != null) onPickerState?.invoke(false)
        previous?.callback?.invoke(null)
        val item = Pending(++nextToken, owner, multiple, callback)
        pending = item
        onPickerState?.invoke(true)
        val types = accept.flatMap { it.split(',') }.mapNotNull { raw ->
            val type = raw.trim().lowercase()
            when {
                type.startsWith(".") -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(type.drop(1))
                type.matches(Regex("[a-z0-9.+*-]+/[a-z0-9.+*-]+")) -> type
                else -> null
            }
        }.distinct().take(20).ifEmpty { listOf("*/*") }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(if (types.size == 1) types[0] else "*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        if (types.size > 1) intent.putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
        try {
            context.startActivity(Intent(context, FilePickerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(FilePickerActivity.EXTRA_TOKEN, item.token)
                .putExtra(FilePickerActivity.EXTRA_PICKER, intent))
        } catch (_: Exception) {
            if (pending === item) {
                pending = null
                onPickerState?.invoke(false)
            }
            callback(null)
            Toast.makeText(context, R.string.file_picker_unavailable, Toast.LENGTH_LONG).show()
        }
    }

    fun deliver(context: Context, token: Long, resultCode: Int, data: Intent?) {
        val item = pending?.takeIf { it.token == token } ?: return
        pending = null
        onPickerState?.invoke(false)
        if (resultCode != Activity.RESULT_OK || data == null) { item.callback(null); return }
        val uris = buildList {
            data.data?.let(::add)
            val clips = data.clipData
            if (clips != null) for (i in 0 until minOf(clips.itemCount, 32)) clips.getItemAt(i).uri?.let(::add)
        }.filter { it.scheme == "content" }.distinct().take(if (item.multiple) 32 else 1)
        val accepted = uris.filter { uri ->
            // Keep the document readable after the picker activity closes. If this provider does
            // not allow a persistent read grant, do not pass a potentially inaccessible URI.
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                held.getOrPut(uri) { mutableSetOf() }.add(item.owner)
            }.isSuccess
        }
        if (uris.isNotEmpty() && accepted.isEmpty()) {
            Toast.makeText(context, R.string.file_picker_access_failed, Toast.LENGTH_LONG).show()
        }
        item.callback(accepted.ifEmpty { null })
    }

    fun release(context: Context, owner: Any) {
        if (pending?.owner === owner) {
            val callback = pending?.callback
            pending = null
            onPickerState?.invoke(false)
            callback?.invoke(null)
        }
        val iterator = held.iterator()
        while (iterator.hasNext()) {
            val (uri, owners) = iterator.next()
            owners.remove(owner)
            if (owners.isEmpty()) {
                runCatching { context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                iterator.remove()
            }
        }
    }
}

/** Transparent bridge needed because an overlay window cannot receive an activity result. */
class FilePickerActivity : ComponentActivity() {
    private var token = 0L
    private val launcher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        FilePickerBroker.deliver(this, token, result.resultCode, result.data)
        finish()
    }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        token = intent.getLongExtra(EXTRA_TOKEN, -1)
        if (savedInstanceState != null) return
        @Suppress("DEPRECATION")
        val picker = intent.getParcelableExtra<Intent>(EXTRA_PICKER)
        if (picker == null) {
            FilePickerBroker.deliver(this, token, Activity.RESULT_CANCELED, null)
            finish()
            return
        }
        try { launcher.launch(picker) } catch (_: Exception) {
            FilePickerBroker.deliver(this, token, Activity.RESULT_CANCELED, null)
            Toast.makeText(this, R.string.file_picker_unavailable, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    override fun onDestroy() {
        // Finishing without a result (task cleared, system kill) must still cancel the request
        // and show FloatDeck's windows again, or they stay hidden behind the vanished picker.
        if (isFinishing) FilePickerBroker.deliver(this, token, Activity.RESULT_CANCELED, null)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TOKEN = "token"
        const val EXTRA_PICKER = "picker"
    }
}
