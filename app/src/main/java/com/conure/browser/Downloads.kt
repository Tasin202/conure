// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.URLUtil

object Downloads {
    fun fileName(url: String, disposition: String?, mime: String?): String =
        URLUtil.guessFileName(url, disposition, mime)
            .replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_")
            .trimStart('.')
            .ifBlank { "download" }

    fun manager(context: Context) = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    /** Hands the file to Android's download manager. Returns a message for the user. */
    fun start(
        context: Context,
        url: String,
        name: String,
        mime: String?,
        userAgent: String?,
        cookie: String?,
        referer: String?,
        wifiOnly: Boolean
    ): String = try {
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(name)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            .setAllowedOverMetered(!wifiOnly)
        if (!mime.isNullOrBlank()) request.setMimeType(mime)
        if (!userAgent.isNullOrBlank()) request.addRequestHeader("User-Agent", userAgent)
        if (!cookie.isNullOrBlank()) request.addRequestHeader("Cookie", cookie)
        if (!referer.isNullOrBlank()) request.addRequestHeader("Referer", referer)
        manager(context).enqueue(request)
        if (wifiOnly) "Download queued (unmetered networks only)" else "Downloading $name"
    } catch (e: Exception) {
        "Download failed: ${e.message ?: "not supported"}"
    }
}
