package com.musemultiaccount.app

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity

/**
 * One account's Muse web session, running in that account's own process
 * (:acc1..:acc10) with its own WebView data directory. The user logs in
 * inside this screen; the app never asks for or stores credentials.
 *
 * Subclasses exist only so the manifest can put each slot in its own
 * process — all behaviour lives here.
 */
open class WebViewActivity : AppCompatActivity() {

    companion object {
        const val MUSE_URL = "https://muse.ai"
        const val EXTRA_ACCOUNT_ID = "account_id"
        const val EXTRA_NAME = "name"
        const val EXTRA_EMAIL = "email"
        const val EXTRA_SLOT = "slot"
        const val EXTRA_ACCOUNTS_JSON = "accounts_json"
        private const val FILE_CHOOSER_REQUEST = 1001

        /**
         * A desktop-style Chrome user agent without the WebView ("wv") token,
         * so login pages (including Google sign-in) treat this as a normal
         * browser instead of rejecting an embedded WebView.
         */
        private const val CHROME_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        fun openAccount(ctx: Context, account: Account, allAccounts: List<Account>) {
            val intent = Intent().apply {
                component = ComponentName(
                    ctx.packageName,
                    "${ctx.packageName}.WebViewAcc${account.slot}Activity",
                )
                putExtra(EXTRA_ACCOUNT_ID, account.id)
                putExtra(EXTRA_NAME, account.name)
                putExtra(EXTRA_EMAIL, account.email)
                putExtra(EXTRA_SLOT, account.slot)
                putExtra(EXTRA_ACCOUNTS_JSON, AccountStore.toJson(allAccounts))
            }
            ctx.startActivity(intent)
        }
    }

