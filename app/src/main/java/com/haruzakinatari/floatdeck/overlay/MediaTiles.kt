package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.ui.theme.DeckColors
import java.util.concurrent.Executors
import kotlin.math.max

/** One photo, video or document a picker or the gallery can show. */
internal data class MediaTile(
    val uri: Uri,
    val name: String,
    val mime: String,
    val kind: Kind,
) {
    enum class Kind { IMAGE, VIDEO, DOCUMENT }
}

/**
 * The phone's media for the gallery and file picker windows: the queries, the thumbnails (loaded
 * off the main thread and kept for a while) and the grid both windows share.
 */
internal object MediaTiles {

    private val loader = Executors.newSingleThreadExecutor()
    private val thumbs = object : LinkedHashMap<String, Bitmap>(0, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean = size > 90
    }

    /** Every photo and video, newest first. Call off the main thread. */
    fun queryGallery(context: Context): List<MediaTile> =
        queryMedia(context, intArrayOf(TYPE_IMAGE, TYPE_VIDEO))

    /** What a file request may pick from: media plus any documents the phone lets us see. */
    fun queryForPick(context: Context, accept: Array<String>): List<MediaTile> =
        (queryMedia(context, intArrayOf(TYPE_IMAGE, TYPE_VIDEO, TYPE_AUDIO)) + queryDocuments(context))
            .filter { matches(it, accept) }

    /** Loads a [size]-pixel thumbnail into [into], from the cache when it has one. */
    fun thumbnail(context: Context, tile: MediaTile, into: ImageView, size: Int) {
        val key = tile.uri.toString()
        synchronized(thumbs) { thumbs[key] }?.let {
            into.tag = key
            into.setImageBitmap(it)
            return
        }
        into.tag = key
        into.setImageDrawable(null)
        val wanted = Size(size, size)
        loader.execute {
            val bit = runCatching { context.contentResolver.loadThumbnail(tile.uri, wanted, null) }.getOrNull()
            if (bit != null) synchronized(thumbs) { thumbs[key] = bit }
            into.post {
                if (into.tag == key && bit != null) into.setImageBitmap(bit)
            }
        }
    }

    /** A full-size but screen-bounded copy for the viewer. Call off the main thread. */
    fun fullImage(context: Context, tile: Uri): Bitmap? = runCatching {
        val metrics = context.resources.displayMetrics
        val limit = max(metrics.widthPixels, metrics.heightPixels)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(tile)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= limit) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(tile)?.use { BitmapFactory.decodeStream(it, null, options) }
    }.getOrNull()

    /** The square thumbnail grid both windows use; [onTap] gets the tile that was tapped. */
    fun grid(
        context: Context,
        onTap: (MediaTile) -> Unit,
        isOn: (MediaTile) -> Boolean = { false },
    ): GridView = GridView(context).apply {
        val cell = context.dp(96)
        numColumns = GridView.AUTO_FIT
        columnWidth = cell
        stretchMode = GridView.STRETCH_COLUMN_WIDTH
        horizontalSpacing = context.dp(2)
        verticalSpacing = context.dp(2)
        setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
        isVerticalScrollBarEnabled = false
        adapter = MediaAdapter(context, cell, onTap, isOn)
    }

    /** A round badge for a window's title bar, drawn like a site icon. */
    fun badge(context: Context, glyph: Int): Bitmap {
        val size = 96
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = DeckColors.palette.primary.toArgb() }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        val shape = context.getDrawable(glyph)!!.mutate()
        shape.setTint(Color.WHITE)
        shape.setBounds(22, 22, size - 22, size - 22)
        shape.draw(canvas)
        return bitmap
    }

    private const val TYPE_IMAGE = MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE
    private const val TYPE_VIDEO = MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
    private const val TYPE_AUDIO = MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO

    @SuppressLint("MissingPermission")
    private fun queryMedia(context: Context, types: IntArray): List<MediaTile> {
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (${types.joinToString(",") { "?" }})"
        val args = types.map { it.toString() }.toTypedArray()
        val tiles = mutableListOf<MediaTile>()
        runCatching {
            context.contentResolver.query(
                MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.MIME_TYPE, MediaStore.Files.FileColumns.DATE_ADDED, MediaStore.Files.FileColumns.DISPLAY_NAME),
                selection,
                args,
                "${MediaStore.Files.FileColumns.DATE_ADDED} DESC",
            )?.use { cursor ->
                val id = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val type = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
                val mime = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                val name = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val base = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                while (cursor.moveToNext()) {
                    tiles += MediaTile(
                        uri = ContentUris.withAppendedId(base, cursor.getLong(id)),
                        name = cursor.getString(name) ?: "",
                        mime = cursor.getString(mime) ?: "",
                        kind = when (cursor.getInt(type)) {
                            TYPE_IMAGE -> MediaTile.Kind.IMAGE
                            TYPE_VIDEO -> MediaTile.Kind.VIDEO
                            else -> MediaTile.Kind.DOCUMENT
                        },
                    )
                }
            }
        }
        return tiles
    }

    @SuppressLint("MissingPermission")
    private fun queryDocuments(context: Context): List<MediaTile> {
        val tiles = mutableListOf<MediaTile>()
        runCatching {
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MIME_TYPE, MediaStore.Files.FileColumns.DATE_ADDED, MediaStore.Files.FileColumns.DISPLAY_NAME),
                null,
                null,
                "${MediaStore.Files.FileColumns.DATE_ADDED} DESC",
            )?.use { cursor ->
                val id = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val mime = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                val name = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val base = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                while (cursor.moveToNext()) {
                    tiles += MediaTile(
                        uri = ContentUris.withAppendedId(base, cursor.getLong(id)),
                        name = cursor.getString(name) ?: "",
                        mime = cursor.getString(mime) ?: "",
                        kind = MediaTile.Kind.DOCUMENT,
                    )
                }
            }
        }
        return tiles
    }

    /** Whether a tile satisfies the page's accept list (empty means anything). */
    private fun matches(tile: MediaTile, accept: Array<String>): Boolean {
        val rules = accept.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        if (rules.isEmpty() || rules.contains("*/*") || rules.contains("*")) return true
        val name = tile.name.lowercase()
        val mime = tile.mime.lowercase()
        return rules.any { rule ->
            when {
                rule.startsWith(".") -> name.endsWith(rule)
                rule.endsWith("/*") -> mime.startsWith(rule.dropLast(1))
                else -> mime == rule || name.endsWith("." + rule.substringAfterLast('/'))
            }
        }
    }
}

