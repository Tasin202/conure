// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import java.io.File

/** One line on a list screen. A non-null [checked] shows a switch. */
class Item(
    val title: String,
    val detail: String = "",
    val checked: Boolean? = null,
    val header: Boolean = false,
    val onLong: (() -> Unit)? = null,
    val onClick: (() -> Unit)? = null
)

/** Bookmarks, history, downloads, Shield dashboard and settings. */
class PageActivity : AppCompatActivity() {
    private lateinit var app: App
    private lateinit var mode: String
    private val adapter = ItemAdapter()
    private val handler = Handler(Looper.getMainLooper())
    private var filter = ""
    private var showSearches = false
    private val refresher = Runnable { render() }

    private val wallpaperPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        app.io.execute {
            val saved = try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2000) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                if (bitmap == null) false else {
                    File(filesDir, "wallpaper.jpg").outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                }
            } catch (_: Exception) {
                false
            }
            handler.post {
                if (saved) app.prefs.setNumber(Prefs.WALLPAPER, 4) else toast("That image could not be used")
                render()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as App
        mode = intent.getStringExtra(MODE) ?: SETTINGS

        val root = column()
        val bar = row().apply { setPadding(dp(6), dp(6), dp(12), dp(6)) }
        bar.addView(iconButton(R.drawable.ic_back, "Back") { finish() }, lp(dp(48), dp(48)))
        bar.addView(label(titleFor(mode), 22f, bold = true), lp(0, WRAP, 1f).apply { marginStart = dp(8) })
        if (mode == BOOKMARKS) {
            bar.addView(iconButton(R.drawable.ic_plus, "Add bookmark") { editBookmark(null) }, lp(dp(48), dp(48)))
        }
        root.addView(bar, lp())

        if (mode == BOOKMARKS || mode == HISTORY) {
            val search = EditText(this).apply {
                hint = "Search"
                isSingleLine = true
                background = rounded(color(R.color.surface_alt), 22)
                setPadding(dp(20), 0, dp(20), 0)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(s: Editable?) {
                        filter = s?.toString().orEmpty().trim()
                        render()
                    }
                })
            }
            root.addView(search, lp(MATCH, dp(44)).apply { marginStart = dp(16); marginEnd = dp(16) })
        }

        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@PageActivity)
            adapter = this@PageActivity.adapter
            itemAnimator = null
        }
        root.addView(list, lp(MATCH, 0, 1f))
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onPause() {
        handler.removeCallbacks(refresher)
        super.onPause()
    }

    private fun titleFor(mode: String) = when (mode) {
        BOOKMARKS -> "Bookmarks"
        HISTORY -> "History"
        DOWNLOADS -> "Downloads"
        SHIELD -> "Conure Shield"
        else -> "Settings"
    }

    private fun render() {
        handler.removeCallbacks(refresher)
        adapter.show(
            when (mode) {
                BOOKMARKS -> bookmarks()
                HISTORY -> history()
                DOWNLOADS -> downloads()
                SHIELD -> shield()
                else -> settings()
            }
        )
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun openUrl(url: String) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN)
                .putExtra(MainActivity.EXTRA_URL, url)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }

    private fun copy(text: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
            .setPrimaryClip(ClipData.newPlainText("Link", text))
    }

    // ---------- Bookmarks ----------

    private fun bookmarks(): List<Item> {
        val entries = app.db.bookmarks(filter)
        if (entries.isEmpty()) return listOf(Item("No bookmarks", "Use the menu on any page, or the + button."))
        val items = ArrayList<Item>()
        var folder: String? = null
        entries.forEach { entry ->
            if (entry.folder != folder) {
                folder = entry.folder
                items.add(Item(entry.folder.ifBlank { "Unfiled" }, header = true))
            }
            val menu = {
                choose(
                    entry.title,
                    listOf(
                        "Edit or move to folder" to { editBookmark(entry) },
                        "Copy link" to { copy(entry.url) },
                        "Remove" to {
                            app.db.delete("bookmarks", entry.id)
                            render()
                        }
                    )
                )
            }
            items.add(Item(entry.title, "${UrlUtils.display(entry.url)}  ·  hold to edit", onLong = menu) { openUrl(entry.url) })
        }
        return items
    }

    private fun editBookmark(entry: Entry?) {
        form(
            if (entry == null) "Add bookmark" else "Edit bookmark",
            listOf(
                Field("Name", entry?.title.orEmpty()),
                Field("Address", entry?.url.orEmpty(), true),
                Field("Folder (optional)", entry?.folder.orEmpty())
            )
        ) { (name, address, folder) ->
            val url = UrlUtils.resolve(address, app.prefs.searchTemplate)
            if (url == null || !UrlUtils.looksLikeAddress(address)) {
                toast("Enter a valid web address")
            } else {
                app.db.saveBookmark(entry?.id ?: 0, name.ifBlank { UrlUtils.display(url) }, url, folder)
                render()
            }
        }
    }

    // ---------- History ----------

    private fun history(): List<Item> {
        val items = ArrayList<Item>()
        items.add(
            Item(if (showSearches) "Show pages visited" else "Show search history") {
                showSearches = !showSearches
                render()
            }
        )
        items.add(
            Item(if (showSearches) "Clear search history" else "Clear browsing history") {
                confirm("Clear history?", "This cannot be undone.", "Clear") {
                    if (showSearches) app.db.clear("searches") else {
                        app.db.clear("history")
                        app.prefs.setNumber(Prefs.HISTORY_CLEARED, System.currentTimeMillis())
                    }
                    render()
                }
            }
        )
        items.add(Item(if (showSearches) "Searches (hold to delete)" else "Pages (hold to delete)", header = true))
        if (showSearches) {
            app.db.searches().filter { it.title.contains(filter, ignoreCase = true) }.forEach { entry ->
                items.add(
                    Item(entry.title, ago(entry.time), onLong = {
                        app.db.delete("searches", entry.id)
                        render()
                    }) { openUrl(UrlUtils.searchUrl(entry.title, app.prefs.searchTemplate)) }
                )
            }
        } else {
            app.db.history(filter, 500).forEach { entry ->
                items.add(
                    Item(
                        entry.title.ifBlank { UrlUtils.display(entry.url) },
                        "${UrlUtils.display(entry.url)}  ·  ${ago(entry.time)}",
                        onLong = {
                            choose(
                                entry.title,
                                listOf(
                                    "Delete this entry" to {
                                        app.db.delete("history", entry.id)
                                        render()
                                    },
                                    "Copy link" to { copy(entry.url) }
                                )
                            )
                        }
                    ) { openUrl(entry.url) }
                )
            }
        }
        return items
    }

    private fun ago(time: Long): String = DateUtils.getRelativeTimeSpanString(time).toString()

    // ---------- Downloads ----------

    private fun downloads(): List<Item> {
        val manager = Downloads.manager(this)
        val items = ArrayList<Item>()
        var active = false
        manager.query(DownloadManager.Query())?.use { cursor ->
            while (cursor.moveToNext()) {
                fun number(column: String) = cursor.getLong(cursor.getColumnIndexOrThrow(column))
                fun string(column: String) = cursor.getString(cursor.getColumnIndexOrThrow(column)).orEmpty()
                val id = number(DownloadManager.COLUMN_ID)
                val name = string(DownloadManager.COLUMN_TITLE)
                val source = string(DownloadManager.COLUMN_URI)
                val mime = string(DownloadManager.COLUMN_MEDIA_TYPE)
                val status = number(DownloadManager.COLUMN_STATUS).toInt()
                val done = number(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val total = number(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val size = Formatter.formatShortFileSize(this, done)
                val detail = when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> "Completed  ·  $size"
                    DownloadManager.STATUS_FAILED -> "Failed (code ${number(DownloadManager.COLUMN_REASON)})  ·  tap to retry"
                    DownloadManager.STATUS_PAUSED -> "Waiting for network  ·  $size"
                    DownloadManager.STATUS_PENDING -> "Queued"
                    else -> if (total > 0) "Downloading ${done * 100 / total}%  ·  $size" else "Downloading  ·  $size"
                }
                if (status == DownloadManager.STATUS_RUNNING || status == DownloadManager.STATUS_PENDING) active = true
                val remove = {
                    confirm("Delete download?", "This removes the entry and deletes the file.", "Delete") {
                        manager.remove(id)
                        render()
                    }
                }
                items.add(
                    Item(name, detail, onLong = remove) {
                        when (status) {
                            DownloadManager.STATUS_SUCCESSFUL -> openFile(id, mime)
                            DownloadManager.STATUS_FAILED -> {
                                manager.remove(id)
                                toast(
                                    Downloads.start(
                                        this, source, name, mime, null, null, null,
                                        app.prefs.flag(Prefs.WIFI_ONLY, false)
                                    )
                                )
                                render()
                            }
                            else -> confirm("Cancel download?", name, "Cancel download") {
                                manager.remove(id)
                                render()
                            }
                        }
                    }
                )
            }
        }
        if (items.isEmpty()) return listOf(Item("No downloads", "Files are saved to your Downloads folder."))
        items.reverse()
        items.add(0, Item("Tap to open. Hold to delete.", header = true))
        if (active) handler.postDelayed(refresher, 1000)
        return items
    }

    private fun openFile(id: Long, mime: String) {
        val uri = Downloads.manager(this).getUriForDownloadedFile(id)
        if (uri == null) {
            toast("The file is no longer there")
            return
        }
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, mime.ifBlank { "*/*" })
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (_: ActivityNotFoundException) {
            toast("No app can open this file")
        } catch (_: SecurityException) {
            toast("Open this file from your Files app")
        }
    }

    // ---------- Shield ----------

    private fun toggle(title: String, detail: String, key: String, default: Boolean): Item {
        val value = app.prefs.flag(key, default)
        return Item(title, detail, checked = value) {
            app.prefs.setFlag(key, !value)
            render()
        }
    }

    private fun shield(): List<Item> {
        val items = ArrayList<Item>()
        val total = Category.values().sumOf { app.shield.total(it) }
        items.add(Item("$total requests blocked", "Since installation. Only counts are stored, not addresses."))
        Category.values().forEach { items.add(Item(it.title, "${app.shield.total(it)} blocked")) }
        items.add(Item("Protection", header = true))
        items.add(toggle("Conure Shield", "Master switch", Prefs.SHIELD, true))
        Category.values().forEach { items.add(toggle("Block: ${it.title}", it.sourceName, it.prefKey, true)) }
        items.add(
            Item(
                "What Shield cannot do",
                "It blocks requests by domain. Ads served from a site's own domain (including many video ads) " +
                    "and empty ad spaces can remain. It does not catch every tracker or threat."
            )
        )
        items.add(Item("Filter lists", header = true))
        val updated = app.prefs.number(Prefs.LISTS_UPDATED)
        items.add(
            Item(
                "Update now",
                "${app.shield.ruleCount} domain rules. " +
                    if (updated == 0L) "Using the small built-in list until the first update succeeds." else "Updated ${ago(updated)}."
            ) {
                toast("Updating filter lists…")
                app.network.execute {
                    val result = app.shield.update()
                    handler.post {
                        if (!isDestroyed) {
                            toast(result)
                            render()
                        }
                    }
                }
            }
        )
        items.add(
            toggle(
                "Update automatically",
                "Every 4 days when Conure starts, from easylist.to and ublockorigin.github.io",
                Prefs.AUTO_UPDATE, false
            )
        )
        items.add(Item("Allowed sites", header = true))
        items.add(Item("Add a site", "Shield will not block anything on it") {
            form("Allow a site", listOf(Field("Domain, e.g. example.com", "", true))) { (value) ->
                val host = UrlUtils.host(if (value.contains("://")) value else "https://$value")
                if (host.contains('.')) app.shield.setSiteAllowed(host, true) else toast("Enter a domain")
                render()
            }
        })
        app.shield.allowedSites.sorted().forEach { site ->
            items.add(Item(site, "Tap to protect again") {
                app.shield.setSiteAllowed(site, false)
                render()
            })
        }
        return items
    }

    // ---------- Settings ----------

    private fun pick(title: String, names: Array<String>, selected: Int, onPick: (Int) -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setSingleChoiceItems(names, selected) { dialog, index ->
                dialog.dismiss()
                onPick(index)
            }
            .show()
    }

    private fun choice(title: String, key: String, names: Array<String>, after: (Int) -> Unit = {}): Item {
        val selected = app.prefs.number(key).toInt().coerceIn(0, names.lastIndex)
        return Item(title, names[selected]) {
            pick(title, names, selected) {
                app.prefs.setNumber(key, it.toLong())
                after(it)
                render()
            }
        }
    }

    private fun settings(): List<Item> {
        val prefs = app.prefs
        val items = ArrayList<Item>()
        items.add(Item("Search", header = true))
        items.add(choice("Search engine", Prefs.ENGINE, Prefs.ENGINE_NAMES) { if (it == 3) editSearch() })
        if (prefs.engine == 3) {
            items.add(Item("Custom search URL", prefs.text(Prefs.CUSTOM_SEARCH, "Not set (Brave Search is used)")) { editSearch() })
        }
        items.add(
            toggle(
                "Search suggestions",
                "Sends what you type to your search provider. Off in private tabs. Not available for custom engines.",
                Prefs.SUGGEST, false
            )
        )
        items.add(
            Item(
                "About search privacy",
                "Searches go directly to your chosen provider, which processes them under its own privacy policy and may show its own ads."
            )
        )
        val homepage = prefs.text(Prefs.HOMEPAGE)
        items.add(Item("Homepage", homepage.ifBlank { "Conure start page" }) {
            form("Homepage (leave empty for start page)", listOf(Field("Address", homepage, true))) { (value) ->
                when {
                    value.isEmpty() -> prefs.setText(Prefs.HOMEPAGE, "")
                    UrlUtils.looksLikeAddress(value) ->
                        prefs.setText(Prefs.HOMEPAGE, UrlUtils.resolve(value, prefs.searchTemplate).orEmpty())
                    else -> toast("Enter a valid web address")
                }
                render()
            }
        })

        items.add(Item("Appearance", header = true))
        items.add(choice("Theme", Prefs.THEME, arrayOf("Follow system", "Light", "Dark")) { app.applyTheme(it) })
        val wallpapers = arrayOf("Plain", "Sunrise", "Canopy", "Dusk", "My photo")
        val wallpaper = prefs.number(Prefs.WALLPAPER).toInt().coerceIn(0, 4)
        items.add(Item("Start page background", wallpapers[wallpaper]) {
            pick("Start page background", wallpapers, wallpaper) {
                if (it == 4) wallpaperPicker.launch(arrayOf("image/*")) else {
                    prefs.setNumber(Prefs.WALLPAPER, it.toLong())
                    render()
                }
            }
        })

        items.add(Item("Privacy and security", header = true))
        items.add(Item("Ad and tracker blocking", "Conure Shield") {
            startActivity(Intent(this, PageActivity::class.java).putExtra(MODE, SHIELD))
        })
        items.add(toggle("Allow cookies", "Turning this off will sign you out of most sites", Prefs.COOKIES, true))
        items.add(toggle("Block third-party cookies", "Some embedded sign-ins may need them", Prefs.BLOCK_THIRD_COOKIES, true))
        items.add(toggle("JavaScript", "Many sites need it", Prefs.JAVASCRIPT, true))
        items.add(toggle("HTTPS-only mode", "Warn before opening an unencrypted page", Prefs.HTTPS_ONLY, false))
        items.add(Item("Clear browsing data") { clearData() })

        items.add(Item("Website permissions", header = true))
        items.add(toggle("Location", "On: ask every time. Off: always block.", Prefs.ALLOW_LOCATION, true))
        items.add(toggle("Camera", "On: ask every time. Off: always block.", Prefs.ALLOW_CAMERA, true))
        items.add(toggle("Microphone", "On: ask every time. Off: always block.", Prefs.ALLOW_MIC, true))

        items.add(Item("Downloads", header = true))
        items.add(toggle("Confirm before downloading", "", Prefs.ASK_DOWNLOAD, true))
        items.add(toggle("Unmetered networks only", "Wait for Wi-Fi or another unmetered network", Prefs.WIFI_ONLY, false))
        items.add(Item("View downloads") {
            startActivity(Intent(this, PageActivity::class.java).putExtra(MODE, DOWNLOADS))
        })

        items.add(Item("About", header = true))
        items.add(Item("Set as default browser", "Opens Android's default apps screen") {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                toast("Open Android Settings, then Apps, then Default apps")
            }
        })
        items.add(
            Item(
                "Conure ${BuildConfig.VERSION_NAME}",
                "Browse without limits. No Conure ads, analytics or accounts. Pages are rendered by Android System WebView."
            )
        )
        items.add(
            Item(
                "Your data",
                "History, bookmarks and settings stay in this app's private storage and are excluded from cloud backup. " +
                    "Conure does not add its own encryption and does not sync."
            )
        )
        items.add(Item("Filter list credits", Category.values().joinToString("\n") { it.sourceName }))
        return items
    }

    private fun editSearch() {
        form(
            "Custom search URL",
            listOf(Field("https://example.com/search?q=%s", app.prefs.text(Prefs.CUSTOM_SEARCH), true))
        ) { (value) ->
            if (UrlUtils.isValidSearchTemplate(value)) app.prefs.setText(Prefs.CUSTOM_SEARCH, value)
            else toast("Use an https address with %s where the search words go")
            render()
        }
    }

    private fun clearData() {
        val names = arrayOf<CharSequence>(
            "Browsing history", "Search history", "Cookies and site data", "Cached files", "Recently closed tabs"
        )
        val selected = booleanArrayOf(true, true, true, true, true)
        MaterialAlertDialogBuilder(this)
            .setTitle("Clear browsing data")
            .setMultiChoiceItems(names, selected) { _, index, checked -> selected[index] = checked }
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ ->
                if (selected[0]) {
                    app.db.clear("history")
                    app.prefs.setNumber(Prefs.HISTORY_CLEARED, System.currentTimeMillis())
                }
                if (selected[1]) app.db.clear("searches")
                if (selected[2]) {
                    CookieManager.getInstance().removeAllCookies(null)
                    CookieManager.getInstance().flush()
                    WebStorage.getInstance().deleteAllData()
                    GeolocationPermissions.getInstance().clearAll()
                }
                if (selected[3]) {
                    WebView(this).apply {
                        clearCache(true)
                        destroy()
                    }
                }
                if (selected[4]) {
                    Tabs.closed.clear()
                    Tabs.save(app.prefs)
                }
                toast("Cleared")
            }
            .show()
    }

    // ---------- List rendering ----------

    private inner class ItemHolder(val line: LinearLayout) : RecyclerView.ViewHolder(line)

    private inner class ItemAdapter : RecyclerView.Adapter<ItemHolder>() {
        private var items: List<Item> = emptyList()

        fun show(next: List<Item>) {
            items = next
            notifyDataSetChanged()
        }

        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ItemHolder {
            val line = parent.context.row()
            line.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            return ItemHolder(line)
        }

        override fun onBindViewHolder(holder: ItemHolder, position: Int) {
            val item = items[position]
            val line = holder.line
            val context = line.context
            line.removeAllViews()
            val text = context.column()
            if (item.header) {
                text.addView(context.label(item.title, 13f, R.color.accent, bold = true))
                line.setPadding(context.dp(20), context.dp(20), context.dp(20), context.dp(6))
            } else {
                text.addView(context.label(item.title, 16f, lines = 2))
                if (item.detail.isNotEmpty()) text.addView(context.label(item.detail, 13f, R.color.text_muted))
                line.setPadding(context.dp(20), context.dp(12), context.dp(20), context.dp(12))
            }
            line.addView(text, lp(0, WRAP, 1f))
            val checked = item.checked
            if (checked != null) {
                val control = MaterialSwitch(context)
                control.isChecked = checked
                control.isClickable = false
                control.isFocusable = false
                line.addView(control, lp(WRAP, WRAP).apply { marginStart = context.dp(12) })
            }
            val click = item.onClick
            val long = item.onLong
            line.background = if (click != null) context.pressable(null, 0) else null
            line.setOnClickListener(if (click != null) View.OnClickListener { click() } else null)
            line.setOnLongClickListener(if (long != null) View.OnLongClickListener { long(); true } else null)
            line.isClickable = click != null
            line.isLongClickable = long != null
        }
    }

    companion object {
        const val MODE = "mode"
        const val BOOKMARKS = "bookmarks"
        const val HISTORY = "history"
        const val DOWNLOADS = "downloads"
        const val SHIELD = "shield"
        const val SETTINGS = "settings"
    }
}
