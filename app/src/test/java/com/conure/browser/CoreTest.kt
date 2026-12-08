// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    private val engine = "https://search.brave.com/search?q=%s"

    @Test fun addressesAndSearches() {
        assertEquals("https://example.com", UrlUtils.resolve("example.com", engine))
        assertEquals("http://example.com/a?b=1", UrlUtils.resolve("http://example.com/a?b=1", engine))
        assertEquals("https://192.168.0.1:8080/x", UrlUtils.resolve("192.168.0.1:8080/x", engine))
        assertEquals("https://search.brave.com/search?q=green+parrot", UrlUtils.resolve("green parrot", engine))
        assertEquals("https://search.brave.com/search?q=conure", UrlUtils.resolve("conure", engine))
        assertEquals("https://search.brave.com/search?q=3.14", UrlUtils.resolve("3.14", engine))
    }

    @Test fun unsafeSchemesAreRejected() {
        assertNull(UrlUtils.resolve("javascript:alert(1)", engine))
        assertNull(UrlUtils.resolve("FILE:///sdcard/a", engine))
        assertNull(UrlUtils.resolve("   ", engine))
    }

    @Test fun hosts() {
        assertEquals("evil.com", UrlUtils.host("https://good.com@evil.com/"))
        assertEquals("evil.com", UrlUtils.host("https://evil.com\\@good.com/"))
        assertEquals("a.b.com", UrlUtils.host("https://A.b.com.:443/p"))
        assertEquals("bbc.co.uk", UrlUtils.siteOf("news.bbc.co.uk"))
        assertEquals("example.com", UrlUtils.siteOf("cdn.example.com"))
    }

    @Test fun filterRules() {
        val rules = FilterRules()
        assertTrue(rules.add("||ads.example^"))
        assertTrue(rules.add("||tracker.test^\$third-party"))
        assertFalse(rules.add("||site.test/banner.js"))
        assertFalse(rules.add("||site.test^\$script,domain=a.com"))
        assertFalse(rules.add("example.com##.ad"))
        rules.add("@@||ok.ads.example^")
        assertTrue(rules.matches("x.ads.example", false))
        assertFalse(rules.matches("ok.ads.example", true))
        assertTrue(rules.matches("tracker.test", true))
        assertFalse(rules.matches("tracker.test", false))
        assertFalse(rules.matches("notads.example", true))
    }
}
