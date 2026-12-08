// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

/**
 * Domain-level subset of the Adblock filter syntax. Only whole-domain rules are used
 * (||domain^ and @@||domain^). Path, cosmetic and script rules are deliberately skipped.
 */
class FilterRules {
    private val always = HashSet<String>()
    private val thirdPartyOnly = HashSet<String>()
    private val allowed = HashSet<String>()

    val size: Int get() = always.size + thirdPartyOnly.size

    /** Accepts one line of a filter list. Returns true if it added a blocking rule. */
    fun add(line: String): Boolean {
        var text = line.trim()
        val exception = text.startsWith("@@")
        if (exception) text = text.substring(2)
        if (!text.startsWith("||")) return false
        val caret = text.indexOf('^')
        if (caret < 3) return false
        val domain = text.substring(2, caret).lowercase()
        if (!domainPattern.matches(domain)) return false
        val tail = text.substring(caret + 1)
        var thirdParty = false
        if (tail.isNotEmpty()) {
            if (!tail.startsWith("$")) return false
            for (option in tail.substring(1).split(',')) {
                when (option) {
                    "third-party", "3p" -> thirdParty = true
                    "all", "doc", "document" -> Unit
                    else -> return false
                }
            }
        }
        if (exception) {
            allowed.add(domain)
            return false
        }
        if (thirdParty) thirdPartyOnly.add(domain) else always.add(domain)
        return true
    }

    fun matches(host: String, isThirdParty: Boolean): Boolean {
        var candidate = host
        var blocked = false
        while (candidate.contains('.')) {
            if (candidate in allowed) return false
            if (candidate in always || (isThirdParty && candidate in thirdPartyOnly)) blocked = true
            candidate = candidate.substringAfter('.')
        }
        return blocked
    }

    private companion object {
        val domainPattern = Regex("^[a-z0-9_-]+(\\.[a-z0-9_-]+)+$")
    }
}
