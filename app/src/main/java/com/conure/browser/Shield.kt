// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.content.Context
import java.io.File
import java.net.URL
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.HttpsURLConnection

enum class Category(
    val title: String,
    val prefKey: String,
    val source: String,
    val sourceName: String,
    val minimumRules: Int,
    val seed: List<String>
) {
    DANGER(
        "Malicious and deceptive sites", Prefs.SHIELD_DANGER,
        "https://ublockorigin.github.io/uAssets/filters/badware.txt", "uBlock filters: Badware risks (GPL-3.0)",
        20, emptyList()
    ),
    ADS(
        "Advertising", Prefs.SHIELD_ADS,
        "https://easylist.to/easylist/easylist.txt", "EasyList (GPL-3.0 / CC BY-SA 3.0)",
        1000,
        listOf(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
            "adnxs.com", "adsrvr.org", "amazon-adsystem.com", "taboola.com", "outbrain.com", "criteo.com",
            "criteo.net", "pubmatic.com", "rubiconproject.com", "openx.net", "popads.net", "popcash.net",
            "propellerads.com", "adform.net", "smartadserver.com", "media.net", "mgid.com", "revcontent.com"
        )
    ),
    TRACKERS(
        "Trackers", Prefs.SHIELD_TRACKERS,
        "https://easylist.to/easylist/easyprivacy.txt", "EasyPrivacy (GPL-3.0 / CC BY-SA 3.0)",
        1000,
        listOf(
            "google-analytics.com", "scorecardresearch.com", "quantserve.com", "hotjar.com", "mixpanel.com",
            "segment.io", "fullstory.com", "mouseflow.com", "crazyegg.com", "chartbeat.com",
            "bluekai.com", "demdex.net", "krxd.net", "mathtag.com", "clarity.ms", "appsflyer.com"
        )
    )
}

class Shield(context: Context, private val prefs: Prefs) {
    private val directory = File(context.filesDir, "filters")

    @Volatile
    private var rules: Map<Category, FilterRules> = Category.values().associateWith { seeded(it) }

    @Volatile
    var allowedSites: Set<String> = prefs.allowedSites
        private set

    private val pending = Category.values().associateWith { AtomicLong() }

    private fun seeded(category: Category) = FilterRules().also { set ->
        category.seed.forEach { set.add("||$it^") }
    }

    val ruleCount: Int get() = rules.values.sumOf { it.size }

    fun load() {
        rules = Category.values().associateWith { category ->
            val set = seeded(category)
            val file = File(directory, category.name)
            if (file.exists()) {
                try {
                    file.forEachLine { set.add(it) }
                } catch (_: Exception) {
                    // A damaged list falls back to the built-in rules.
                }
            }
            set
        }
    }

    fun isSiteAllowed(host: String) = host.removePrefix("www.") in allowedSites

    fun setSiteAllowed(host: String, allowed: Boolean) {
        val site = host.removePrefix("www.")
        allowedSites = if (allowed) allowedSites + site else allowedSites - site
        prefs.allowedSites = allowedSites
    }

    /** Called on WebView background threads. Returns why a request should be blocked, or null. */
    fun check(url: String, pageUrl: String, mainFrame: Boolean): Category? {
        if (!prefs.flag(Prefs.SHIELD, true)) return null
        val host = UrlUtils.host(url)
        if (host.isEmpty()) return null
        val pageHost = if (mainFrame) host else UrlUtils.host(pageUrl)
        if (isSiteAllowed(pageHost)) return null
        val thirdParty = UrlUtils.siteOf(host) != UrlUtils.siteOf(pageHost)
        for (category in Category.values()) {
            // Never block a page you navigated to yourself unless it is on the danger list.
            if (mainFrame && category != Category.DANGER) continue
            if (!prefs.flag(category.prefKey, true)) continue
            if (rules[category]?.matches(host, thirdParty) == true) {
                pending[category]?.incrementAndGet()
                return category
            }
        }
        return null
    }

    fun total(category: Category): Long =
        prefs.number("count_${category.name}") + (pending[category]?.get() ?: 0)

    fun saveCounts() {
        for (category in Category.values()) {
            val added = pending[category]?.getAndSet(0) ?: 0
            if (added > 0) {
                prefs.setNumber("count_${category.name}", prefs.number("count_${category.name}") + added)
            }
        }
    }

    fun autoUpdate(executor: ExecutorService) {
        if (!prefs.flag(Prefs.AUTO_UPDATE, false)) return
        if (System.currentTimeMillis() - prefs.number(Prefs.LISTS_UPDATED) < FOUR_DAYS) return
        executor.execute { update() }
    }

    /** Downloads every list. A list that fails validation leaves the previous copy in place. */
    fun update(): String {
        directory.mkdirs()
        val failures = ArrayList<String>()
        for (category in Category.values()) {
            try {
                download(category)
            } catch (e: Exception) {
                failures.add("${category.title}: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        load()
        if (failures.isEmpty()) prefs.setNumber(Prefs.LISTS_UPDATED, System.currentTimeMillis())
        return if (failures.isEmpty()) "Filter lists updated: $ruleCount domain rules"
        else "Update incomplete. " + failures.joinToString("; ")
    }

    private fun download(category: Category) {
        val connection = URL(category.source).openConnection() as HttpsURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 20000
        val temp = File(directory, category.name + ".tmp")
        try {
            if (connection.responseCode != 200) throw IllegalStateException("server returned ${connection.responseCode}")
            val parsed = FilterRules()
            var read = 0L
            temp.bufferedWriter().use { writer ->
                connection.inputStream.bufferedReader().use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        read += line.length
                        if (read > MAX_BYTES) throw IllegalStateException("list is too large")
                        if (line.startsWith("||") || line.startsWith("@@||")) {
                            parsed.add(line)
                            writer.write(line)
                            writer.newLine()
                        }
                    }
                }
            }
            if (parsed.size < category.minimumRules) throw IllegalStateException("list looks incomplete")
            if (!temp.renameTo(File(directory, category.name))) throw IllegalStateException("could not save")
        } finally {
            temp.delete()
            connection.disconnect()
        }
    }

    private companion object {
        const val FOUR_DAYS = 4L * 24 * 60 * 60 * 1000
        const val MAX_BYTES = 12L * 1024 * 1024
    }
}
