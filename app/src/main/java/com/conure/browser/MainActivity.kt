// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : AppCompatActivity(), BrowserHost {
    private lateinit var app: App

    private lateinit var root: FrameLayout
    private lateinit var topBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var securityButton: ImageButton
    private lateinit var reloadButton: ImageButton
    private lateinit var backButton: ImageButton
    private lateinit var forwardButton: ImageButton
    private lateinit var tabCount: TextView
    private lateinit var address: EditText
    private lateinit var progress: ProgressBar
    private lateinit var pages: FrameLayout
    private lateinit var home: HomeView
    private lateinit var errorView: LinearLayout
    private lateinit var suggestionScroll: ScrollView
    private lateinit var suggestionList: LinearLayout

    private val handler = Handler(Looper.getMainLooper())
    private var suggestionRound = 0
    private var shownHomeFor = -1L
    private var historyStamp = 0L

    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var afterPermission: ((Map<String, Boolean>) -> Unit)? = null
    private var promptOpen = false

    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val clip = data?.clipData
        val uris = if (result.resultCode == RESULT_OK && clip != null) {
            (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }.toTypedArray()
        } else {
            WebChromeClient.FileChooserParams.parseResult(result.resultCode, data)
        }
        fileCallback?.onReceiveValue(uris)
        fileCallback = null
    }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
            val next = afterPermission
            afterPermission = null
            next?.invoke(granted)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as App
        Profiles.deleteLeftovers(app.prefs)
        historyStamp = app.prefs.number(Prefs.HISTORY_CLEARED)
        buildLayout()
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })
        if (Tabs.all.isEmpty()) newTab(false)
        if (Tabs.current == null) Tabs.currentId = Tabs.all.last().id
        if (savedInstanceState == null) handleIntent(intent)
        showCurrent()
        askAboutListUpdates()
    }

    /** Conure makes no connections of its own until the user agrees. */
    private fun askAboutListUpdates() {
        if (app.prefs.raw.contains(Prefs.AUTO_UPDATE)) return
        MaterialAlertDialogBuilder(this)
            .setTitle("Keep blocking up to date?")
            .setMessage(
                "Conure can download filter lists from easylist.to and ublockorigin.github.io every 4 days. " +
                    "Those servers see your IP address. Without this, only a small built-in list is used. " +
                    "You can change it later in Conure Shield."
            )
            .setPositiveButton("Turn on") { _, _ ->
                app.prefs.setFlag(Prefs.AUTO_UPDATE, true)
                app.shield.autoUpdate(app.network)
            }
            .setNegativeButton("Not now") { _, _ -> app.prefs.setFlag(Prefs.AUTO_UPDATE, false) }
            .show()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** Only http and https addresses are accepted from other apps. */
    private fun handleIntent(intent: Intent?) {
        val url = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.dataString
            ACTION_OPEN -> intent.getStringExtra(EXTRA_URL)
            else -> null
        } ?: return
        if (!UrlUtils.isWebUrl(url)) return
        val current = Tabs.current
        if (current != null && current.url.isBlank()) {
            open(url)
        } else {
            openInNewTab(url, intent?.action == ACTION_OPEN && current?.isPrivate == true)
        }
    }

    // ---------- Layout ----------

    private fun buildLayout() {
        root = FrameLayout(this)
        root.isFocusableInTouchMode = true
        val screen = column()
        root.addView(screen, FrameLayout.LayoutParams(MATCH, MATCH))

        topBar = row().apply { setPadding(dp(6), dp(6), dp(6), dp(6)) }
        securityButton = iconButton(R.drawable.ic_search, "Site information") { showSiteInfo() }
        reloadButton = iconButton(R.drawable.ic_reload, "Reload or stop") { reloadOrStop() }
        address = EditText(this).apply {
            hint = "Search or enter address"
            isSingleLine = true
            textSize = 15f
            background = null
            setTextColor(color(R.color.text))
            setHintTextColor(color(R.color.text_muted))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setSelectAllOnFocus(true)
            setOnEditorActionListener { _, actionId, event ->
                val enter = event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN
                if (actionId == EditorInfo.IME_ACTION_GO || enter) {
                    submit(text.toString())
                    true
                } else false
            }
            setOnFocusChangeListener { _, focused -> addressFocus(focused) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    if (address.hasFocus()) suggest(s?.toString().orEmpty())
                }
            })
        }
        val pill = row().apply {
            addView(securityButton, lp(dp(40), dp(44)))
            addView(address, lp(0, dp(44), 1f))
            addView(reloadButton, lp(dp(44), dp(44)))
        }
        topBar.addView(pill, lp(0, WRAP, 1f))
        screen.addView(topBar, lp())

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(color(R.color.accent))
        }
        screen.addView(progress, lp(MATCH, dp(3)))

        val content = FrameLayout(this)
        pages = FrameLayout(this)
        home = HomeView(this, app)
        errorView = column().apply {
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
            isClickable = true
        }
        suggestionList = column()
        suggestionScroll = ScrollView(this).apply {
            addView(suggestionList)
            isClickable = true
            visibility = View.GONE
        }
        listOf(pages, home, errorView, suggestionScroll).forEach {
            content.addView(it, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        screen.addView(content, lp(MATCH, 0, 1f))

        bottomBar = row().apply { setPadding(0, dp(4), 0, dp(4)) }
        backButton = iconButton(R.drawable.ic_back, "Back") { goBack() }
        forwardButton = iconButton(R.drawable.ic_forward, "Forward") { goForward() }
        val homeButton = iconButton(R.drawable.ic_home, "Home") { goHome() }
        tabCount = label("1", 13f, bold = true).apply { gravity = Gravity.CENTER }
        val tabsButton = FrameLayout(this).apply {
            background = pressable(null, 24)
            contentDescription = "Tabs"
            addView(tabCount, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
            setOnClickListener {
                address.clearFocus()
                TabsOverview(this@MainActivity).show()
            }
        }
        val menuButton = iconButton(R.drawable.ic_menu, "Menu") { showMenu() }
        listOf(backButton, forwardButton, homeButton, tabsButton, menuButton).forEach {
            bottomBar.addView(it, lp(0, dp(48), 1f))
        }
        screen.addView(bottomBar, lp())

        // Keep content clear of system bars, display cutouts and the keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            if (fullscreenView == null) view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            else view.setPadding(0, 0, 0, 0)
            insets
        }
    }

    // ---------- Tabs ----------

    fun newTab(isPrivate: Boolean): Boolean {
        if (isPrivate && !Profiles.supported) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Private tabs unavailable")
                .setMessage(
                    "This device's Android System WebView cannot keep private data separate. " +
                        "Update Android System WebView (or Chrome) from your app store and try again."
                )
                .setPositiveButton("OK", null)
                .show()
            return false
        }
        val tab = Tabs.create(isPrivate)
        Tabs.currentId = tab.id
        val homepage = app.prefs.text(Prefs.HOMEPAGE)
        if (!isPrivate && homepage.isNotBlank()) {
            tab.url = homepage
            tab.atHome = false
        }
        showCurrent()
        return true
    }

    fun openInNewTab(url: String, isPrivate: Boolean) {
        if (isPrivate && !Profiles.supported) {
            newTab(true)
            return
        }
        val tab = Tabs.create(isPrivate)
        tab.url = url
        tab.atHome = false
        tab.openedByPage = true
        Tabs.currentId = tab.id
        showCurrent()
    }

    fun closeTab(tab: Tab) {
        destroyWebView(tab, keepState = false)
        Tabs.remove(tab)
        if (tab.isPrivate && Tabs.all.none { it.isPrivate }) Profiles.endPrivateSession()
        if (Tabs.all.isEmpty()) newTab(false) else showCurrent()
    }

    private fun destroyWebView(tab: Tab, keepState: Boolean) {
        val webView = tab.webView ?: return
        if (keepState) {
            tab.savedState = Bundle().also { webView.saveState(it) }
        } else {
            tab.savedState = null
            if (tab.isPrivate) webView.clearCache(true)
        }
        tab.webView = null
        tab.loading = false
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.destroy()
    }

    /** Creates the page view for a tab on demand, restoring its history if it was released. */
    private fun webViewFor(tab: Tab, load: Boolean): WebView {
        tab.webView?.let { return it }
        val webView = WebEngine.create(this, app, tab, this)
        tab.webView = webView
        pages.addView(webView, FrameLayout.LayoutParams(MATCH, MATCH))
        if (load) {
            val restored = tab.savedState?.let { webView.restoreState(it) }
            if (restored == null && tab.url.isNotBlank()) load(tab, tab.url)
        }
        tab.savedState = null
        return webView
    }

    /** Keeps only the most recently used pages in memory. */
    private fun trimMemory(keep: Int) {
        Tabs.all.filter { it.webView != null && it.id != Tabs.currentId }
            .sortedByDescending { it.lastUsed }
            .drop(keep - 1)
            .forEach { destroyWebView(it, keepState = true) }
    }

    fun showCurrent() {
        val tab = Tabs.current ?: return
        tab.lastUsed = System.currentTimeMillis()
        if (!tab.atHome && tab.url.isNotBlank()) webViewFor(tab, load = true)
        Tabs.all.forEach { other ->
            val view = other.webView ?: return@forEach
            if (other.id == tab.id && !tab.atHome) {
                view.visibility = View.VISIBLE
                view.onResume()
            } else {
                view.visibility = View.GONE
                view.onPause()
            }
        }
        trimMemory(MAX_LIVE_PAGES)
        if (tab.isPrivate) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        shownHomeFor = -1
        address.clearFocus()
        refresh(tab)
    }

    // ---------- Navigation ----------

    fun open(url: String) {
        val tab = Tabs.current ?: return
        tab.atHome = false
        tab.url = url
        tab.title = ""
        val existing = tab.webView
        webViewFor(tab, load = false)
        if (existing == null) tab.savedState = null
        load(tab, url)
        showCurrent()
    }

    private fun load(tab: Tab, url: String) {
        tab.error = null
        if (url.startsWith("http://") && insecure(tab, url)) return
        tab.requestPage = url
        tab.webView?.loadUrl(url)
    }

    /** HTTPS-only mode: returns true when an http page was held back. */
    override fun insecure(tab: Tab, url: String): Boolean {
        if (!app.prefs.flag(Prefs.HTTPS_ONLY, false)) return false
        if (UrlUtils.host(url) in insecureAllowed) return false
        tab.url = url
        tab.error = PageError(
            "This site is not using HTTPS",
            "HTTPS-only mode is on. Anything you send to ${UrlUtils.host(url)} could be read or changed on the way.",
            "Continue to HTTP site"
        ) {
            insecureAllowed.add(UrlUtils.host(url))
            tab.error = null
            load(tab, url)
            refresh(tab)
        }
        refresh(tab)
        return true
    }

    private fun submit(input: String) {
        val url = UrlUtils.resolve(input, app.prefs.searchTemplate)
        if (url == null) {
            toast("That address cannot be opened")
            return
        }
        val tab = Tabs.current ?: return
        if (!tab.isPrivate && !UrlUtils.looksLikeAddress(input)) {
            val query = input.trim()
            app.io.execute { app.db.addSearch(query) }
        }
        address.clearFocus()
        open(url)
    }

    fun startTyping() {
        topBar.visibility = View.VISIBLE
        address.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .showSoftInput(address, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun addressFocus(focused: Boolean) {
        val tab = Tabs.current ?: return
        if (focused) {
            address.setText(if (tab.atHome) "" else tab.url)
            address.selectAll()
            suggest("")
            refresh(tab)
        } else {
            suggestionRound++
            suggestionScroll.visibility = View.GONE
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(address.windowToken, 0)
            refresh(tab)
        }
    }

    private fun goBack() {
        val tab = Tabs.current ?: return
        val webView = tab.webView
        when {
            fullscreenView != null -> exitFullscreen()
            address.hasFocus() -> address.clearFocus()
            tab.atHome && tab.url.isNotBlank() -> {
                tab.atHome = false
                showCurrent()
            }
            tab.atHome -> moveTaskToBack(true)
            webView != null && webView.canGoBack() -> {
                tab.error = null
                webView.goBack()
            }
            tab.openedByPage && Tabs.all.size > 1 -> closeTab(tab)
            else -> {
                destroyWebView(tab, keepState = false)
                tab.url = ""
                tab.title = ""
                tab.error = null
                tab.atHome = true
                showCurrent()
            }
        }
    }

    private fun goForward() {
        val tab = Tabs.current ?: return
        if (tab.atHome && tab.url.isNotBlank()) {
            tab.atHome = false
            showCurrent()
        } else {
            tab.error = null
            tab.webView?.goForward()
        }
    }

    private fun goHome() {
        val tab = Tabs.current ?: return
        val homepage = app.prefs.text(Prefs.HOMEPAGE)
        if (!tab.isPrivate && homepage.isNotBlank()) {
            open(homepage)
        } else {
            tab.atHome = true
            showCurrent()
        }
    }

    private fun reloadOrStop() {
        val tab = Tabs.current ?: return
        if (address.hasFocus()) {
            address.setText("")
            return
        }
        val webView = tab.webView ?: return
        if (tab.loading) {
            webView.stopLoading()
            tab.loading = false
        } else {
            tab.error = null
            if (webView.url == null) load(tab, tab.url) else webView.reload()
        }
        refresh(tab)
    }

    // ---------- Screen state ----------

    override fun refresh(tab: Tab) {
        if (tab.id != Tabs.currentId || isDestroyed) return
        val atHome = tab.atHome
        val focused = address.hasFocus()
        topBar.visibility = if (atHome && !focused) View.GONE else View.VISIBLE
        home.visibility = if (atHome) View.VISIBLE else View.GONE
        if (atHome && shownHomeFor != tab.id) {
            home.render(tab.isPrivate)
            shownHomeFor = tab.id
        }
        pages.visibility = if (atHome) View.INVISIBLE else View.VISIBLE
        showError(if (atHome) null else tab.error)

        val barColor = color(if (tab.isPrivate) R.color.private_bg else R.color.bg)
        val iconColor = color(if (tab.isPrivate) R.color.private_text else R.color.text)
        topBar.setBackgroundColor(barColor)
        bottomBar.setBackgroundColor(barColor)
        address.setTextColor(iconColor)
        val options = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            if (tab.isPrivate) EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING else 0
        if (address.imeOptions != options) address.imeOptions = options
        (address.parent as View).background =
            rounded(color(if (tab.isPrivate) R.color.private_surface else R.color.surface_alt), 24)
        for (i in 0 until bottomBar.childCount) {
            (bottomBar.getChildAt(i) as? ImageButton)?.setColorFilter(iconColor)
        }
        reloadButton.setColorFilter(iconColor)
        tabCount.setTextColor(iconColor)
        tabCount.background = rounded(0, 6).apply { setStroke(dp(2), iconColor) }
        tabCount.text = Tabs.all.count { it.isPrivate == tab.isPrivate }.coerceAtMost(99).toString()

        if (!focused) {
            address.setText(
                if (atHome) "" else {
                    val count = tab.blocked.get()
                    UrlUtils.display(tab.url) + if (count > 0) "  ·  $count blocked" else ""
                }
            )
        }
        val secure = tab.url.startsWith("https://") && tab.error == null
        securityButton.setImageResource(
            when {
                focused || atHome -> R.drawable.ic_search
                secure -> R.drawable.ic_lock
                else -> R.drawable.ic_warning
            }
        )
        securityButton.setColorFilter(
            color(
                when {
                    focused || atHome -> R.color.text_muted
                    secure -> R.color.accent
                    else -> R.color.danger
                }
            )
        )
        reloadButton.setImageResource(if (tab.loading || focused) R.drawable.ic_close else R.drawable.ic_reload)
        progress.progress = tab.progress
        progress.visibility = if (tab.loading && !atHome) View.VISIBLE else View.INVISIBLE

        val webView = tab.webView
        setEnabled(backButton, !atHome || tab.url.isNotBlank())
        setEnabled(forwardButton, if (atHome) tab.url.isNotBlank() else webView?.canGoForward() == true)
    }

    private fun setEnabled(button: View, enabled: Boolean) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.35f
    }

    private var shownError: PageError? = null

    private fun showError(error: PageError?) {
        errorView.visibility = if (error == null) View.GONE else View.VISIBLE
        if (error == null || error === shownError) return
        shownError = error
        errorView.removeAllViews()
        errorView.setBackgroundColor(color(R.color.bg))
        errorView.addView(label(error.title, 20f, bold = true).apply { gravity = Gravity.CENTER })
        errorView.addView(
            label(error.message, 15f, R.color.text_muted).apply { gravity = Gravity.CENTER },
            lp().apply { topMargin = dp(12); bottomMargin = dp(24) }
        )
        val button = MaterialButton(this)
        button.text = error.action
        button.isAllCaps = false
        button.setOnClickListener { error.onAction() }
        errorView.addView(button, lp(WRAP, WRAP))
    }

    // ---------- Suggestions ----------

    private fun suggest(typed: String) {
        val round = ++suggestionRound
        val tab = Tabs.current ?: return
        val query = if (typed == tab.url) "" else typed.trim()
        handler.postDelayed({
            if (round != suggestionRound || !address.hasFocus()) return@postDelayed
            app.io.execute {
                val local = if (tab.isPrivate) emptyList() else
                    (app.db.bookmarks(query).take(3) + app.db.history(query, 20))
                        .distinctBy { it.url }.take(6)
                handler.post { showSuggestions(round, local, emptyList()) }
                if (!tab.isPrivate && query.length > 1 && app.prefs.flag(Prefs.SUGGEST, false) &&
                    !UrlUtils.looksLikeAddress(query)
                ) {
                    app.network.execute {
                        val remote = fetchSuggestions(query)
                        handler.post { showSuggestions(round, local, remote) }
                    }
                }
            }
        }, 180)
    }

    private fun fetchSuggestions(query: String): List<String> {
        val template = app.prefs.suggestTemplate
        if (template.isEmpty()) return emptyList()
        return try {
            val connection = URL(UrlUtils.searchUrl(query, template)).openConnection() as HttpURLConnection
            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            try {
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val words = JSONArray(body).getJSONArray(1)
                (0 until minOf(words.length(), 5)).map { words.getString(it) }
            } finally {
                connection.disconnect()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun showSuggestions(round: Int, local: List<Entry>, remote: List<String>) {
        if (round != suggestionRound || !address.hasFocus()) return
        suggestionList.removeAllViews()
        suggestionScroll.setBackgroundColor(color(R.color.bg))
        fun add(title: String, detail: String, onClick: () -> Unit) {
            val item = column().apply {
                background = pressable(null, 0)
                setPadding(dp(24), dp(12), dp(24), dp(12))
                addView(label(title, 15f, lines = 1))
                if (detail.isNotEmpty()) addView(label(detail, 12f, R.color.text_muted, lines = 1))
                setOnClickListener { onClick() }
            }
            suggestionList.addView(item, lp())
        }
        remote.forEach { words -> add(words, "Search suggestion") { submit(words) } }
        local.forEach { entry ->
            add(entry.title.ifBlank { UrlUtils.display(entry.url) }, entry.url) {
                address.clearFocus()
                open(entry.url)
            }
        }
        suggestionScroll.visibility = if (suggestionList.childCount > 0) View.VISIBLE else View.GONE
    }

    // ---------- Menu and sheets ----------

    private fun sheet(build: (LinearLayout, BottomSheetDialog) -> Unit) {
        val dialog = BottomSheetDialog(this)
        val body = column().apply { setPadding(0, dp(12), 0, dp(12)) }
        build(body, dialog)
        dialog.setContentView(ScrollView(this).apply { addView(body) })
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
        dialog.show()
    }

    private fun LinearLayout.item(icon: Int, name: String, onClick: () -> Unit) {
        val line = row().apply {
            background = pressable(null, 0)
            setPadding(dp(24), 0, dp(24), 0)
            setOnClickListener { onClick() }
        }
        line.addView(android.widget.ImageView(context).apply {
            setImageResource(icon)
            setColorFilter(color(R.color.text))
        })
        line.addView(label(name, 16f), lp(WRAP, WRAP).apply { marginStart = dp(20) })
        addView(line, lp(MATCH, dp(50)))
    }

    private fun showMenu() {
        address.clearFocus()
        val tab = Tabs.current ?: return
        val onPage = !tab.atHome && UrlUtils.isWebUrl(tab.url)
        sheet { body, dialog ->
            fun entry(icon: Int, name: String, action: () -> Unit) = body.item(icon, name) {
                dialog.dismiss()
                action()
            }
            entry(R.drawable.ic_plus, "New tab") { newTab(false) }
            entry(R.drawable.ic_private, "New private tab") { newTab(true) }
            if (onPage) {
                val saved = app.db.isBookmarked(tab.url)
                entry(R.drawable.ic_star, if (saved) "Remove bookmark" else "Add bookmark") {
                    if (saved) {
                        app.db.removeBookmark(tab.url)
                        toast("Bookmark removed")
                    } else {
                        app.db.saveBookmark(0, tab.label, tab.url, "")
                        toast("Bookmarked")
                    }
                }
                entry(R.drawable.ic_home, "Add to start page") {
                    app.db.saveShortcut(0, tab.label.take(24), tab.url)
                    toast("Added to shortcuts")
                }
                entry(R.drawable.ic_share, "Share") { share(tab.url) }
                entry(R.drawable.ic_desktop, if (tab.desktop) "Mobile site" else "Desktop site") {
                    tab.desktop = !tab.desktop
                    tab.webView?.let {
                        WebEngine.apply(it, app.prefs, tab)
                        it.reload()
                    }
                }
            }
            entry(R.drawable.ic_star, "Bookmarks") { page(PageActivity.BOOKMARKS) }
            entry(R.drawable.ic_clock, "History") { page(PageActivity.HISTORY) }
            entry(R.drawable.ic_download, "Downloads") { page(PageActivity.DOWNLOADS) }
            entry(R.drawable.ic_shield, "Conure Shield") { page(PageActivity.SHIELD) }
            entry(R.drawable.ic_settings, "Settings") { page(PageActivity.SETTINGS) }
        }
    }

    private fun page(mode: String) {
        app.shield.saveCounts()
        startActivity(Intent(this, PageActivity::class.java).putExtra(PageActivity.MODE, mode))
    }

    private fun showSiteInfo() {
        val tab = Tabs.current ?: return
        if (tab.atHome || address.hasFocus()) {
            startTyping()
            return
        }
        val host = UrlUtils.host(tab.url)
        if (host.isEmpty()) return
        val allowed = app.shield.isSiteAllowed(host)
        val connection = if (tab.url.startsWith("https://") && tab.error == null) {
            "Connection is encrypted (HTTPS). This does not mean the site itself is trustworthy."
        } else {
            "Connection is not secure. Do not enter passwords or card details."
        }
        val shield = when {
            !app.prefs.flag(Prefs.SHIELD, true) -> "Conure Shield is turned off."
            allowed -> "Conure Shield is paused for this site."
            else -> "Requests blocked on this page: ${tab.blocked.get()}"
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(host)
            .setMessage("$connection\n\n$shield")
            .setPositiveButton(if (allowed) "Protect this site" else "Allow ads on this site") { _, _ ->
                app.shield.setSiteAllowed(host, !allowed)
                tab.webView?.reload()
            }
            .setNeutralButton("Copy address") { _, _ -> copy(tab.url) }
            .setNegativeButton("Close", null)
            .show()
    }

    fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun copy(text: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Link", text))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) toast("Copied")
    }

    private fun share(url: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
        startActivity(Intent.createChooser(send, "Share link"))
    }

    // ---------- Page callbacks ----------

    override fun visited(tab: Tab, url: String) {
        if (tab.isPrivate || !UrlUtils.isWebUrl(url)) return
        val title = tab.webView?.title.orEmpty()
        app.io.execute { app.db.addVisit(url, title) }
    }

    override fun titled(tab: Tab, title: String) {
        tab.title = title
        val url = tab.url
        if (!tab.isPrivate && title.isNotBlank()) app.io.execute { app.db.setVisitTitle(url, title) }
    }

    override fun external(tab: Tab, url: String) {
        if (tab.id != Tabs.currentId || promptOpen) return
        val intent: Intent
        var fallback: String? = null
        try {
            if (url.startsWith("intent:")) {
                intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                fallback = intent.getStringExtra("browser_fallback_url")
                intent.component = null
                intent.selector = null
                intent.flags = 0
            } else {
                intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            }
        } catch (_: Exception) {
            toast("That link is not valid")
            return
        }
        if (intent.scheme in listOf("file", "content", "javascript")) return
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
        promptOpen = true
        MaterialAlertDialogBuilder(this)
            .setTitle("Leave Conure?")
            .setMessage("This page wants to open another app.")
            .setPositiveButton("Open") { _, _ ->
                try {
                    startActivity(intent)
                } catch (_: ActivityNotFoundException) {
                    val web = fallback
                    if (web != null && UrlUtils.isWebUrl(web)) open(web) else toast("No app can open this link")
                } catch (_: SecurityException) {
                    toast("That app does not allow this link")
                }
            }
            .setNegativeButton("Stay", null)
            .setOnDismissListener { promptOpen = false }
            .show()
    }

    override fun download(tab: Tab, url: String, userAgent: String, disposition: String?, mime: String?) {
        if (!UrlUtils.isWebUrl(url)) {
            toast("This kind of download is not supported yet")
            return
        }
        val name = Downloads.fileName(url, disposition, mime)
        val cookie = Profiles.cookies(tab.isPrivate).getCookie(url)
        val referer = tab.url.takeIf { UrlUtils.host(it) == UrlUtils.host(url) }
        if (tab.openedByPage && tab.webView?.copyBackForwardList()?.size == 0) handler.post { closeTab(tab) }
        val start = {
            withStorage {
                toast(
                    Downloads.start(
                        this, url, name, mime, userAgent, cookie, referer,
                        app.prefs.flag(Prefs.WIFI_ONLY, false)
                    )
                )
            }
        }
        if (app.prefs.flag(Prefs.ASK_DOWNLOAD, true)) {
            val note = if (tab.isPrivate) "\n\nThe file and its entry in Downloads are kept after private tabs close." else ""
            confirm("Download file?", "$name\nfrom ${UrlUtils.host(url)}$note", "Download") { start() }
        } else {
            start()
        }
    }

    /** Android 9 and older need a permission to write to the Downloads folder. */
    private fun withStorage(action: () -> Unit) {
        val permission = Manifest.permission.WRITE_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || hasPermission(permission)) {
            action()
        } else if (afterPermission == null) {
            afterPermission = { if (hasPermission(permission)) action() else toast("Storage permission is needed to download") }
            permissionLauncher.launch(arrayOf(permission))
        }
    }

    private fun hasPermission(name: String) =
        ContextCompat.checkSelfPermission(this, name) == PackageManager.PERMISSION_GRANTED

    override fun longPress(tab: Tab, webView: WebView): Boolean {
        val hit = webView.hitTestResult ?: return false
        val extra = hit.extra ?: return false
        return when (hit.type) {
            WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                linkMenu(tab, extra, null)
                true
            }
            WebView.HitTestResult.IMAGE_TYPE -> {
                linkMenu(tab, null, extra)
                true
            }
            WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                val reply = Handler(Looper.getMainLooper()) { message ->
                    linkMenu(tab, message.data.getString("url"), extra)
                    true
                }
                webView.requestFocusNodeHref(reply.obtainMessage())
                true
            }
            else -> false
        }
    }

    private fun linkMenu(tab: Tab, link: String?, image: String?) {
        val options = ArrayList<Pair<String, () -> Unit>>()
        val agent = tab.webView?.settings?.userAgentString.orEmpty()
        if (link != null) {
            if (UrlUtils.isWebUrl(link)) {
                options.add("Open in new tab" to { openInNewTab(link, tab.isPrivate) })
                if (!tab.isPrivate) options.add("Open in private tab" to { openInNewTab(link, true) })
                options.add("Download link" to { download(tab, link, agent, null, null) })
            }
            options.add("Copy link" to { copy(link) })
            options.add("Share link" to { share(link) })
        }
        if (image != null && UrlUtils.isWebUrl(image)) {
            options.add("Open image in new tab" to { openInNewTab(image, tab.isPrivate) })
            options.add("Download image" to { download(tab, image, agent, null, null) })
        }
        if (options.isNotEmpty()) choose(UrlUtils.display(link ?: image.orEmpty()).take(60), options)
    }

    override fun newWindow(opener: Tab, message: Message): Boolean {
        val transport = message.obj as? WebView.WebViewTransport ?: return false
        val tab = Tabs.create(opener.isPrivate)
        tab.atHome = false
        tab.openedByPage = true
        tab.desktop = opener.desktop
        transport.webView = webViewFor(tab, load = false)
        message.sendToTarget()
        Tabs.currentId = tab.id
        showCurrent()
        return true
    }

    override fun closeWindow(tab: Tab) {
        if (tab.openedByPage) handler.post { closeTab(tab) }
    }

    override fun crashed(tab: Tab) {
        destroyWebView(tab, keepState = false)
        tab.error = PageError("This page stopped working", "The page was closed, possibly to free memory.", "Reload") {
            tab.error = null
            webViewFor(tab, load = true)
            showCurrent()
        }
        refresh(tab)
    }

    override fun chooseFiles(callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams): Boolean {
        fileCallback?.onReceiveValue(null)
        fileCallback = callback
        return try {
            val intent = params.createIntent()
            if (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            filePicker.launch(intent)
            true
        } catch (_: ActivityNotFoundException) {
            fileCallback = null
            toast("No file picker is available")
            false
        }
    }

    override fun mediaRequest(tab: Tab, request: PermissionRequest) {
        val wanted = request.resources.mapNotNull { resource ->
            when {
                resource == PermissionRequest.RESOURCE_VIDEO_CAPTURE && app.prefs.flag(Prefs.ALLOW_CAMERA, true) ->
                    resource to Manifest.permission.CAMERA
                resource == PermissionRequest.RESOURCE_AUDIO_CAPTURE && app.prefs.flag(Prefs.ALLOW_MIC, true) ->
                    resource to Manifest.permission.RECORD_AUDIO
                else -> null
            }
        }
        if (wanted.isEmpty() || tab.id != Tabs.currentId || promptOpen || afterPermission != null) {
            request.deny()
            return
        }
        val names = wanted.joinToString(" and ") {
            if (it.second == Manifest.permission.CAMERA) "camera" else "microphone"
        }
        ask("Allow $names?", "${request.origin.host} wants to use your $names.", { request.deny() }) {
            afterPermission = {
                val granted = wanted.filter { hasPermission(it.second) }.map { it.first }
                if (granted.isEmpty()) request.deny() else request.grant(granted.toTypedArray())
            }
            permissionLauncher.launch(wanted.map { it.second }.toTypedArray())
        }
    }

    override fun locationRequest(tab: Tab, origin: String, callback: GeolocationPermissions.Callback) {
        if (!app.prefs.flag(Prefs.ALLOW_LOCATION, true) || tab.id != Tabs.currentId || promptOpen || afterPermission != null) {
            callback.invoke(origin, false, false)
            return
        }
        ask("Share location?", "${UrlUtils.host(origin)} wants to know where you are.", {
            callback.invoke(origin, false, false)
        }) {
            afterPermission = {
                val ok = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                callback.invoke(origin, ok, false)
            }
            permissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
            )
        }
    }

    /** One-time website permission prompt. Dismissing it counts as "Block". */
    private fun ask(title: String, message: String, onBlock: () -> Unit, onAllow: () -> Unit) {
        promptOpen = true
        var allowed = false
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Allow") { _, _ ->
                allowed = true
                onAllow()
            }
            .setNegativeButton("Block", null)
            .setOnDismissListener {
                promptOpen = false
                if (!allowed) onBlock()
            }
            .show()
    }

    override fun enterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (fullscreenView != null) {
            callback.onCustomViewHidden()
            return
        }
        fullscreenView = view
        fullscreenCallback = callback
        view.setBackgroundColor(android.graphics.Color.BLACK)
        root.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, root).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(root)
    }

    override fun exitFullscreen() {
        val view = fullscreenView ?: return
        fullscreenView = null
        root.removeView(view)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        WindowInsetsControllerCompat(window, root).show(WindowInsetsCompat.Type.systemBars())
        ViewCompat.requestApplyInsets(root)
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
    }

    // ---------- Lifecycle ----------

    override fun onResume() {
        super.onResume()
        val cleared = app.prefs.number(Prefs.HISTORY_CLEARED)
        Tabs.all.forEach { tab ->
            if (cleared != historyStamp) {
                tab.webView?.clearHistory()
                tab.savedState = null
            }
            tab.webView?.let { WebEngine.apply(it, app.prefs, tab) }
        }
        historyStamp = cleared
        Tabs.current?.webView?.onResume()
        shownHomeFor = -1
        Tabs.current?.let { refresh(it) }
    }

    override fun onPause() {
        Tabs.all.forEach { it.webView?.onPause() }
        super.onPause()
    }

    override fun onStop() {
        Tabs.save(app.prefs)
        app.shield.saveCounts()
        Profiles.cookies(false).flush()
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) trimMemory(1)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        exitFullscreen()
        fileCallback?.onReceiveValue(null)
        fileCallback = null
        Tabs.all.filter { it.webView?.context === this }.forEach { destroyWebView(it, keepState = true) }
        super.onDestroy()
    }

    companion object {
        const val ACTION_OPEN = "com.conure.browser.OPEN"
        const val EXTRA_URL = "url"
        private const val MAX_LIVE_PAGES = 3
        private val insecureAllowed = HashSet<String>()
    }
}
