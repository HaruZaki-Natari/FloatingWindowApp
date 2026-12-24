package com.haruzakinatari.floatdeck.overlay

import android.net.Uri
import android.webkit.ValueCallback

/**
 * The page's waiting file-upload callback. A window without an activity cannot receive a file
 * result itself, so the request travels through here: the web window stores it, a picker window
 * (or the system picker as a last resort) delivers it.
 */
internal object FileChoice {

    /** The callback of the upload currently being picked, or null while none is. */
    var pending: ValueCallback<Array<Uri>>? = null
        private set

    /** True when the page asked for any number of files, not just one. */
    var allowMultiple: Boolean = false
        private set

    /** Takes over from any earlier request, which is cancelled at once. */
    fun set(callback: ValueCallback<Array<Uri>>, allowMultiple: Boolean) {
        pending?.onReceiveValue(null)
        pending = callback
        this.allowMultiple = allowMultiple
    }

    /** Hands [uris] to the request [token] belongs to. False when it is no longer the current one. */
    fun take(token: ValueCallback<Array<Uri>>?, uris: Array<Uri>): Boolean {
        if (token == null || pending !== token) return false
        pending = null
        allowMultiple = false
        token.onReceiveValue(uris)
        return true
    }

    /** Cancels the request [token] belongs to, and only if it is still the current one. */
    fun drop(token: ValueCallback<Array<Uri>>?) {
        if (token == null || pending !== token) return
        pending = null
        allowMultiple = false
        token.onReceiveValue(null)
    }

    /** Cancels whatever is waiting, used when no picker can be opened after all. */
    fun cancelAny() {
        val waiting = pending ?: return
        pending = null
        allowMultiple = false
        waiting.onReceiveValue(null)
    }

    /** The system picker's answer, for the path that falls back to it. */
    fun deliver(uris: Array<Uri>?) {
        val waiting = pending ?: return
        pending = null
        allowMultiple = false
        waiting.onReceiveValue(uris)
    }
}
