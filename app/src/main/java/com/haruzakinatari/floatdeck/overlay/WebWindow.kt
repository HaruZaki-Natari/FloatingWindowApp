package com.haruzakinatari.floatdeck.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.text.InputType
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import android.widget.HorizontalScrollView
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.toArgb
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.haruzakinatari.floatdeck.R
import com.haruzakinatari.floatdeck.floatDeck
import com.haruzakinatari.floatdeck.data.BrowserStore
import com.haruzakinatari.floatdeck.data.AdBlocker
import com.haruzakinatari.floatdeck.data.WebAddress
import com.haruzakinatari.floatdeck.data.WebShortcut
import com.haruzakinatari.floatdeck.integration.MediaGateActivity
import com.haruzakinatari.floatdeck.engine.Bounds
import com.haruzakinatari.floatdeck.ui.theme.DeckColors
import kotlin.math.abs
import java.io.ByteArrayInputStream

/**
 * A web page in a floating window. Needs nothing but "Display over other apps", and like any
 * overlay it can be dragged and resized freely while other apps run underneath.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility", "SetJavaScriptEnabled")
internal class WebWindow(
    context: Context,
    windowManager: WindowManager,
    key: String,
    initial: Bounds,
    host: OverlayFrame.Host,
    private val startUrl: String,
    private val shortcut: WebShortcut?,
) : OverlayFrame(context, windowManager, key, initial, host, "FloatDeck:$key") {

    override val minWidth = context.dp(220)
    override val minHeight = context.dp(220)

    private var name: String = shortcut?.let { context.getString(it.label) } ?: WebAddress.siteOf(startUrl)
    private var picture: Bitmap = siteIcon(context, shortcut)
    override val label: String get() = name
    override val icon: Bitmap get() = picture

    private val webContext = browserContext(context)
    private data class Tab(val page: WebView, var url: String, var title: String, var loading: Boolean = false)
    private val tabs = mutableListOf<Tab>()
    private var web: WebView? = null
    private val tabStrip = LinearLayout(context)
    private val tabScroll = HorizontalScrollView(context)
    private val toolbar = LinearLayout(context)
    private val address = EditText(context)
    private val progress = View(context)

    /** The page, and whatever covers it: a full screen video or a question from the page. */
    private val pages = FrameLayout(context)
    private lateinit var reload: ImageView
    private var loading = false
    private var lastUrl = startUrl
    private val library = BrowserStore(context)
    private var browserPanel: View? = null
    private var finding = false
    private var crashNotice: View? = null
    private var rendererRestarts = 0

    private var fullscreen: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var question: View? = null
    private var answer: ((Boolean) -> Unit)? = null

    private var focusable = false
    private var downX = 0f
    private var downY = 0f
    private var downAt = 0L

    /** Where the window was before it was maximized. */
    private var normalBounds: Bounds? = null

    init {
        params.flags = params.flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        @Suppress("DEPRECATION")
        params.softInputMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        } else {
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }
        // Take the keyboard while the user is using the page, and give it back as soon as they
        // touch something else.
        root.onTouchStart = { event ->
            downX = event.x
            downY = event.y
            downAt = event.eventTime
            if (event.y > shadow + titleHeight) setFocusable(true)
            host.onInteraction()
        }
        root.onTouchEnd = { event ->
            val slop = ViewConfiguration.get(context).scaledTouchSlop
            val tap = event.eventTime - downAt < ViewConfiguration.getLongPressTimeout() &&
                abs(event.x - downX) < slop && abs(event.y - downY) < slop
            root.post { bringToFront() }
            if (tap) showPageKeyboard()
        }
        root.onTouchOutside = { setFocusable(false) }
        root.onBack = ::back
        root.onFocusChange = { focused -> if (focused && address.isFocused) showKeyboard() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Look only once the window has settled: while it moves, the insets, its size and
            // its position can each be from a different moment.
            val follow = Runnable { followKeyboard() }
            root.setOnApplyWindowInsetsListener { _, insets ->
                root.removeCallbacks(follow)
                root.post(follow)
                insets
            }
        }
    }

    fun load(url: String) {
        lastUrl = url
        rendererRestarts = 0
        crashNotice?.let(pages::removeView)
        crashNotice = null
        val page = web
        if (page != null) page.loadUrl(url) else addPage()
    }

    // region layout

    override fun createTitleButtons(): List<View> = listOf(
        button(R.drawable.ic_minimize, R.string.action_minimize) { minimize() },
        button(R.drawable.ic_maximize, R.string.action_maximize) { toggleMaximize() },
        button(R.drawable.ic_close, R.string.action_close) { close() },
    )

    override fun createContent(width: Int, height: Int): View {
        val column = LinearLayout(context)
        column.orientation = LinearLayout.VERTICAL
        column.addView(buildTabs(), LinearLayout.LayoutParams(MATCH, context.dp(36)))
        column.addView(buildToolbar(), LinearLayout.LayoutParams(MATCH, context.dp(40)))
        column.addView(progress, LinearLayout.LayoutParams(MATCH, context.dp(2)))
        column.addView(pages, LinearLayout.LayoutParams(MATCH, 0, 1f))
        progress.visibility = View.INVISIBLE
        addPage()
        return column
    }

    private fun buildTabs(): View {
        tabStrip.orientation = LinearLayout.HORIZONTAL
        tabStrip.gravity = Gravity.CENTER_VERTICAL
        tabScroll.isHorizontalScrollBarEnabled = false
        tabScroll.addView(tabStrip)
        return tabScroll
    }

    private fun refreshTabs() {
        tabStrip.removeAllViews()
        val palette = DeckColors.palette
        tabs.forEach { tab ->
            val active = tab.page === web
            val row = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                background = roundRect((if (active) palette.surfaceHigh else palette.titleBar).toArgb(), context.dpF(10f))
            }
            val title = TextView(context).apply {
                text = tab.title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor((if (active) palette.onSurface else palette.muted).toArgb())
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(context.dp(10), 0, context.dp(4), 0)
                contentDescription = tab.title
                setOnClickListener { selectTab(tab) }
            }
            row.addView(title, LinearLayout.LayoutParams(context.dp(90), MATCH))
            row.addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_close)
                setColorFilter(palette.muted.toArgb())
                setPadding(context.dp(7), context.dp(7), context.dp(7), context.dp(7))
                background = circleRipple()
                contentDescription = context.getString(R.string.browser_close_tab)
                setOnClickListener { closeTab(tab) }
            }, LinearLayout.LayoutParams(context.dp(28), context.dp(28)))
            tabStrip.addView(row, LinearLayout.LayoutParams(WRAP, context.dp(32)).apply { marginEnd = context.dp(3) })
        }
        val add = TextView(context).apply {
            text = "+"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(palette.primary.toArgb())
            contentDescription = context.getString(R.string.browser_new_tab)
            setOnClickListener {
                if (tabs.size >= MAX_TABS) Toast.makeText(context, R.string.browser_tab_limit, Toast.LENGTH_SHORT).show()
                else runCatching { addPage(WebShortcut.BROWSER.url) }
                    .onFailure { Toast.makeText(context, R.string.toast_web_unavailable, Toast.LENGTH_LONG).show() }
            }
        }
        tabStrip.addView(add, LinearLayout.LayoutParams(context.dp(36), context.dp(32)))
    }

    private fun selectTab(tab: Tab) {
        if (tab !in tabs) return
        if (fullscreen != null) leaveFullscreen()
        closeBrowserPanel()
        if (web != null && web !== tab.page) {
            hideKeyboard()
            address.clearFocus()
        }
        tabs.forEach { it.page.visibility = if (it === tab) View.VISIBLE else View.GONE }
        web = tab.page
        lastUrl = tab.url
        loading = tab.loading
        reload.setImageResource(if (loading) R.drawable.ic_close else R.drawable.ic_reload)
        if (!address.isFocused) address.setText(if (tab.url == WebShortcut.BROWSER.url) "" else tab.url)
        name = tab.title
        setTitle(name)
        progress.visibility = if (loading) View.VISIBLE else View.INVISIBLE
        refreshTabs()
    }

    private fun closeTab(tab: Tab) {
        if (tab !in tabs) return
        val wasActive = tab.page === web
        if (wasActive && fullscreen != null) leaveFullscreen()
        val index = tabs.indexOf(tab)
        tabs.remove(tab)
        FilePickerBroker.release(context, tab.page)
        pages.removeView(tab.page)
        tab.page.stopLoading()
        tab.page.destroy()
        if (tabs.isEmpty()) {
            web = null
            lastUrl = WebShortcut.BROWSER.url
            addPage(lastUrl)
        } else if (wasActive) selectTab(tabs[index.coerceAtMost(tabs.lastIndex)])
        else refreshTabs()
    }

    private fun buildToolbar(): View {
        toolbar.orientation = LinearLayout.HORIZONTAL
        toolbar.gravity = Gravity.CENTER_VERTICAL
        toolbar.setPadding(context.dp(4), 0, context.dp(4), 0)
        toolbar.addView(button(R.drawable.ic_back, R.string.action_back, 32) { web?.goBack() })
        toolbar.addView(button(R.drawable.ic_forward, R.string.action_forward, 32) { web?.goForward() })

        address.isSingleLine = true
        address.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        address.useDeckFont(500)
        address.hint = context.getString(R.string.web_address_hint)
        address.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        address.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        address.setSelectAllOnFocus(true)
        address.setPadding(context.dp(12), 0, context.dp(12), 0)
        address.contentDescription = context.getString(R.string.web_address_hint)
        address.setOnClickListener { showKeyboard() }
        address.setOnEditorActionListener { _, action, event ->
            val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
            if (action == EditorInfo.IME_ACTION_GO || enter) {
                navigate()
                true
            } else {
                false
            }
        }
        toolbar.addView(address, LinearLayout.LayoutParams(0, context.dp(30), 1f))

        reload = button(R.drawable.ic_reload, R.string.action_reload, 32) {
            if (loading) web?.stopLoading() else web?.reload()
        }
        toolbar.addView(reload)
        toolbar.addView(button(R.drawable.ic_more, R.string.browser_menu, 32) { showBrowserMenu() })
        return toolbar
    }

    override fun restyle() {
        super.restyle()
        val palette = DeckColors.palette
        toolbar.setBackgroundColor(palette.titleBar.toArgb())
        tabScroll.setBackgroundColor(palette.titleBar.toArgb())
        refreshTabs()
        address.background = roundRect(palette.surfaceHigh.toArgb(), context.dpF(15f))
        address.setTextColor(palette.onSurface.toArgb())
        address.setHintTextColor(palette.muted.toArgb())
        progress.setBackgroundColor(palette.primary.toArgb())
        pages.setBackgroundColor(palette.surface.toArgb())
    }

    override fun previewContentSize(width: Int, height: Int) {
        // Stretch the page while dragging; it is laid out once, on release.
        val page = web ?: return
        if (page.layoutParams.width == MATCH) page.layoutParams = FrameLayout.LayoutParams(page.width, page.height)
        page.pivotX = 0f
        page.pivotY = 0f
        page.scaleX = width / page.layoutParams.width.coerceAtLeast(1).toFloat()
        page.scaleY = (height - context.dp(78)) / page.layoutParams.height.coerceAtLeast(1).toFloat()
    }

    override fun commitContentSize(width: Int, height: Int) {
        val page = web ?: return
        page.scaleX = 1f
        page.scaleY = 1f
        page.layoutParams = FrameLayout.LayoutParams(MATCH, MATCH)
    }

    // endregion

    // region window

    private fun toggleMaximize() {
        val screen = windowManager.screenInfo(context)
        val full = Bounds(0, screen.topInset, screen.width, screen.height - screen.topInset - screen.bottomInset)
        val previous = normalBounds
        beforeKeyboard = null
        if (previous != null && bounds == full) {
            normalBounds = null
            setBounds(previous)
        } else {
            normalBounds = bounds
            setBounds(full)
        }
    }

    override fun minimize() {
        setFocusable(false)
        super.minimize()
    }

    private fun setFocusable(value: Boolean) {
        if (focusable == value || closed) return
        focusable = value
        params.flags = if (value) {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (!value) {
            hideKeyboard()
            address.clearFocus()
        }
        update()
    }

    private fun showKeyboard() {
        address.postDelayed({
            if (closed || !focusable) return@postDelayed
            address.requestFocus()
            inputMethods().showSoftInput(address, InputMethodManager.SHOW_IMPLICIT)
        }, 80)
    }

    /**
     * The page asks for the keyboard by itself, but is ignored if the window only got the focus
     * from this same tap. So ask again once it has it.
     */
    private fun showPageKeyboard() {
        root.postDelayed({
            val page = web ?: return@postDelayed
            if (!closed && focusable && page.isFocused && page.onCheckIsTextEditor()) {
                inputMethods().showSoftInput(page, 0)
            }
        }, 250)
    }

    private fun hideKeyboard() {
        inputMethods().hideSoftInputFromWindow(root.windowToken, 0)
    }

    private fun inputMethods() = context.getSystemService(InputMethodManager::class.java)

    @RequiresApi(Build.VERSION_CODES.R)
    private fun followKeyboard() {
        val insets = root.rootWindowInsets ?: return
        if (closed || !insets.isVisible(WindowInsets.Type.ime())) {
            onKeyboard(0)
            return
        }
        val overlap = insets.getInsets(WindowInsets.Type.ime()).bottom
        if (overlap <= 0) return
        val screen = windowManager.screenInfo(context)
        // Where the window is now; params may already be ahead of it.
        val place = IntArray(2)
        root.getLocationOnScreen(place)
        onKeyboard(minOf(place[1] + root.height, screen.height) - overlap)
    }

    /** A page reflows without losing anything, so it really shrinks above the keyboard. */
    override fun fitAbove(limit: Int) {
        val home = beforeKeyboard ?: bounds
        val topInset = windowManager.screenInfo(context).topInset
        val height = minOf(home.height, limit - topInset).coerceAtLeast(minOf(home.height, minHeight))
        val y = minOf(home.y, limit - height).coerceAtLeast(topInset)
        if (height == home.height && y == home.y) {
            endKeyboardFit()
            return
        }
        beforeKeyboard = home
        setBounds(Bounds(home.x, y, home.width, height))
    }

    override fun endKeyboardFit() {
        val home = beforeKeyboard ?: return
        beforeKeyboard = null
        setBounds(home)
    }

    private fun back() {
        val page = web
        when {
            question != null -> reply(false)
            browserPanel != null -> closeBrowserPanel()
            fullscreen != null -> leaveFullscreen()
            page != null && page.canGoBack() -> page.goBack()
            else -> setFocusable(false)
        }
    }

    override fun release() {
        reply(false)
        closeBrowserPanel()
        fullscreen?.let(pages::removeView)
        fullscreen = null
        fullscreenCallback = null
        tabs.toList().forEach {
            FilePickerBroker.release(context, it.page)
            pages.removeView(it.page)
            it.page.stopLoading()
            it.page.destroy()
        }
        tabs.clear()
        web = null
        CookieManager.getInstance().flush()
    }

    // endregion

    // region page

    private fun addPage(url: String = lastUrl) {
        val page = WebView(webContext)
        val tab = Tab(page, url, context.getString(R.string.browser_new_tab_title))
        tabs.add(tab)
        page.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        page.webViewClient = client
        page.webChromeClient = chrome
        page.setDownloadListener { url, _, _, mime, _ ->
            if (opensAsMedia(mime, url)) {
                MediaGateActivity.start(context, MediaGateActivity.GALLERY, null)
            } else {
                openOutside(url)
            }
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(page, PICKER_GUARD, setOf("*"))
        }
        pages.addView(page, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        selectTab(tab)
        if (url == WebShortcut.BROWSER.url) {
            page.loadDataWithBaseURL(null, BROWSER_HOME, "text/html", "UTF-8", null)
        } else page.loadUrl(url)
    }

    private fun navigate() {
        val url = WebAddress.fromInput(address.text.toString(), context.floatDeck.settings.current.searchProvider) ?: return
        hideKeyboard()
        address.clearFocus()
        web?.requestFocus()
        load(url)
    }

    /** A compact library inside the overlay, so it works without opening an Activity. */
    private fun showBrowserMenu() {
        closeBrowserPanel()
        hideKeyboard()
        address.clearFocus()
        val palette = DeckColors.palette
        val scrim = FrameLayout(context).apply {
            setBackgroundColor(0xAA000000.toInt())
            isClickable = true
            setOnClickListener { closeBrowserPanel() }
        }
        val scroll = ScrollView(context).apply {
            background = roundRect(palette.surface.toArgb(), context.dpF(18f))
            isFillViewport = false
            isClickable = true
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(16))
        }
        fun heading(text: String) {
            content.addView(TextView(context).apply {
                this.text = text
                setTextColor(palette.onSurface.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                useDeckFont(700)
                setPadding(0, context.dp(12), 0, context.dp(6))
            })
        }
        fun action(text: String, onClick: () -> Unit): TextView = TextView(context).apply {
            this.text = text
            setTextColor(palette.primary.toArgb())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            useDeckFont(700)
            setPadding(context.dp(10), context.dp(10), context.dp(10), context.dp(10))
            background = roundRect(palette.surfaceHigh.toArgb(), context.dpF(12f))
            setOnClickListener { onClick() }
        }
        fun row(page: BrowserStore.Page, removable: Boolean) {
            val line = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
            val label = TextView(context).apply {
                text = page.title.ifBlank { page.url }
                setTextColor(palette.onSurface.toArgb())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(context.dp(4), context.dp(9), context.dp(4), context.dp(9))
                contentDescription = "${page.title} ${page.url}"
                setOnClickListener { closeBrowserPanel(); load(page.url) }
            }
            line.addView(label, LinearLayout.LayoutParams(0, WRAP, 1f))
            if (removable) line.addView(button(R.drawable.ic_close, R.string.browser_remove_bookmark, 32) {
                library.toggleBookmark(page.url, page.title)
                showBrowserMenu()
            })
            content.addView(line)
        }
        heading(context.getString(R.string.browser_library))
        val currentUrl = web?.url ?: lastUrl
        val saved = library.isBookmarked(currentUrl)
        content.addView(action(context.getString(if (saved) R.string.browser_remove_current else R.string.browser_save_page)) {
            library.toggleBookmark(currentUrl, web?.title ?: currentUrl)
            showBrowserMenu()
        })
        content.addView(action(context.getString(R.string.browser_share)) {
            closeBrowserPanel()
            sharePage(currentUrl)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = context.dp(6) })
        content.addView(action(context.getString(R.string.browser_find)) {
            closeBrowserPanel()
            showFindBar()
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = context.dp(6) })
        content.addView(action(context.getString(R.string.browser_open_external)) {
            closeBrowserPanel()
            openOutside(currentUrl)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = context.dp(6) })
        heading(context.getString(R.string.browser_text_size))
        val sizes = LinearLayout(context)
        listOf(75, 100, 125).forEach { size ->
            sizes.addView(action("$size%") {
                web?.settings?.textZoom = size
                closeBrowserPanel()
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { marginEnd = context.dp(4) })
        }
        content.addView(sizes)
        heading(context.getString(R.string.browser_bookmarks))
        val bookmarks = library.bookmarks()
        if (bookmarks.isEmpty()) heading(context.getString(R.string.browser_no_bookmarks))
        else bookmarks.forEach { row(it, true) }
        heading(context.getString(R.string.browser_history))
        val history = library.history()
        if (history.isEmpty()) heading(context.getString(R.string.browser_no_history))
        else {
            content.addView(action(context.getString(R.string.browser_clear_history)) {
                closeBrowserPanel()
                ask(context.getString(R.string.browser_clear_history_confirm), cancelable = true) { yes ->
                    if (yes) library.clearHistory()
                }
            })
            history.forEach { row(it, false) }
        }
        scroll.addView(content)
        scrim.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH).apply {
            setMargins(context.dp(12), context.dp(12), context.dp(12), context.dp(12))
        })
        pages.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
        browserPanel = scrim
    }

    private fun closeBrowserPanel() {
        if (finding) {
            web?.clearMatches()
            hideKeyboard()
            finding = false
        }
        browserPanel?.let(pages::removeView)
        browserPanel = null
    }

    private fun showFindBar() {
        val palette = DeckColors.palette
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(4), 0, context.dp(4), 0)
            setBackgroundColor(palette.surfaceHigh.toArgb())
        }
        val query = EditText(context).apply {
            isSingleLine = true
            hint = context.getString(R.string.browser_find_hint)
            setTextColor(palette.onSurface.toArgb())
            setHintTextColor(palette.muted.toArgb())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            contentDescription = hint
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    if (s.isNullOrEmpty()) web?.clearMatches() else web?.findAllAsync(s.toString())
                }
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        bar.addView(query, LinearLayout.LayoutParams(0, context.dp(42), 1f))
        bar.addView(button(R.drawable.ic_back, R.string.browser_find_previous, 32) { web?.findNext(false) })
        bar.addView(button(R.drawable.ic_forward, R.string.browser_find_next, 32) { web?.findNext(true) })
        bar.addView(button(R.drawable.ic_close, R.string.action_close, 32) { closeBrowserPanel() })
        finding = true
        browserPanel = bar
        pages.addView(bar, FrameLayout.LayoutParams(MATCH, context.dp(42), Gravity.TOP))
        setFocusable(true)
        query.requestFocus()
        query.postDelayed({ if (!closed && finding) inputMethods().showSoftInput(query, InputMethodManager.SHOW_IMPLICIT) }, 100)
    }

    private fun sharePage(url: String) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return
        runCatching {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
            context.startActivity(Intent.createChooser(send, context.getString(R.string.browser_share))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Toast.makeText(context, R.string.browser_share_failed, Toast.LENGTH_SHORT).show() }
    }

    private fun openOutside(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Log.w(TAG, "Nothing opens $url", it) }
    }

    /** A download of a photo or video opens in the gallery window instead of another app. */
    private fun opensAsMedia(mime: String?, url: String): Boolean {
        if (mime != null && (mime.startsWith("image/") || mime.startsWith("video/"))) return true
        val path = runCatching { Uri.parse(url).path?.lowercase() }.getOrNull() ?: return false
        return MEDIA_EXTENSIONS.any { path.endsWith(it) }
    }

    private val client = object : WebViewClient() {
        // WebView invokes this off the UI thread. It uses only the immutable settings snapshot and
        // a bundled list; no network lookup or UI operation is performed here.
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (!context.floatDeck.settings.current.blockAds || !AdBlocker.blocks(request.url.host)) return null
            val mainPage = request.isForMainFrame
            val body = if (mainPage) "<!doctype html><title>Blocked</title><p>FloatDeck blocked this advertising domain. You can turn ad blocking off in Settings.</p>" else ""
            return WebResourceResponse(
                if (mainPage) "text/html" else "text/plain", "UTF-8",
                if (mainPage) 200 else 204, if (mainPage) "OK" else "No Content",
                mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)),
            )
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (request.isForMainFrame && context.floatDeck.settings.current.blockAds && AdBlocker.blocks(request.url.host)) {
                Toast.makeText(context, R.string.browser_ad_blocked, Toast.LENGTH_SHORT).show()
                return true
            }
            return when (request.url.scheme?.lowercase()) {
                "https", "about", "data", "blob" -> false
                "http" -> {
                    val secure = WebAddress.upgrade(url)
                    if (secure != url) view.loadUrl(secure)
                    secure != url
                }

                "mailto", "tel", "sms", "geo" -> {
                    openOutside(url)
                    true
                }

                // Pages try to jump into their own apps. Stay in the window.
                "intent" -> {
                    runCatching { Intent.parseUri(url, Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url") }
                        .getOrNull()?.takeIf { it.startsWith("https://") }?.let(view::loadUrl)
                    true
                }

                else -> true
            }
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            tabs.firstOrNull { it.page === view }?.loading = true
            if (view === web) {
                loading = true
                reload.setImageResource(R.drawable.ic_close)
            }
        }

        override fun onPageFinished(view: WebView, url: String) {
            tabs.firstOrNull { it.page === view }?.loading = false
            if (url == view.url && context.floatDeck.settings.current.recordBrowserHistory) {
                library.addHistory(url, view.title ?: url)
            }
            if (view === web) {
                loading = false
                reload.setImageResource(R.drawable.ic_reload)
            }
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                view.evaluateJavascript(PICKER_GUARD, null)
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            val tab = tabs.firstOrNull { it.page === view } ?: return
            val shown = if (tab.url == WebShortcut.BROWSER.url && url.startsWith("data:")) WebShortcut.BROWSER.url else url
            tab.url = shown
            if (view === web) {
                lastUrl = shown
                if (!address.isFocused) address.setText(if (shown == WebShortcut.BROWSER.url) "" else shown)
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            val tab = tabs.firstOrNull { it.page === view } ?: return true
            val wasActive = view === web
            tabs.remove(tab)
            FilePickerBroker.release(context, view)
            pages.removeView(view)
            view.destroy()
            if (wasActive) {
                web = null
                lastUrl = tab.url
                if (tabs.isNotEmpty()) selectTab(tabs.last())
                else if (!closed) {
                    loading = false
                    reload.setImageResource(R.drawable.ic_reload)
                    progress.visibility = View.INVISIBLE
                    refreshTabs()
                    val notice = TextView(context).apply {
                        setText(R.string.browser_page_crashed)
                        setTextColor(DeckColors.OnSurface.toArgb())
                        gravity = Gravity.CENTER
                        setPadding(context.dp(20), context.dp(20), context.dp(20), context.dp(20))
                        setOnClickListener { load(lastUrl) }
                    }
                    crashNotice = notice
                    pages.addView(notice, FrameLayout.LayoutParams(MATCH, MATCH))
                }
            } else refreshTabs()
            return true
        }
    }

    private val chrome = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            if (view !== web) return
            progress.visibility = if (newProgress < 100) View.VISIBLE else View.INVISIBLE
            progress.pivotX = 0f
            progress.scaleX = newProgress / 100f
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            if (title.isNullOrBlank() || title.startsWith("http")) return
            val tab = tabs.firstOrNull { it.page === view } ?: return
            tab.title = title
            if (view === web) {
                name = title
                setTitle(title)
            }
            refreshTabs()
        }

        override fun onReceivedIcon(view: WebView, favicon: Bitmap?) {
            if (view !== web || favicon == null || favicon.width < 32 || shortcut != null) return
            picture = favicon
            setIcon(favicon)
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            leaveFullscreen()
            fullscreen = view
            fullscreenCallback = callback
            toolbar.visibility = View.GONE
            tabScroll.visibility = View.GONE
            progress.visibility = View.GONE
            web?.visibility = View.INVISIBLE
            pages.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
        }

        override fun onHideCustomView() {
            leaveFullscreen()
        }

        override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult): Boolean {
            ask(message, cancelable = false) { result.confirm() }
            return true
        }

        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult): Boolean {
            ask(message, cancelable = true) { yes -> if (yes) result.confirm() else result.cancel() }
            return true
        }

        override fun onJsPrompt(
            view: WebView,
            url: String,
            message: String,
            defaultValue: String?,
            result: JsPromptResult,
        ): Boolean {
            result.cancel()
            return true
        }

        override fun onJsBeforeUnload(view: WebView, url: String, message: String, result: JsResult): Boolean {
            result.confirm()
            return true
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: FileChooserParams,
        ): Boolean {
            if (webView !== web || closed) {
                filePathCallback.onReceiveValue(null)
                return true
            }
            val accept = fileChooserParams.acceptTypes
            if (FilePickerWindow.handles(accept)) {
                FileChoice.set(filePathCallback, fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                MediaGateActivity.start(context, MediaGateActivity.PICK, accept)
            } else {
                // Anything a MediaStore grid cannot show goes back to Android's document picker.
                FilePickerBroker.pick(context, webView, accept,
                    fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE) { files ->
                    filePathCallback.onReceiveValue(files?.toTypedArray())
                }
            }
            return true
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            request.deny()
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            callback.invoke(origin, false, false)
        }
    }

    private fun leaveFullscreen() {
        val view = fullscreen ?: return
        fullscreen = null
        pages.removeView(view)
        web?.visibility = View.VISIBLE
        toolbar.visibility = View.VISIBLE
        tabScroll.visibility = View.VISIBLE
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
    }

    /** A page's alert or confirm box, drawn inside the window. */
    private fun ask(message: String, cancelable: Boolean, onAnswer: (Boolean) -> Unit) {
        reply(false)
        val palette = DeckColors.palette
        val scrim = FrameLayout(context)
        scrim.setBackgroundColor(0x99000000.toInt())
        scrim.isClickable = true

        val box = LinearLayout(context)
        box.orientation = LinearLayout.VERTICAL
        box.background = roundRect(palette.surfaceHigh.toArgb(), context.dpF(16f))
        box.setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(8))
        val text = TextView(context)
        text.text = message
        text.setTextColor(palette.onSurface.toArgb())
        text.textSize = 14f
        text.maxLines = 8
        text.useDeckFont(500)
        box.addView(text, LinearLayout.LayoutParams(MATCH, WRAP))

        val row = LinearLayout(context)
        row.gravity = Gravity.END
        if (cancelable) row.addView(choice(android.R.string.cancel, palette.muted.toArgb()) { reply(false) })
        row.addView(choice(android.R.string.ok, palette.primary.toArgb()) { reply(true) })
        box.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))

        val place = FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER)
        place.setMargins(context.dp(20), 0, context.dp(20), 0)
        scrim.addView(box, place)
        pages.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
        question = scrim
        answer = onAnswer
    }

    private fun choice(label: Int, color: Int, onClick: () -> Unit): TextView {
        val view = TextView(context)
        view.setText(label)
        view.setTextColor(color)
        view.textSize = 14f
        view.useDeckFont(700)
        view.setPadding(context.dp(14), context.dp(10), context.dp(14), context.dp(10))
        view.setOnClickListener { onClick() }
        return view
    }

    private fun reply(yes: Boolean) {
        val pending = answer ?: return
        answer = null
        question?.let(pages::removeView)
        question = null
        pending(yes)
    }

    // endregion

    private companion object {
        const val MAX_TABS = 4
        const val BROWSER_HOME = """<!doctype html><meta name="viewport" content="width=device-width, initial-scale=1"><title>FloatDeck Browser</title><style>body{background:#121521;color:#f5f5ff;font:16px sans-serif;text-align:center;padding:36px 18px}h2{color:#ae9cff}p{color:#b6bdd0}</style><h2>FloatDeck Browser</h2><p>Search or type an address above</p>"""
        /** Photo and video endings a download with no usable type still opens in the gallery. */
        val MEDIA_EXTENSIONS = setOf(
            ".jpg", ".jpeg", ".png", ".gif", ".webp", ".avif", ".heic", ".heif", ".bmp",
            ".mp4", ".webm", ".mkv", ".mov", ".m4v", ".3gp", ".avi", ".mpeg", ".mpg",
        )
        /**
         * A window without an activity can't open the dialogs and pop-ups some fields need. Date
         * and colour fields become plain fields, multiple selections single ones, and a drop-down
         * list shows its choices inside the page.
         */
        const val PICKER_GUARD = """(() => {
  if (window.__floatdeck) return;
  window.__floatdeck = true;
  const tame = (event) => {
    const field = event.target;
    if (!field || !field.tagName) return;
    if (field.tagName === 'SELECT' && field.multiple) field.multiple = false;
    if (field.tagName === 'INPUT' && /^(date|time|datetime-local|month|week|color)$/.test(field.type)) {
      field.type = 'text';
    }
  };
  ['touchstart', 'mousedown', 'focus'].forEach((name) => document.addEventListener(name, tame, true));

  let sheet = null;
  const close = () => {
    if (sheet) sheet.remove();
    sheet = null;
  };
  const make = (tag, style, text) => {
    const element = document.createElement(tag);
    element.style.cssText = style;
    if (text) element.textContent = text;
    return element;
  };
  const fill = 'position:fixed;top:0;left:0;right:0;bottom:0;';
  const choose = (select) => {
    close();
    const dark = matchMedia('(prefers-color-scheme: dark)').matches;
    sheet = make('div', fill + 'z-index:2147483647');
    const back = make('div', fill + 'display:flex;align-items:center;justify-content:center;' +
      'background:rgba(0,0,0,.55)');
    const list = make('div', 'width:84%;max-height:84%;overflow:auto;border-radius:12px;padding:6px 0;' +
      (dark ? 'background:#22252f;color:#fff' : 'background:#fff;color:#111'));
    let group = null;
    Array.from(select.options).forEach((option, index) => {
      const parent = option.parentElement;
      if (parent && parent.tagName === 'OPTGROUP' && parent !== group) {
        group = parent;
        list.appendChild(make('div', 'padding:10px 16px 4px;font:12px sans-serif;opacity:.6', parent.label));
      }
      const current = index === select.selectedIndex;
      const item = make('button', 'display:block;width:100%;border:0;margin:0;padding:12px 16px;' +
        'text-align:left;font:16px sans-serif;color:inherit;' +
        'background:' + (current ? 'rgba(128,128,128,.3)' : 'transparent') +
        (option.disabled ? ';opacity:.4' : ''), option.label);
      item.type = 'button';
      item.disabled = option.disabled;
      item.addEventListener('click', (event) => {
        event.stopPropagation();
        close();
        if (current) return;
        select.selectedIndex = index;
        select.dispatchEvent(new Event('input', {bubbles: true}));
        select.dispatchEvent(new Event('change', {bubbles: true}));
      });
      list.appendChild(item);
    });
    back.addEventListener('click', (event) => {
      event.stopPropagation();
      close();
    });
    back.appendChild(list);
    sheet.attachShadow({mode: 'open'}).appendChild(back);
    (document.fullscreenElement || document.body || document.documentElement).appendChild(sheet);
  };
  document.addEventListener('mousedown', (event) => {
    const target = event.composedPath()[0];
    const select = target && target.closest && target.closest('select');
    if (!select || select.multiple || select.disabled) return;
    event.preventDefault();
    // After the rest of the tap, so that it doesn't land on a choice.
    setTimeout(() => choose(select), 0);
  }, true);
})();"""
    }
}

/** WebView tells pages whether to be light or dark by its context's theme. */
private fun browserContext(base: Context): Context {
    val theme = if (DeckColors.palette.isLight) {
        android.R.style.Theme_Material_Light
    } else {
        android.R.style.Theme_Material
    }
    return ContextThemeWrapper(base, theme)
}

/** A round badge for a site, until the site shows its own icon. */
private fun siteIcon(context: Context, shortcut: WebShortcut?): Bitmap {
    val size = 96
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (shortcut?.color ?: 0xFF5B7CFA).toInt() }
    canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
    val glyph = context.getDrawable(shortcut?.icon ?: R.drawable.ic_globe)!!.mutate()
    glyph.setTint(Color.WHITE)
    glyph.setBounds(22, 22, size - 22, size - 22)
    glyph.draw(canvas)
    return bitmap
}
