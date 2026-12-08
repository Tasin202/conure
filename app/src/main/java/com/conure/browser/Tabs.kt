// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.os.Bundle
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

class PageError(
    val title: String,
    val message: String,
    val action: String,
    val onAction: () -> Unit
)

class Tab(val id: Long, val isPrivate: Boolean) {
    var url: String = ""
    var title: String = ""
    var atHome: Boolean = true
    var openedByPage: Boolean = false
    var desktop: Boolean = false
    var webView: WebView? = null
    var savedState: Bundle? = null
    var lastUsed: Long = 0
    var loading: Boolean = false
    var progress: Int = 0
    var error: PageError? = null

    /** Read by the request interceptor on a background thread. */
    @Volatile
    var requestPage: String = ""

    @Volatile
    var dangerUrl: String = ""

    val blocked = AtomicInteger()

    val label: String
        get() = title.ifBlank { if (url.isBlank()) "New tab" else UrlUtils.display(url) }
}

/** Process-wide tab list. Private tabs are never written to disk. */
object Tabs {
    val all = ArrayList<Tab>()
    val closed = ArrayList<Pair<String, String>>()
    var currentId = 0L
    private var nextId = 1L

    val current: Tab? get() = all.firstOrNull { it.id == currentId }

    fun create(isPrivate: Boolean): Tab {
        val tab = Tab(nextId++, isPrivate)
        all.add(tab)
        return tab
    }

    fun remove(tab: Tab) {
        val index = all.indexOf(tab)
        if (index < 0) return
        all.removeAt(index)
        if (!tab.isPrivate && tab.url.isNotBlank()) {
            closed.add(0, tab.title to tab.url)
            while (closed.size > 20) closed.removeAt(closed.lastIndex)
        }
        if (currentId == tab.id) {
            val sameKind = all.filter { it.isPrivate == tab.isPrivate }
            val next = sameKind.getOrNull((index - 1).coerceAtLeast(0)) ?: sameKind.lastOrNull() ?: all.lastOrNull()
            currentId = next?.id ?: 0L
        }
    }

    fun save(prefs: Prefs) {
        val tabs = JSONArray()
        all.filter { !it.isPrivate }.forEach {
            tabs.put(
                JSONObject().put("url", it.url).put("title", it.title)
                    .put("home", it.atHome).put("current", it.id == currentId)
            )
        }
        val old = JSONArray()
        closed.forEach { old.put(JSONObject().put("title", it.first).put("url", it.second)) }
        prefs.setText("tabs", tabs.toString())
        prefs.setText("closedTabs", old.toString())
    }

    fun restore(prefs: Prefs) {
        if (all.isNotEmpty()) return
        try {
            val tabs = JSONArray(prefs.text("tabs", "[]"))
            for (i in 0 until tabs.length()) {
                val item = tabs.getJSONObject(i)
                val tab = create(false)
                tab.url = item.optString("url")
                tab.title = item.optString("title")
                tab.atHome = item.optBoolean("home", tab.url.isBlank())
                if (item.optBoolean("current")) currentId = tab.id
            }
            val old = JSONArray(prefs.text("closedTabs", "[]"))
            for (i in 0 until old.length()) {
                val item = old.getJSONObject(i)
                closed.add(item.optString("title") to item.optString("url"))
            }
        } catch (_: Exception) {
            all.clear()
        }
    }
}
