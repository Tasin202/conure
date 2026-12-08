// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import java.net.URLEncoder

/** Pure URL logic, kept free of Android types so it can be unit tested. */
object UrlUtils {
    private val blockedSchemes = listOf("javascript:", "file:", "content:", "data:", "intent:")
    private val hostLike = Regex(
        "^(localhost|(\\d{1,3}\\.){3}\\d{1,3}|([\\p{L}\\p{N}_-]+\\.)+(\\p{L}{2,}|xn--[a-z0-9-]+))(:\\d{1,5})?([/?#]\\S*)?$",
        RegexOption.IGNORE_CASE
    )

    fun isWebUrl(url: String): Boolean {
        val lower = url.lowercase()
        return (lower.startsWith("http://") || lower.startsWith("https://")) && host(url).isNotEmpty()
    }

    /** True when the typed text should be opened as an address instead of searched. */
    fun looksLikeAddress(input: String): Boolean {
        val text = input.trim()
        if (text.any { it.isWhitespace() }) return false
        return isWebUrl(text) || hostLike.matches(text)
    }

    /** Returns the URL to load, or null if the input is empty or uses an unsafe scheme. */
    fun resolve(input: String, searchTemplate: String): String? {
        val text = input.trim()
        if (text.isEmpty()) return null
        if (blockedSchemes.any { text.startsWith(it, ignoreCase = true) }) return null
        if (looksLikeAddress(text)) {
            return if (isWebUrl(text)) text else "https://$text"
        }
        return searchUrl(text, searchTemplate)
    }

    fun searchUrl(query: String, template: String): String =
        template.replace("%s", URLEncoder.encode(query, "UTF-8"))

    fun isValidSearchTemplate(template: String): Boolean =
        template.startsWith("https://") && template.contains("%s") &&
            host(template).contains('.')

    fun host(url: String): String {
        val schemeEnd = url.indexOf("://")
        if (schemeEnd <= 0) return ""
        val rest = url.substring(schemeEnd + 3).replace('\\', '/')
        val end = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }
        var authority = if (end < 0) rest else rest.substring(0, end)
        authority = authority.substringAfterLast('@')
        if (authority.startsWith("[")) return authority.substringBefore(']') + "]"
        return authority.substringBefore(':').lowercase().trimEnd('.')
    }

    /** Approximation of the registrable domain, used for first-party / third-party checks. */
    fun siteOf(host: String): String {
        if (host.all { it.isDigit() || it == '.' }) return host
        val parts = host.split('.')
        if (parts.size <= 2) return host
        val secondLevel = setOf("co", "com", "net", "org", "gov", "edu", "ac")
        val take = if (parts.last().length == 2 && parts[parts.size - 2] in secondLevel) 3 else 2
        return parts.takeLast(take).joinToString(".")
    }

    fun display(url: String): String {
        val h = host(url)
        return if (h.isEmpty()) url else h.removePrefix("www.")
    }
}
