package com.haruzakinatari.floatdeck.data

import android.content.ContentResolver
import android.net.Uri
import java.io.ByteArrayOutputStream

/** Read a document through the Android picker, bounding memory even for untrusted providers. */
object BackupFiles {
    fun read(resolver: ContentResolver, uri: Uri): String {
        val stream = requireNotNull(resolver.openInputStream(uri))
        return stream.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= UserBackup.MAX_BYTES) { "Backup is too large" }
                output.write(buffer, 0, count)
            }
            output.toString(Charsets.UTF_8.name())
        }
    }

    fun write(resolver: ContentResolver, uri: Uri, content: String) {
        requireNotNull(resolver.openOutputStream(uri, "wt")).use { output ->
            output.write(content.toByteArray(Charsets.UTF_8))
        }
    }
}