/** The square tiles of a media grid. */
internal class MediaAdapter(
    private val context: Context,
    private val cell: Int,
    private val onTap: (MediaTile) -> Unit,
    private val isOn: (MediaTile) -> Boolean = { false },
) : BaseAdapter() {

    private var items: List<MediaTile> = emptyList()

    fun submit(next: List<MediaTile>) {
        items = next
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size
    override fun getItem(position: Int): MediaTile = items[position]
    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
        val tile = getItem(position)
        val frame = (convertView as? FrameLayout) ?: build()
        val image = frame.findViewById<ImageView>(IMAGE)
        val badge = frame.findViewById<ImageView>(BADGE)
        val ext = frame.findViewById<TextView>(EXT)
        val check = frame.findViewById<ImageView>(CHECK)
        val palette = DeckColors.palette
        when (tile.kind) {
            MediaTile.Kind.IMAGE -> {
                image.visibility = View.VISIBLE
                badge.visibility = View.GONE
                ext.visibility = View.GONE
                MediaTiles.thumbnail(context, tile, image, cell)
            }
            MediaTile.Kind.VIDEO -> {
                image.visibility = View.VISIBLE
                badge.visibility = View.VISIBLE
                ext.visibility = View.GONE
                MediaTiles.thumbnail(context, tile, image, cell)
            }
            MediaTile.Kind.DOCUMENT -> {
                image.visibility = View.GONE
                badge.visibility = View.GONE
                ext.visibility = View.VISIBLE
                ext.text = extensionOf(tile)
                ext.setTextColor(palette.onSurface.toArgb())
                ext.background = roundRect(palette.surfaceHigh.toArgb(), context.dpF(8f))
            }
        }
        check.visibility = if (isOn(tile)) View.VISIBLE else View.GONE
        frame.contentDescription = tile.name
        frame.setOnClickListener { onTap(tile) }
        return frame
    }

    private fun build(): FrameLayout {
        val frame = FrameLayout(context)
        val palette = DeckColors.palette
        val image = ImageView(context).apply {
            id = IMAGE
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(palette.surfaceHigh.toArgb())
        }
        val badge = ImageView(context).apply {
            id = BADGE
            setImageResource(R.drawable.ic_play)
            visibility = View.GONE
            val inset = context.dp(6)
            setPadding(inset, inset, inset, inset)
        }
        val ext = TextView(context).apply {
            id = EXT
            visibility = View.GONE
            gravity = Gravity.CENTER
            textSize = 13f
            useDeckFont(700)
        }
        val check = ImageView(context).apply {
            id = CHECK
            setImageResource(R.drawable.ic_check)
            visibility = View.GONE
            val inset = context.dp(4)
            setPadding(inset, inset, inset, inset)
            background = roundRect(palette.primary.toArgb(), context.dpF(11f))
        }
        frame.addView(image, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.addView(
            badge,
            FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END),
        )
        frame.addView(
            check,
            FrameLayout.LayoutParams(WRAP, WRAP, Gravity.TOP or Gravity.END),
        )
        frame.addView(ext, FrameLayout.LayoutParams(MATCH, MATCH))
        frame.layoutParams = AbsListView.LayoutParams(AbsListView.LayoutParams.MATCH_PARENT, cell)
        return frame
    }

    private fun extensionOf(tile: MediaTile): String {
        val fromName = tile.name.substringAfterLast('.', "").uppercase().take(4)
        if (fromName.isNotEmpty()) return fromName
        return tile.mime.substringAfterLast('/').uppercase().take(4)
    }

    private companion object {
        const val IMAGE = 1
        const val BADGE = 2
        const val EXT = 3
        const val CHECK = 4
        const val MATCH = FrameLayout.LayoutParams.MATCH_PARENT
        const val WRAP = FrameLayout.LayoutParams.WRAP_CONTENT
    }
}
