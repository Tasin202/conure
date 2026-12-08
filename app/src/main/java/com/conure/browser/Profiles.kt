// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.webkit.CookieManager
import android.webkit.ServiceWorkerController
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Private tabs use their own WebView profile (separate cookies, storage and cache).
 * Without that support, private tabs are disabled and never fall back to the normal profile.
 */
object Profiles {
    private const val PREFIX = "private-"
    private var privateName: String? = null
    private var cleaned = false

    val supported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    /** Removes private profiles left behind by an earlier run. Call before creating any WebView. */
    fun deleteLeftovers(prefs: Prefs) {
        if (cleaned) return
        cleaned = true
        if (!prefs.flag(Prefs.HAD_PRIVATE, false) || !supported) return
        try {
            val store = ProfileStore.getInstance()
            store.allProfileNames.filter { it.startsWith(PREFIX) }.forEach { store.deleteProfile(it) }
            prefs.setFlag(Prefs.HAD_PRIVATE, false)
        } catch (_: IllegalStateException) {
            // Profile still in use; it is retried on the next start.
        }
    }

    /** Must be the first call made on a new private WebView. */
    fun attach(webView: WebView, prefs: Prefs) {
        val name = privateName ?: (PREFIX + System.currentTimeMillis()).also { privateName = it }
        prefs.setFlag(Prefs.HAD_PRIVATE, true)
        WebViewCompat.setProfile(webView, name)
    }

    fun cookies(isPrivate: Boolean): CookieManager {
        val name = privateName
        return if (isPrivate && name != null) ProfileStore.getInstance().getOrCreateProfile(name).cookieManager
        else CookieManager.getInstance()
    }

    fun serviceWorkers(isPrivate: Boolean): ServiceWorkerController {
        val name = privateName
        return if (isPrivate && name != null) ProfileStore.getInstance().getOrCreateProfile(name).serviceWorkerController
        else ServiceWorkerController.getInstance()
    }

    /** Called when the last private tab closes. The next session gets a fresh profile. */
    fun endPrivateSession() {
        val name = privateName ?: return
        val profile = ProfileStore.getInstance().getOrCreateProfile(name)
        profile.cookieManager.removeAllCookies(null)
        profile.webStorage.deleteAllData()
        profile.geolocationPermissions.clearAll()
        privateName = null
    }
}