    private lateinit var webView: WebView
    private var popupWebView: WebView? = null
    private lateinit var container: FrameLayout
    private lateinit var progressBar: ProgressBar
    private var accounts: List<Account> = emptyList()
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var currentName: String = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        // Night mode already applied in App.onCreate.
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_webview)

        currentName = intent.getStringExtra(EXTRA_NAME) ?: ""
        accounts = AccountStore.fromJson(intent.getStringExtra(EXTRA_ACCOUNTS_JSON))
        if (currentName.isEmpty()) {
            finish()
            return
        }

        val currentSlot = intent.getIntExtra(EXTRA_SLOT, 1)
        val current = accounts.firstOrNull { it.slot == currentSlot }
        val color = current?.displayColor() ?: AccountStore.PALETTE[0]
        val chipAvatar = findViewById<TextView>(R.id.chipAvatar)
        chipAvatar.typeface =
            androidx.core.content.res.ResourcesCompat.getFont(this, R.font.fraunces_bold)
        chipAvatar.text = current?.initial() ?: currentName.firstOrNull()?.uppercase() ?: "?"
        chipAvatar.backgroundTintList = ColorStateList.valueOf(color)
        findViewById<TextView>(R.id.accountName).text = currentName
        AccountStore.markOpened(this, currentSlot)

        findViewById<ImageButton>(R.id.backButton).setOnClickListener { finish() }
        findViewById<View>(R.id.accountChip).setOnClickListener { anchor ->
            showSwitchMenu(anchor)
        }
        findViewById<ImageButton>(R.id.switchButton).setOnClickListener { anchor ->
            showSwitchMenu(anchor)
        }

        progressBar = findViewById(R.id.progressBar)
        progressBar.progressTintList = ColorStateList.valueOf(color)
        container = findViewById(R.id.webContainer)

        webView = WebView(this)
        configureWebView(webView)
        container.addView(
            webView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        webView.loadUrl(MUSE_URL)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val popup = popupWebView
                when {
                    popup != null && popup.canGoBack() -> popup.goBack()
                    popup != null -> closePopup()
                    webView.canGoBack() -> webView.goBack()
                    else -> finish()
                }
            }
        })
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebView(wv: WebView) {
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = CHROME_UA
        }
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                // Keep all navigation inside this WebView (same session).
                return false
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                progressBar.visibility = View.VISIBLE
            }

            override fun onPageFinished(view: WebView, url: String) {
                progressBar.visibility = View.GONE
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError,
            ) {
                if (request.isForMainFrame) {
                    progressBar.visibility = View.GONE
                    Toast.makeText(
                        this@WebViewActivity,
                        "Failed to load the page. Check your connection and reload.",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progressBar.progress = newProgress
                progressBar.visibility =
                    if (newProgress >= 100) View.GONE else View.VISIBLE
            }

            // Login flows sometimes open a popup window (OAuth). Show it as
            // an overlay WebView in the same process/session; window.close()
            // dismisses it via onCloseWindow.
            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: android.os.Message,
            ): Boolean {
                val popup = WebView(this@WebViewActivity)
                configureWebView(popup)
                container.addView(
                    popup,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
                popupWebView = popup
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = popup
                resultMsg.sendToTarget()
                return true
            }

            // The web UI's attachment (+) button uses <input type="file">;
            // without this the tap does nothing. Open the system picker
            // (photos/files, multi-select when the page allows it).
            override fun onShowFileChooser(
                webView: WebView,
                filePathCallback: ValueCallback<Array<Uri>>,
                fileChooserParams: FileChooserParams,
            ): Boolean {
                this@WebViewActivity.filePathCallback?.onReceiveValue(null)
                this@WebViewActivity.filePathCallback = filePathCallback
                val intent = fileChooserParams.createIntent().apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    if (fileChooserParams.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    }
                }
                return try {
                    @Suppress("DEPRECATION")
                    startActivityForResult(intent, FILE_CHOOSER_REQUEST)
                    true
                } catch (e: Exception) {
                    this@WebViewActivity.filePathCallback = null
                    Toast.makeText(
                        this@WebViewActivity,
                        "No file picker available on this device.",
                        Toast.LENGTH_LONG,
                    ).show()
                    false
                }
            }

            override fun onCloseWindow(window: WebView) {
                if (window == popupWebView) closePopup()
            }
        }
    }

    private fun closePopup() {
        val popup = popupWebView ?: return
        container.removeView(popup)
        popup.destroy()
        popupWebView = null
    }

    private fun showSwitchMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        for (account in accounts) {
            val label = if (account.name == currentName) "● ${account.name}" else account.name
            menu.menu.add(0, account.slot, 0, label)
        }
        menu.menu.add(1, 100, 0, "Muat Ulang")
        menu.menu.add(1, 101, 0, "Manage accounts")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                100 -> webView.reload()
                101 -> {
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    )
                    finish()
                }
                else -> {
                    val target = accounts.firstOrNull { it.slot == item.itemId }
                    if (target != null && target.name != currentName) {
                        openAccount(this, target, accounts)
                        finish()
                    }
                }
            }
            true
        }
        menu.show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == FILE_CHOOSER_REQUEST) {
            val result = if (resultCode == RESULT_OK && data != null) {
                val clip = data.clipData
                if (clip != null && clip.itemCount > 0) {
                    Array(clip.itemCount) { i -> clip.getItemAt(i).uri }
                } else {
                    WebChromeClient.FileChooserParams.parseResult(resultCode, data)
                }
            } else {
                null
            }
            filePathCallback?.onReceiveValue(result)
            filePathCallback = null
        }
    }

    override fun onDestroy() {
        popupWebView?.destroy()
        popupWebView = null
        if (::webView.isInitialized) {
            container.removeView(webView)
            webView.destroy()
        }
        super.onDestroy()
    }
}

/** Manifest-declared subclasses, one per WebView process. */
class WebViewAcc1Activity : WebViewActivity()
class WebViewAcc2Activity : WebViewActivity()
class WebViewAcc3Activity : WebViewActivity()
class WebViewAcc4Activity : WebViewActivity()
class WebViewAcc5Activity : WebViewActivity()
class WebViewAcc6Activity : WebViewActivity()
class WebViewAcc7Activity : WebViewActivity()
class WebViewAcc8Activity : WebViewActivity()
class WebViewAcc9Activity : WebViewActivity()
class WebViewAcc10Activity : WebViewActivity()
