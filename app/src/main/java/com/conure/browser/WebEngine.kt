// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.http.SslError
import android.os.Message
import android.view.View
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ServiceWorkerClient
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream

/** Things a page can ask the browser screen to do. */
interface BrowserHost {
    fun refresh(tab: Tab)
    fun visited(tab: Tab, url: String)
    fun titled(tab: Tab, title: String)
    fun external(tab: Tab, url: String)
    fun insecure(tab: Tab, url: String): Boolean
    fun download(tab: Tab, url: String, userAgent: String, disposition: String?, mime: String?)
    fun longPress(tab: Tab, webView: WebView): Boolean
    fun newWindow(opener: Tab, message: Message): Boolean
    fun closeWindow(tab: Tab)
    fun crashed(tab: Tab)
    fun chooseFiles(callback: ValueCallback<Array<android.net.Uri>>, params: WebChromeClient.FileChooserParams): Boolean
    fun mediaRequest(tab: Tab, request: PermissionRequest)
    fun locationRequest(tab: Tab, origin: String, callback: GeolocationPermissions.Callback)
    fun enterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback)
    fun exitFullscreen()
}

object WebEngine {
    private fun emptyResponse() =
        WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    fun create(context: Context, app: App, tab: Tab, host: BrowserHost): WebView {
        val webView = WebView(context)
        if (tab.isPrivate) Profiles.attach(webView, app.prefs)
        webView.settings.apply {
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            mediaPlaybackRequiresUserGesture = true
        }
        if (tab.isPrivate) webView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        apply(webView, app.prefs, tab)
        webView.webViewClient = client(app, tab, host)
        webView.webChromeClient = chrome(tab, host)
        webView.setDownloadListener { url, userAgent, disposition, mime, _ ->
            host.download(tab, url, userAgent, disposition, mime)
        }
        webView.setOnLongClickListener { host.longPress(tab, webView) }

        // Requests made by service workers bypass WebViewClient, so filter them too.
        Profiles.serviceWorkers(tab.isPrivate).setServiceWorkerClient(object : ServiceWorkerClient() {
            override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                val url = request.url.toString()
                val page = request.requestHeaders["Referer"] ?: url
                return if (app.shield.check(url, page, false) != null) emptyResponse() else null
            }
        })
        return webView
    }

    /** Applies user settings, both to new and to already open pages. */
    @SuppressLint("SetJavaScriptEnabled")
    fun apply(webView: WebView, prefs: Prefs, tab: Tab) {
        val settings = webView.settings
        settings.javaScriptEnabled = prefs.flag(Prefs.JAVASCRIPT, true)
        settings.setGeolocationEnabled(prefs.flag(Prefs.ALLOW_LOCATION, true))
        val mobile = WebSettings.getDefaultUserAgent(webView.context)
        settings.userAgentString = if (tab.desktop) {
            mobile.replace(Regex("\\(Linux; [^)]*\\)"), "(X11; Linux x86_64)").replace(" Mobile", "")
        } else {
            mobile.replace("; wv)", ")")
        }
        val cookies = Profiles.cookies(tab.isPrivate)
        cookies.setAcceptCookie(prefs.flag(Prefs.COOKIES, true))
        cookies.setAcceptThirdPartyCookies(webView, !prefs.flag(Prefs.BLOCK_THIRD_COOKIES, true))
    }

    private fun client(app: App, tab: Tab, host: BrowserHost) = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url.toString()
            val main = request.isForMainFrame
            if (main) {
                tab.requestPage = url
                tab.dangerUrl = ""
                tab.blocked.set(0)
            }
            if (app.shield.check(url, tab.requestPage, main) == null) return null
            tab.blocked.incrementAndGet()
            if (main) tab.dangerUrl = url
            view.post { host.refresh(tab) }
            return emptyResponse()
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url.toString()
            if (request.isForMainFrame) tab.requestPage = url
            return when (request.url.scheme?.lowercase()) {
                "https" -> false
                "http" -> request.isForMainFrame && host.insecure(tab, url)
                "about", "blob", "data" -> false
                "file", "content", "javascript" -> true
                else -> {
                    if (request.isForMainFrame) host.external(tab, url)
                    true
                }
            }
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            tab.requestPage = url
            tab.loading = true
            tab.url = url
            tab.error = if (url == tab.dangerUrl) PageError(
                "Conure Shield blocked this site",
                "${UrlUtils.host(url)} is on a list of malicious or deceptive sites.",
                "Allow this site anyway"
            ) {
                app.shield.setSiteAllowed(UrlUtils.host(url), true)
                tab.error = null
                view.reload()
            } else null
            host.refresh(tab)
        }

        override fun onPageFinished(view: WebView, url: String) {
            tab.loading = false
            host.refresh(tab)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            tab.url = url
            if (!isReload && tab.error == null) host.visited(tab, url)
            host.refresh(tab)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            tab.loading = false
            tab.error = PageError(
                "This page did not load",
                "${error.description}\n\nCheck the address and your connection.",
                "Try again"
            ) {
                tab.error = null
                view.loadUrl(request.url.toString())
            }
            host.refresh(tab)
        }

        /** Certificate errors are never bypassed. */
        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (error.url != tab.requestPage) return
            tab.loading = false
            tab.url = error.url
            tab.error = PageError(
                "Connection is not secure",
                "The certificate for ${UrlUtils.host(error.url)} could not be verified, so Conure stopped the connection. " +
                    "Check that your device date and time are correct.",
                "Try again"
            ) {
                tab.error = null
                view.loadUrl(error.url)
            }
            host.refresh(tab)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            host.crashed(tab)
            return true
        }
    }

    private fun chrome(tab: Tab, host: BrowserHost) = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            tab.progress = newProgress
            if (newProgress == 100) tab.loading = false
            host.refresh(tab)
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            host.titled(tab, title.orEmpty())
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean =
            isUserGesture && host.newWindow(tab, resultMsg)

        override fun onCloseWindow(window: WebView) {
            host.closeWindow(tab)
        }

        override fun onShowFileChooser(
            webView: WebView,
            filePathCallback: ValueCallback<Array<android.net.Uri>>,
            fileChooserParams: FileChooserParams
        ): Boolean = host.chooseFiles(filePathCallback, fileChooserParams)

        override fun onPermissionRequest(request: PermissionRequest) {
            host.mediaRequest(tab, request)
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            host.locationRequest(tab, origin, callback)
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            host.enterFullscreen(view, callback)
        }

        override fun onHideCustomView() {
            host.exitFullscreen()
        }
    }
}
