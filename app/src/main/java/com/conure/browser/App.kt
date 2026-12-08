// SPDX-License-Identifier: GPL-3.0-or-later
package com.conure.browser

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import java.util.concurrent.Executors

class App : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var db: Db
        private set
    lateinit var shield: Shield
        private set

    /** Single background thread for disk and database work. */
    val io = Executors.newSingleThreadExecutor()

    /** Separate thread so slow downloads never delay database writes. */
    val network = Executors.newSingleThreadExecutor()

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        db = Db(this)
        shield = Shield(this, prefs)
        applyTheme(prefs.number(Prefs.THEME).toInt())
        io.execute { shield.load() }
        shield.autoUpdate(network)
        Tabs.restore(prefs)
    }

    fun applyTheme(choice: Int) {
        AppCompatDelegate.setDefaultNightMode(
            when (choice) {
                1 -> AppCompatDelegate.MODE_NIGHT_NO
                2 -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }
}
