// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.io.File

/** The native start page: search, shortcuts, bookmarks and recent sites over an optional wallpaper. */
class HomeView(
    private val activity: MainActivity,
    private val app: App
) : FrameLayout(activity) {

    private val wallpaper = ImageView(activity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
    private val content = activity.column()

    init {
        setBackgroundColor(activity.color(R.color.bg))
        addView(wallpaper, LayoutParams(MATCH, MATCH))
        val scroll = ScrollView(activity).apply { isFillViewport = true }
        content.setPadding(activity.dp(20), activity.dp(40), activity.dp(20), activity.dp(24))
        scroll.addView(content, LayoutParams(MATCH, WRAP))
        addView(scroll, LayoutParams(MATCH, MATCH))
    }

    fun render(isPrivate: Boolean) {
        content.removeAllViews()
        applyWallpaper(isPrivate)
        val textColor = if (isPrivate) R.color.private_text else R.color.text
        header(isPrivate, textColor)
        if (isPrivate) {
            content.addView(
                card().apply {
                    background = activity.rounded(activity.color(R.color.private_surface), 20)
                    setPadding(activity.dp(18), activity.dp(16), activity.dp(18), activity.dp(16))
                    addView(activity.label("Private tab", 16f, R.color.private_text, bold = true))
                    addView(
                        activity.label(
                            "Pages here are not added to history, and cookies are erased when you close all private tabs. " +
                                "This is not anonymity: websites, your network, your provider and search engines can still see your activity. " +
                                "Files you download and bookmarks you save are kept.",
                            14f, R.color.private_text
                        )
                    )
                }
            )
            return
        }
        shortcuts()
        list("Bookmarks", app.db.bookmarks().take(4))
        list("Recently visited", app.db.history("", 40).distinctBy { UrlUtils.host(it.url) }.take(5))
    }

    private fun applyWallpaper(isPrivate: Boolean) {
        wallpaper.setImageDrawable(null)
        wallpaper.background = null
        if (isPrivate) {
            setBackgroundColor(activity.color(R.color.private_bg))
            return
        }
        setBackgroundColor(activity.color(R.color.bg))
        val bg = activity.color(R.color.bg)
        when (app.prefs.number(Prefs.WALLPAPER).toInt()) {
            1 -> wallpaper.background = gradient(0x33FFB020, bg)
            2 -> wallpaper.background = gradient(0x3335C79E, bg)
            3 -> wallpaper.background = gradient(0x336C5CE7, bg)
            4 -> {
                val file = File(activity.filesDir, "wallpaper.jpg")
                if (file.exists()) {
                    wallpaper.setImageBitmap(BitmapFactory.decodeFile(file.path))
                    wallpaper.imageAlpha = 150
                }
            }
        }
    }

    private fun gradient(top: Int, bottom: Int) =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(top, bottom, Color.TRANSPARENT))

    private fun header(isPrivate: Boolean, textColor: Int) {
        val logo = ImageView(activity).apply { setImageResource(R.drawable.ic_logo) }
        content.addView(logo, lp(activity.dp(72), activity.dp(72)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        content.addView(
            activity.label("conure", 32f, textColor, bold = true).apply {
                gravity = Gravity.CENTER
                letterSpacing = -0.02f
            }
        )
        content.addView(
            activity.label("Browse without limits.", 14f, if (isPrivate) textColor else R.color.text_muted)
                .apply { gravity = Gravity.CENTER }
        )
        val search = activity.row().apply {
            background = activity.pressable(
                activity.rounded(activity.color(R.color.surface), 28, activity.color(R.color.outline)), 28
            )
            setPadding(activity.dp(20), 0, activity.dp(20), 0)
            addView(ImageView(activity).apply {
                setImageResource(R.drawable.ic_search)
                setColorFilter(activity.color(R.color.accent))
            })
            addView(
                activity.label("Search or enter address", 16f, R.color.text_muted),
                lp(WRAP, WRAP).apply { marginStart = activity.dp(12) }
            )
            setOnClickListener { activity.startTyping() }
        }
        content.addView(search, lp(MATCH, activity.dp(56)).apply {
            topMargin = activity.dp(28)
            bottomMargin = activity.dp(20)
        })
    }

    private fun card(): LinearLayout = activity.column()

    private fun heading(title: String) {
        content.addView(
            activity.label(title, 13f, R.color.text_muted, bold = true),
            lp().apply { topMargin = activity.dp(20); bottomMargin = activity.dp(8) }
        )
    }

    private fun shortcuts() {
        val items = app.db.shortcuts()
        val tiles = ArrayList<View>()
        items.forEach { entry ->
            tiles.add(tile(entry.title.take(1).uppercase(), entry.title, { activity.open(entry.url) }) {
                activity.choose(
                    entry.title,
                    listOf(
                        "Edit" to { editShortcut(entry) },
                        "Remove" to {
                            app.db.delete("shortcuts", entry.id)
                            render(false)
                        }
                    )
                )
            })
        }
        tiles.add(tile("+", "Add", { editShortcut(null) }, null))
        tiles.chunked(4).forEach { chunk ->
            val line = activity.row()
            chunk.forEach { line.addView(it, lp(0, WRAP, 1f)) }
            repeat(4 - chunk.size) { line.addView(View(activity), lp(0, 1, 1f)) }
            content.addView(line, lp().apply { bottomMargin = activity.dp(8) })
        }
    }

    private fun editShortcut(entry: Entry?) {
        activity.form(
            if (entry == null) "Add shortcut" else "Edit shortcut",
            listOf(Field("Name", entry?.title.orEmpty()), Field("Address", entry?.url.orEmpty(), true))
        ) { (name, address) ->
            val url = UrlUtils.resolve(address, app.prefs.searchTemplate)
            if (url != null && UrlUtils.looksLikeAddress(address)) {
                app.db.saveShortcut(entry?.id ?: 0, name.ifBlank { UrlUtils.display(url) }, url)
                render(false)
            } else {
                activity.toast("Enter a valid web address")
            }
        }
    }

    private fun tile(letter: String, name: String, onClick: () -> Unit, onLong: (() -> Unit)?): View =
        activity.column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = activity.pressable(null)
            setPadding(0, activity.dp(6), 0, activity.dp(6))
            val circle = activity.label(letter, 20f, R.color.accent, bold = true).apply {
                gravity = Gravity.CENTER
                background = activity.rounded(activity.color(R.color.surface), 18, activity.color(R.color.outline))
            }
            addView(circle, lp(activity.dp(54), activity.dp(54)))
            addView(
                activity.label(name, 12f, R.color.text, lines = 1).apply { gravity = Gravity.CENTER },
                lp().apply { topMargin = activity.dp(6) }
            )
            setOnClickListener { onClick() }
            if (onLong != null) setOnLongClickListener { onLong(); true }
        }

    private fun list(title: String, entries: List<Entry>) {
        if (entries.isEmpty()) return
        heading(title)
        val box = card().apply {
            background = activity.rounded(activity.color(R.color.surface), 20, activity.color(R.color.outline))
            setPadding(0, activity.dp(4), 0, activity.dp(4))
        }
        entries.forEach { entry ->
            val item = activity.column().apply {
                background = activity.pressable(null)
                setPadding(activity.dp(16), activity.dp(10), activity.dp(16), activity.dp(10))
                addView(activity.label(entry.title.ifBlank { UrlUtils.display(entry.url) }, 15f, lines = 1))
                addView(activity.label(UrlUtils.display(entry.url), 12f, R.color.text_muted, lines = 1))
                setOnClickListener { activity.open(entry.url) }
            }
            box.addView(item, lp())
        }
        content.addView(box, lp())
    }
}
