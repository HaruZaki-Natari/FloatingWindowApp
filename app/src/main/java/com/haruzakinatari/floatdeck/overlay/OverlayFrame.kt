package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.haruzakinatari.floatdeck.floatDeck
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.engine.Bounds
import com.haruzakinatari.floatdeck.engine.WindowGeometry
import com.haruzakinatari.floatdeck.ui.theme.DeckColors
import kotlin.math.roundToInt

/**
 * A window drawn over other apps: a title bar to drag it by, a grip to resize it, and a chip it
 * shrinks to when minimized. Subclasses fill it.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal abstract class OverlayFrame(
    protected val context: Context,
    protected val windowManager: WindowManager,
    /** Unique among the open windows: the app's package, or the site of a web window. */
    val key: String,
    initial: Bounds,
    protected val host: Host,
    windowTitle: String,
) {
    interface Host {
        fun isTopWindow(window: OverlayFrame): Boolean
        fun onRaised(window: OverlayFrame)
        fun onClosed(window: OverlayFrame)
        fun minimizedSlot(window: OverlayFrame): Int

        /** The user did something in a window. */
        fun onInteraction()

        /** The user dragged or resized the window to [bounds]. */
        fun onBoundsChosen(window: OverlayFrame, bounds: Bounds)
    }

    private fun motionDuration(normal: Long): Long = if (context.floatDeck.settings.current.reducedMotion) 0L else normal

    protected val shadow = context.dp(10)
    protected val titleHeight = context.dp(44)
    private val radius = context.dpF(18f)
    protected open val minWidth = context.dp(200)
    protected open val minHeight = context.dp(260)

    protected var cardWidth = initial.width
        private set
    protected var cardHeight = initial.height
        private set

    protected val params = overlayParams(
        cardWidth + shadow * 2,
        cardHeight + shadow * 2,
        FLAGS_FLOATING,
        windowTitle,
    ).apply {
        x = initial.x - shadow
        y = initial.y - shadow
    }

    protected val root = WindowRoot(context)
    private val card = LinearLayout(context)
    private val titleBar = LinearLayout(context)
    private val titleIcon = ImageView(context)
    private val titleText = TextView(context)
    private val buttons = mutableListOf<ImageView>()
    private val grip = ImageView(context)
    private val gripDrawable = ResizeGripDrawable(context)

    private var chip: BubbleView? = null
    private var chipParams: WindowManager.LayoutParams? = null

    /** Where and how big the user wants the window. A turned screen only gets an adapted copy. */
    private var chosen = initial
    private var screen = windowManager.screenInfo(context)
    private var keyboardTop = 0

    /** Where the window was before it stepped aside for the keyboard. */
    protected var beforeKeyboard: Bounds? = null

    /** Uniform scale of the whole window, below 1 only while it makes room for the keyboard. */
    private var fit = 1f

    var minimized = false
        private set
    var closed = false
        private set

    /** The window's current place on screen, without its shadow. */
    val bounds: Bounds get() = Bounds(params.x + shadow, params.y + shadow, cardWidth, cardHeight)

    protected abstract val label: String
    val displayName: String get() = label
    protected abstract val icon: Bitmap

    /** What goes under the title bar, initially [width] by [height] pixels. */
    protected abstract fun createContent(width: Int, height: Int): View

    /** The title bar's buttons from left to right, made with [button]. */
    protected abstract fun createTitleButtons(): List<View>

    /** Shows the content at a new size while the user is still resizing. */
    protected open fun previewContentSize(width: Int, height: Int) = Unit

    /** Lays the content out at its new size. */
    protected open fun commitContentSize(width: Int, height: Int) = Unit

    protected open fun onShown() = Unit
    protected open fun beforeReattach() = Unit
    protected open fun afterReattach() = Unit

    /** Closing has started: stop whatever is still going on. */
    protected open fun onClosing() = Unit

    /** Frees the content. The window is removed right after. */
    protected open fun release() = Unit

    fun show() {
        buildViews()
        card.alpha = 0f
        card.scaleX = 0.92f
        card.scaleY = 0.92f
        windowManager.addView(root, params)
        onShown()
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(motionDuration(130)).setInterpolator(DecelerateInterpolator(1.8f)).start()
    }

    // region layout

    private fun buildViews() {
        root.setPadding(shadow, shadow, shadow, shadow)
        root.clipChildren = false
        root.clipToPadding = false

        card.orientation = LinearLayout.VERTICAL
        card.clipToOutline = true
        card.elevation = context.dpF(8f)

        card.addView(buildTitleBar(), LinearLayout.LayoutParams(MATCH, titleHeight))

        val body = FrameLayout(context)
        body.addView(createContent(cardWidth, cardHeight - titleHeight), FrameLayout.LayoutParams(MATCH, MATCH))
        body.addView(buildResizeGrip(), FrameLayout.LayoutParams(context.dp(30), context.dp(30), Gravity.BOTTOM or Gravity.END))
        card.addView(body, LinearLayout.LayoutParams(MATCH, 0, 1f))

        root.addView(card, FrameLayout.LayoutParams(MATCH, MATCH))
        restyle()
    }

    private fun buildTitleBar(): View {
        titleBar.orientation = LinearLayout.HORIZONTAL
        titleBar.gravity = Gravity.CENTER_VERTICAL
        titleBar.setPadding(context.dp(12), 0, context.dp(4), 0)

        titleIcon.setImageBitmap(icon)
        titleBar.addView(titleIcon, LinearLayout.LayoutParams(context.dp(20), context.dp(20)))

        titleText.text = label
        titleText.textSize = 13f
        titleText.maxLines = 1
        titleText.ellipsize = TextUtils.TruncateAt.END
        titleText.useDeckFont(600)
        titleText.setPadding(context.dp(8), 0, context.dp(4), 0)
        titleBar.addView(titleText, LinearLayout.LayoutParams(0, WRAP, 1f))

        createTitleButtons().forEach(titleBar::addView)

        var startX = 0
        var startY = 0
        titleBar.setOnTouchListener(
            DragListener(
                context,
                onStart = {
                    startX = params.x
                    startY = params.y
                },
                onDrag = { dx, dy ->
                    // Where the user puts it wins over where it was before the keyboard.
                    beforeKeyboard = null
                    moveTo(startX + dx, startY + dy)
                },
                onEnd = { dragged ->
                    if (dragged) choose()
                    titleBar.post { bringToFront() }
                },
            ),
        )
        return titleBar
    }

    /** A round icon button, tinted like the title bar's text. */
    protected fun button(iconRes: Int, labelRes: Int, size: Int = 34, onClick: () -> Unit): ImageView {
        val button = ImageView(context)
        button.setImageResource(iconRes)
        button.scaleType = ImageView.ScaleType.CENTER_INSIDE
        val padding = context.dp(if (size < 34) 7 else 8)
        button.setPadding(padding, padding, padding, padding)
        button.background = circleRipple()
        button.contentDescription = context.getString(labelRes)
        button.layoutParams = LinearLayout.LayoutParams(context.dp(size), context.dp(size))
        button.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onClick()
        }
        buttons += button
        return button
    }

    protected fun setTitle(text: CharSequence) {
        titleText.text = text
    }

    protected fun setIcon(bitmap: Bitmap) {
        titleIcon.setImageBitmap(bitmap)
    }

    private fun buildResizeGrip(): View {
        grip.setImageDrawable(gripDrawable)
        grip.contentDescription = context.getString(R.string.action_resize)
        var startWidth = 0
        var startHeight = 0
        grip.setOnTouchListener(
            DragListener(
                context,
                onStart = {
                    startWidth = cardWidth
                    startHeight = cardHeight
                },
                onDrag = { dx, dy ->
                    beforeKeyboard = null
                    applyFit(1f)
                    previewResize(startWidth + dx, startHeight + dy)
                },
                onEnd = { dragged ->
                    if (dragged) {
                        commitResize()
                        choose()
                    }
                },
            ),
        )
        return grip
    }

    /** Applies the current theme. */
    open fun restyle() {
        val palette = DeckColors.palette
        val onSurface = palette.onSurface.toArgb()
        card.background = roundRect(palette.surface.toArgb(), radius)
        val edge = if (palette.isLight) 0x2E000000 else 0x33FFFFFF
        card.foreground = roundRect(Color.TRANSPARENT, radius, edge, context.dp(1))
        titleBar.setBackgroundColor(palette.titleBar.toArgb())
        titleText.setTextColor(onSurface)
        buttons.forEach { it.imageTintList = ColorStateList.valueOf(onSurface) }
        gripDrawable.color = if (palette.isLight) 0xCC3A4054.toInt() else 0xCCFFFFFF.toInt()
        grip.invalidate()
    }

    // endregion

    // region window management

    private fun choose() {
        chosen = bounds
        host.onBoundsChosen(this, chosen)
    }

    private fun moveTo(x: Int, y: Int) {
        val screen = windowManager.screenInfo(context)
        val clamped = WindowGeometry.clampPosition(
            Bounds(x + shadow, y + shadow, cardWidth, cardHeight),
            screen.width,
            screen.height,
            screen.topInset,
            context.dp(96),
        )
        params.x = clamped.x - shadow
        params.y = clamped.y - shadow
        update()
    }

    private fun resizeCard(width: Int, height: Int) {
        cardWidth = width
        cardHeight = height
        params.width = width + shadow * 2
        params.height = height + shadow * 2
    }

    private fun previewResize(width: Int, height: Int) {
        val screen = windowManager.screenInfo(context)
        val (w, h) = WindowGeometry.clampSize(width, height, screen.width, screen.height, minWidth, minHeight, screen.topInset)
        resizeCard(w, h)
        previewContentSize(w, h - titleHeight)
        update()
    }

    private fun commitResize() {
        commitContentSize(cardWidth, cardHeight - titleHeight)
    }

    /** Moves and resizes in one step. */
    protected fun setBounds(target: Bounds) {
        resizeCard(target.width, target.height)
        params.x = target.x - shadow
        params.y = target.y - shadow
        commitResize()
        update()
    }

    /** Like [setBounds], and remembered as the user's choice. */
    protected fun chooseBounds(target: Bounds) {
        beforeKeyboard = null
        setBounds(target)
        choose()
    }

    fun bringToFront() {
        if (closed || minimized || host.isTopWindow(this)) return
        beforeReattach()
        windowManager.removeViewImmediate(root)
        windowManager.addView(root, params)
        afterReattach()
        host.onRaised(this)
    }

    /** Hides the window but keeps what is in it running; a small chip brings it back. */
    open fun minimize() {
        if (minimized || closed) return
        endKeyboardFit()
        keyboardTop = 0
        minimized = true
        card.animate().cancel()
        card.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(motionDuration(180))
            .withEndAction {
                if (!minimized || closed) return@withEndAction
                params.alpha = 0f
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                update()
                showChip()
            }
            .start()
    }

    fun restore() {
        if (!minimized || closed) return
        minimized = false
        card.animate().cancel()
        removeChip()
        params.alpha = 1f
        params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        update()
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(motionDuration(200)).setInterpolator(DecelerateInterpolator(1.8f)).start()
        bringToFront()
    }

    /**
     * Makes room while the keyboard is open, its top edge at [top]; 0 means it closed. Overlays are
     * drawn above the keyboard of another screen, so a window in the way has to move.
     */
    fun onKeyboard(top: Int) {
        if (top == keyboardTop || closed || minimized) return
        keyboardTop = top
        if (top > 0) fitAbove(top) else endKeyboardFit()
    }

    /**
     * Moves up, and draws smaller if that is not enough. The content keeps its size, because
     * resizing a virtual display could restart the app and close the keyboard.
     */
    protected open fun fitAbove(limit: Int) {
        val home = beforeKeyboard ?: bounds
        val topInset = windowManager.screenInfo(context).topInset
        val scale = ((limit - topInset) / cardHeight.toFloat()).coerceIn(MIN_FIT, 1f)
        val y = home.y.coerceAtMost(limit - (cardHeight * scale).roundToInt()).coerceAtLeast(topInset)
        if (scale == 1f && y == home.y) {
            endKeyboardFit()
            return
        }
        beforeKeyboard = home
        applyFit(scale)
        params.x = home.x - shadow + (cardWidth - (cardWidth * scale).roundToInt()) / 2
        params.y = y - shadow
        update()
    }

    /** Puts the window back the way it was before the keyboard opened. */
    protected open fun endKeyboardFit() {
        applyFit(1f)
        beforeKeyboard?.let {
            params.x = it.x - shadow
            params.y = it.y - shadow
        }
        beforeKeyboard = null
        update()
    }

    private fun applyFit(scale: Float) {
        if (scale == fit) return
        fit = scale
        card.animate().cancel()
        card.alpha = 1f
        // The card keeps its layout size, so the content is not resized, and is only drawn smaller.
        card.layoutParams = if (scale < 1f) {
            FrameLayout.LayoutParams(cardWidth, cardHeight)
        } else {
            FrameLayout.LayoutParams(MATCH, MATCH)
        }
        card.pivotX = 0f
        card.pivotY = 0f
        card.scaleX = scale
        card.scaleY = scale
        if (scale == 1f) card.resetPivot()
        params.width = (cardWidth * scale).roundToInt() + shadow * 2
        params.height = (cardHeight * scale).roundToInt() + shadow * 2
    }

    /** Keeps the whole window on a turned screen, and puts it back when the screen turns back. */
    fun onScreenChanged() {
        val now = windowManager.screenInfo(context)
        if (now == screen) return
        screen = now
        Log.i(TAG, "Fitting $key to a ${now.width}x${now.height} screen")
        endKeyboardFit()
        keyboardTop = 0
        val bottom = now.height - now.bottomInset
        val (w, h) = WindowGeometry.clampSize(chosen.width, chosen.height, now.width, bottom, minWidth, minHeight, now.topInset)
        if (w != cardWidth || h != cardHeight) {
            previewResize(w, h)
            commitResize()
        }
        val placed = WindowGeometry.fitOnScreen(Bounds(chosen.x, chosen.y, w, h), now.width, bottom, now.topInset)
        params.x = placed.x - shadow
        params.y = placed.y - shadow
        update()
        chipParams?.let { positionChip(it) }
    }

    fun raiseChip() {
        val view = chip ?: return
        windowManager.removeViewImmediate(view)
        windowManager.addView(view, chipParams)
    }

    private fun showChip() {
        if (chip != null) return
        val view = BubbleView(context, icon)
        view.diameter = context.dp(46)
        view.contentDescription = label
        val viewParams = overlayParams(view.viewSize, view.viewSize, FLAGS_FLOATING, "FloatDeck:chip:$key")
        chip = view
        chipParams = viewParams
        positionChip(viewParams)
        view.setOnClickListener { restore() }
        var startX = 0
        var startY = 0
        val drag = DragListener(
            context,
            onStart = {
                startX = viewParams.x
                startY = viewParams.y
            },
            onDrag = { dx, dy ->
                viewParams.x = startX + dx
                viewParams.y = startY + dy
                windowManager.updateViewLayout(view, viewParams)
            },
            onEnd = {},
            onLongPress = { view.post { close() } },
        )
        view.setOnTouchListener(drag)
        view.scaleX = 0.3f
        view.scaleY = 0.3f
        windowManager.addView(view, viewParams)
        view.animate().scaleX(1f).scaleY(1f).setDuration(motionDuration(200)).start()
    }

    private fun positionChip(viewParams: WindowManager.LayoutParams) {
        val screen = windowManager.screenInfo(context)
        val size = viewParams.width
        viewParams.x = screen.width - size + context.dp(4)
        viewParams.y = (screen.height * 0.42f).roundToInt() + host.minimizedSlot(this) * (size - context.dp(4))
        if (chip?.isAttachedToWindow == true) windowManager.updateViewLayout(chip, viewParams)
    }

    private fun removeChip() {
        chip?.let { runCatching { windowManager.removeView(it) } }
        chip = null
        chipParams = null
    }

    /** Do not obscure Android's file picker with floating windows or minimized chips. */
    fun setPickerHidden(hidden: Boolean) {
        if (closed) return
        params.alpha = if (hidden || minimized) 0f else 1f
        params.flags = if (hidden || minimized) params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            else params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        update()
        chipParams?.let { place ->
            place.alpha = if (hidden) 0f else 1f
            place.flags = if (hidden) place.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                else place.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            chip?.let { view -> if (view.isAttachedToWindow) windowManager.updateViewLayout(view, place) }
        }
    }

    protected fun update() {
        if (root.isAttachedToWindow) windowManager.updateViewLayout(root, params)
    }

    fun close() {
        if (closed) return
        closed = true
        onClosing()
        removeChip()
        val finish = Runnable {
            release()
            runCatching { windowManager.removeViewImmediate(root) }
            host.onClosed(this)
        }
        if (minimized || !root.isAttachedToWindow) {
            finish.run()
        } else {
            card.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(motionDuration(140)).withEndAction(finish).start()
        }
    }

    /** Synchronous teardown, used when the service is destroyed. */
    fun dispose() {
        closed = true
        onClosing()
        removeChip()
        release()
        runCatching { windowManager.removeViewImmediate(root) }
    }

    // endregion

    internal companion object {
        const val TAG = "FloatDeck"
        const val MATCH = FrameLayout.LayoutParams.MATCH_PARENT
        const val WRAP = FrameLayout.LayoutParams.WRAP_CONTENT
        private const val MIN_FIT = 0.25f
    }
}

/** The root view of a window, which tells its window about touches and the back key. */
internal class WindowRoot(context: Context) : FrameLayout(context) {
    var onTouchStart: (MotionEvent) -> Unit = {}
    var onTouchEnd: (MotionEvent) -> Unit = {}
    var onFocusChange: (Boolean) -> Unit = {}
    var onTouchOutside: () -> Unit = {}

    /** Set before the window is shown to get back presses while it has the focus. */
    var onBack: (() -> Unit)? = null

    private var backRegistration: Any? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            onTouchOutside()
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) onTouchStart(event)
        val handled = super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP) onTouchEnd(event)
        return handled
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        onFocusChange(hasWindowFocus)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val back = onBack ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backRegistration = BackRegistration.register(this, back)
        }
    }

    override fun onDetachedFromWindow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            backRegistration?.let { BackRegistration.unregister(this, it) }
            backRegistration = null
        }
        super.onDetachedFromWindow()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val back = onBack
        if (back != null && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) back()
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
