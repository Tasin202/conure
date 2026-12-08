// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.content.Context
import android.content.SharedPreferences

class Prefs(context: Context) {
    val raw: SharedPreferences = context.getSharedPreferences("conure", Context.MODE_PRIVATE)

    fun flag(key: String, default: Boolean) = raw.getBoolean(key, default)
    fun setFlag(key: String, value: Boolean) = raw.edit().putBoolean(key, value).apply()
    fun text(key: String, default: String = "") = raw.getString(key, default) ?: default
    fun setText(key: String, value: String) = raw.edit().putString(key, value).apply()
    fun number(key: String) = raw.getLong(key, 0L)
    fun setNumber(key: String, value: Long) = raw.edit().putLong(key, value).apply()

    val engine: Int get() = number(ENGINE).toInt().coerceIn(0, ENGINE_NAMES.lastIndex)

    val searchTemplate: String
        get() = when (engine) {
            1 -> "https://www.google.com/search?q=%s"
            2 -> "https://duckduckgo.com/?q=%s"
            3 -> text(CUSTOM_SEARCH).takeIf { UrlUtils.isValidSearchTemplate(it) } ?: BRAVE
            else -> BRAVE
        }

    /** Empty for engines without a suggestion service. */
    val suggestTemplate: String
        get() = when (engine) {
            0 -> "https://search.brave.com/api/suggest?q=%s"
            1 -> "https://suggestqueries.google.com/complete/search?client=firefox&q=%s"
            2 -> "https://duckduckgo.com/ac/?type=list&q=%s"
            else -> ""
        }

    var allowedSites: Set<String>
        get() = raw.getStringSet(ALLOWED, emptySet())?.toSet() ?: emptySet()
        set(value) = raw.edit().putStringSet(ALLOWED, value).apply()

    companion object {
        private const val BRAVE = "https://search.brave.com/search?q=%s"
        val ENGINE_NAMES = arrayOf("Brave Search", "Google", "DuckDuckGo", "Custom")
        const val ENGINE = "engine"
        const val CUSTOM_SEARCH = "customSearch"
        const val SUGGEST = "suggestions"
        const val HOMEPAGE = "homepage"
        const val THEME = "theme"
        const val WALLPAPER = "wallpaper"
        const val SHIELD = "shield"
        const val SHIELD_ADS = "shieldAds"
        const val SHIELD_TRACKERS = "shieldTrackers"
        const val SHIELD_DANGER = "shieldDanger"
        const val AUTO_UPDATE = "autoUpdate"
        const val LISTS_UPDATED = "listsUpdated"
        const val ALLOWED = "allowedSites"
        const val COOKIES = "cookies"
        const val BLOCK_THIRD_COOKIES = "blockThirdCookies"
        const val JAVASCRIPT = "javascript"
        const val HTTPS_ONLY = "httpsOnly"
        const val ALLOW_LOCATION = "askLocation"
        const val ALLOW_CAMERA = "askCamera"
        const val ALLOW_MIC = "askMic"
        const val ASK_DOWNLOAD = "askDownload"
        const val WIFI_ONLY = "wifiOnly"
        const val HISTORY_CLEARED = "historyCleared"
        const val HAD_PRIVATE = "hadPrivate"
    }
}
