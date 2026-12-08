// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.app.Dialog
import android.view.Gravity
import android.view.WindowManager
import android.widget.ScrollView
import com.google.android.material.button.MaterialButton

/** Full-screen list of open tabs, with regular and private tabs on separate pages. */
class TabsOverview(private val activity: MainActivity) {
    private val dialog = Dialog(activity, R.style.Theme_Conure)
    private var isPrivate = Tabs.current?.isPrivate == true

    fun show() {
        render()
        dialog.setOnDismissListener { activity.showCurrent() }
        dialog.show()
    }

    private fun render() {
        val screenColor = if (isPrivate) R.color.private_bg else R.color.bg
        val textColor = if (isPrivate) R.color.private_text else R.color.text
        val root = activity.column().apply {
            setBackgroundColor(activity.color(screenColor))
            fitsSystemWindows = true
        }

        val switcher = activity.row().apply { setPadding(activity.dp(16), activity.dp(12), activity.dp(16), activity.dp(8)) }
        listOf(false to "Tabs", true to "Private").forEach { (kind, name) ->
            val count = Tabs.all.count { it.isPrivate == kind }
            val chip = activity.label("$name  $count", 15f, if (kind == isPrivate) R.color.on_accent else textColor, bold = true)
            chip.gravity = Gravity.CENTER
            chip.background = activity.pressable(
                if (kind == isPrivate) activity.rounded(activity.color(R.color.accent), 20) else null, 20
            )
            chip.setOnClickListener {
                isPrivate = kind
                secure()
                render()
            }
            switcher.addView(chip, lp(0, activity.dp(40), 1f))
        }
        root.addView(switcher)

        val list = activity.column().apply { setPadding(activity.dp(16), 0, activity.dp(16), 0) }
        val tabs = Tabs.all.filter { it.isPrivate == isPrivate }
        if (tabs.isEmpty()) {
            list.addView(
                activity.label(if (isPrivate) "No private tabs" else "No open tabs", 15f, textColor)
                    .apply { gravity = Gravity.CENTER },
                lp().apply { topMargin = activity.dp(80) }
            )
        }
        tabs.forEach { tab ->
            val card = activity.row().apply {
                val fill = activity.color(if (isPrivate) R.color.private_surface else R.color.surface)
                val stroke = if (tab.id == Tabs.currentId) activity.color(R.color.accent) else activity.color(R.color.outline)
                this.background = activity.pressable(activity.rounded(fill, 18, stroke), 18)
                setPadding(activity.dp(16), activity.dp(10), activity.dp(4), activity.dp(10))
                setOnClickListener {
                    Tabs.currentId = tab.id
                    dialog.dismiss()
                }
            }
            val text = activity.column().apply {
                addView(activity.label(tab.label, 16f, textColor, bold = true, lines = 1))
                addView(
                    activity.label(
                        if (tab.url.isBlank()) "Start page" else UrlUtils.display(tab.url),
                        13f, textColor, lines = 1
                    ).apply { alpha = 0.7f }
                )
            }
            card.addView(text, lp(0, WRAP, 1f))
            val close = activity.iconButton(R.drawable.ic_close, "Close tab") {
                activity.closeTab(tab)
                render()
            }
            close.setColorFilter(activity.color(textColor))
            card.addView(close, lp(activity.dp(48), activity.dp(48)))
            list.addView(card, lp().apply { topMargin = activity.dp(10) })
        }
        root.addView(ScrollView(activity).apply { addView(list) }, lp(MATCH, 0, 1f))

        val actions = activity.row().apply { setPadding(activity.dp(12), activity.dp(8), activity.dp(12), activity.dp(8)) }
        fun action(name: String, onClick: () -> Unit) {
            val button = MaterialButton(activity)
            button.text = name
            button.isAllCaps = false
            button.setOnClickListener { onClick() }
            actions.addView(button, lp(0, WRAP, 1f).apply { marginStart = activity.dp(4); marginEnd = activity.dp(4) })
        }
        action("New tab") {
            if (activity.newTab(isPrivate)) dialog.dismiss()
        }
        if (!isPrivate && Tabs.closed.isNotEmpty()) {
            action("Reopen") {
                activity.choose(
                    "Recently closed",
                    Tabs.closed.toList().map { item ->
                        item.first.ifBlank { UrlUtils.display(item.second) } to {
                            Tabs.closed.remove(item)
                            dialog.dismiss()
                            activity.openInNewTab(item.second, false)
                        }
                    }
                )
            }
        }
        if (tabs.isNotEmpty()) {
            action("Close all") {
                tabs.forEach { activity.closeTab(it) }
                render()
            }
        }
        root.addView(actions)
        dialog.setContentView(root)
        secure()
    }

    private fun secure() {
        val window = dialog.window ?: return
        if (isPrivate) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}
