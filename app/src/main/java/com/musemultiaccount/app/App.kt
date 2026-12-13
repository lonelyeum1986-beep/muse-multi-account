package com.musemultiaccount.app

import android.app.Application
import android.webkit.WebView

/**
 * Sets a per-process WebView data directory suffix for the account
 * processes (:acc1..:acc10). Each account's WebView then keeps its own
 * cookies and storage, so accounts never log each other out.
 *
 * Must run before any WebView is created in the process — Application
 * onCreate is the right place. The main process never creates a WebView,
 * so it keeps the default directory (unused).
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        ThemeStore.apply(this)
        val processName = Application.getProcessName() ?: return
        val slot = processName.substringAfterLast(":acc", "")
            .toIntOrNull()
            ?.takeIf { it in 1..AccountStore.MAX_ACCOUNTS }
            ?: return
        WebView.setDataDirectorySuffix("acc$slot")
    }
}
