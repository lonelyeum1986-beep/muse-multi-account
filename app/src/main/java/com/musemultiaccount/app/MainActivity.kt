package com.musemultiaccount.app

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.snackbar.Snackbar
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Account list: the home screen (UI v2, Grafit). Tap an account to open its
 * Muse session (1-tap switch). "Continue" reopens the most recently used
 * account. Add / edit / delete live in bottom sheets; delete can be undone
 * from the snackbar before the session data is actually removed.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var root: View
    private lateinit var accountListView: LinearLayout
    private lateinit var emptyState: View
    private lateinit var addButton: MaterialButton
    private lateinit var countLabel: TextView
    private lateinit var slotDots: LinearLayout
    private lateinit var slotNote: TextView
    private lateinit var continueCard: View
    private var accounts = mutableListOf<Account>()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Night mode already applied in App.onCreate.
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        root = findViewById(R.id.root)
        accountListView = findViewById(R.id.accountList)
        emptyState = findViewById(R.id.emptyState)
        addButton = findViewById(R.id.addButton)
        countLabel = findViewById(R.id.countLabel)
        // Footer slot text is JetBrains Mono 400 in the mockup; set the
        // single-weight font file directly so family weight matching
        // can never substitute another face.
        ResourcesCompat.getFont(this, R.font.jetbrains_mono_regular)?.let { mono ->
            countLabel.typeface = mono
            findViewById<TextView>(R.id.slotNote).typeface = mono
        }
        slotDots = findViewById(R.id.slotDots)
        slotNote = findViewById(R.id.slotNote)
        continueCard = findViewById(R.id.continueCard)
        addButton.setOnClickListener { showAccountSheet(existing = null) }
        findViewById<View>(R.id.themeToggle).setOnClickListener {
            ThemeStore.toggle(this)
            // AppCompat recreates the activity when the night mode changes.
        }
        // Tap the footer to check for updates manually.
        slotNote.setOnClickListener { UpdateChecker.checkManually(this) }
        refresh()
        UpdateChecker.checkAutomatically(this)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        // Merge last-opened stamps written by the WebView processes.
        accounts = AccountStore.loadAll(this)
            .map { it.copy(lastOpenedAt = AccountStore.lastOpenedFor(this, it)) }
            .toMutableList()

        val night = ThemeStore.isNight(this)
        findViewById<ImageView>(R.id.themeIcon)
            .setImageResource(if (night) R.drawable.ic_sun else R.drawable.ic_moon)
        findViewById<TextView>(R.id.themeLabel).text = if (night) "Light" else "Dark"

        accountListView.removeAllViews()
        for (account in accounts) {
            accountListView.addView(buildCard(account))
        }
        emptyState.visibility = if (accounts.isEmpty()) View.VISIBLE else View.GONE

        // Continue card: most recently opened account, if any.
        val last = accounts.filter { it.lastOpenedAt > 0 }.maxByOrNull { it.lastOpenedAt }
        if (last == null) {
            continueCard.visibility = View.GONE
        } else {
            continueCard.visibility = View.VISIBLE
            bindAvatar(findViewById(R.id.continueAvatar), last)
            findViewById<TextView>(R.id.continueName).text = last.name
            findViewById<TextView>(R.id.continueMeta).text =
                "Last opened ${relativeTime(last.lastOpenedAt)}"
            continueCard.setOnClickListener { openAccount(last) }
        }

        // Slot indicator: one dot per slot, filled = used.
        slotDots.removeAllViews()
        for (i in 1..AccountStore.MAX_ACCOUNTS) {
            val dot = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                    if (i > 1) marginStart = dp(5)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(
                        if (i <= accounts.size) ContextCompat.getColor(this@MainActivity, R.color.ink)
                        else ContextCompat.getColor(this@MainActivity, R.color.line),
                    )
                }
            }
            slotDots.addView(dot)
        }
        countLabel.text = "${accounts.size}/${AccountStore.MAX_ACCOUNTS}"

        val full = accounts.size >= AccountStore.MAX_ACCOUNTS
        addButton.isEnabled = !full
        addButton.text = when {
            full -> "All slots full"
            accounts.isEmpty() -> "Add your first account"
            else -> "Add account"
        }
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            null
        }
        slotNote.text = "Version ${version ?: "?"} · tap to check for updates"
    }

    private fun bindAvatar(avatar: TextView, account: Account) {
        // Avatar initial is Fraunces Bold (opsz 24 instance) in the mockup.
        avatar.typeface = ResourcesCompat.getFont(this, R.font.fraunces_bold)
        avatar.text = account.initial()
        avatar.backgroundTintList = ColorStateList.valueOf(account.displayColor())
    }

    private fun openAccount(account: Account) {
        val now = System.currentTimeMillis()
        val index = accounts.indexOfFirst { it.id == account.id }
        if (index >= 0) {
            accounts[index] = account.copy(lastOpenedAt = now)
            AccountStore.saveAll(this, accounts)
        }
        AccountStore.markOpened(this, account.slot)
        WebViewActivity.openAccount(this, account.copy(lastOpenedAt = now), accounts)
    }

    private fun buildCard(account: Account): View {
        val card = LayoutInflater.from(this)
            .inflate(R.layout.item_account, accountListView, false)
        bindAvatar(card.findViewById(R.id.avatar), account)
        card.findViewById<TextView>(R.id.name).text = account.name
        card.findViewById<TextView>(R.id.email).apply {
            typeface = ResourcesCompat.getFont(this@MainActivity, R.font.jetbrains_mono_regular)
            text = account.email.ifBlank { "no email yet" }
        }
        val statusDot = card.findViewById<View>(R.id.statusDot)
        val status = card.findViewById<TextView>(R.id.status)
        if (account.lastOpenedAt > 0) {
            statusDot.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.green))
            status.text = "Last opened ${relativeTime(account.lastOpenedAt)}"
        } else {
            statusDot.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.muted))
            status.text = "Never opened · tap to sign in"
        }
        card.setOnClickListener { openAccount(account) }
        card.findViewById<ImageButton>(R.id.menuButton).setOnClickListener {
            showActionsSheet(account)
        }
        return card
    }

    private fun showActionsSheet(account: Account) {
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_account_actions, null)
        bindAvatar(view.findViewById(R.id.actionAvatar), account)
        view.findViewById<TextView>(R.id.actionName).text = account.name
        view.findViewById<TextView>(R.id.actionEmail).apply {
            typeface = ResourcesCompat.getFont(this@MainActivity, R.font.jetbrains_mono_regular)
            text = account.email.ifBlank { "no email yet" }
        }
        val dialog = BottomSheetDialog(this)
        dialog.setContentView(view)
        view.findViewById<View>(R.id.actionOpen).setOnClickListener {
            dialog.dismiss()
            openAccount(account)
        }
        view.findViewById<View>(R.id.actionEdit).setOnClickListener {
            dialog.dismiss()
            showAccountSheet(existing = account)
        }
        view.findViewById<View>(R.id.actionDelete).setOnClickListener {
            dialog.dismiss()
            showDeleteDialog(account)
        }
        dialog.show()
    }

    /** Add (existing == null) or edit an account, with live preview. */
    private fun showAccountSheet(existing: Account?) {
        val slot = existing?.slot ?: AccountStore.nextFreeSlot(accounts)
        if (slot == null) {
            Toast.makeText(
                this,
                "Maximum ${AccountStore.MAX_ACCOUNTS} accounts",
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        val view = LayoutInflater.from(this).inflate(R.layout.sheet_account, null)
        val nameInput = view.findViewById<EditText>(R.id.nameInput)
        val emailInput = view.findViewById<EditText>(R.id.emailInput)
        val colorRow = view.findViewById<LinearLayout>(R.id.colorRow)
        val previewAvatar = view.findViewById<TextView>(R.id.previewAvatar)
        val previewName = view.findViewById<TextView>(R.id.previewName)
        val previewEmail = view.findViewById<TextView>(R.id.previewEmail)
        previewAvatar.typeface = ResourcesCompat.getFont(this, R.font.fraunces_bold)
        previewEmail.typeface = ResourcesCompat.getFont(this, R.font.jetbrains_mono_regular)

        view.findViewById<TextView>(R.id.sheetTitle).text =
            if (existing == null) "Add account" else "Edit account"
        view.findViewById<TextView>(R.id.sheetDesc).text = if (existing == null) {
            "This account uses slot $slot of ${AccountStore.MAX_ACCOUNTS}. " +
                "Sign-in happens inside the app after the account is saved."
        } else {
            "Change the name, email, and avatar color. The sign-in session stays unchanged."
        }
        view.findViewById<MaterialButton>(R.id.saveButton).text =
            if (existing == null) "Save account" else "Save changes"

        var selectedColor = existing?.displayColor()
            ?: AccountStore.PALETTE[accounts.size % AccountStore.PALETTE.size]

        fun updatePreview() {
            val name = nameInput.text.toString().trim()
            val email = emailInput.text.toString().trim()
            previewName.text = name.ifBlank { "Account name" }
            previewEmail.text = email.ifBlank { "no email yet" }
            previewAvatar.text = name.firstOrNull()?.uppercase() ?: "?"
            previewAvatar.backgroundTintList = ColorStateList.valueOf(selectedColor)
        }

        val swatches = mutableListOf<View>()
        AccountStore.PALETTE.forEach { color ->
            val swatch = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                    marginEnd = dp(12)
                }
                tag = color
                setOnClickListener {
                    selectedColor = color
                    updateSwatches(swatches, selectedColor)
                    updatePreview()
                }
            }
            swatches += swatch
            colorRow.addView(swatch)
        }
        updateSwatches(swatches, selectedColor)

        if (existing != null) {
            nameInput.setText(existing.name)
            nameInput.setSelection(existing.name.length)
            emailInput.setText(existing.email)
        }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = updatePreview()
            override fun afterTextChanged(s: Editable?) {}
        }
        nameInput.addTextChangedListener(watcher)
        emailInput.addTextChangedListener(watcher)
        updatePreview()

        val dialog = BottomSheetDialog(this)
        dialog.setContentView(view)
        view.findViewById<View>(R.id.cancelButton).setOnClickListener { dialog.dismiss() }
        view.findViewById<View>(R.id.saveButton).setOnClickListener {
            val name = nameInput.text.toString().trim()
            if (name.isEmpty()) {
                Toast.makeText(this, "Account name is required", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val email = emailInput.text.toString().trim()
            if (existing == null) {
                accounts.add(
                    Account(
                        id = AccountStore.newId(),
                        name = name,
                        email = email,
                        color = selectedColor,
                        slot = slot,
                    ),
                )
                AccountStore.saveAll(this, accounts)
                refresh()
                Toast.makeText(
                    this,
                    "Account added. Tap it to open Muse.",
                    Toast.LENGTH_LONG,
                ).show()
            } else {
                val index = accounts.indexOfFirst { it.id == existing.id }
                if (index >= 0) {
                    accounts[index] = existing.copy(
                        name = name,
                        email = email,
                        color = selectedColor,
                    )
                    AccountStore.saveAll(this, accounts)
                    refresh()
                }
            }
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun updateSwatches(swatches: List<View>, selectedColor: Int) {
        val ring = ContextCompat.getColor(this, R.color.ink)
        val surface = ContextCompat.getColor(this, R.color.surface)
        for (swatch in swatches) {
            val color = swatch.tag as Int
            swatch.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                if (color == selectedColor) {
                    // Double ring: surface gap, then ink outline.
                    setStroke(dp(3), ring)
                } else {
                    setStroke(dp(1), surface)
                }
            }
        }
    }

    private fun showDeleteDialog(account: Account) {
        AlertDialog.Builder(this)
            .setTitle("Delete account?")
            .setMessage(
                "Account \"${account.name}\" will be removed from the app. " +
                    "This account's sign-in session will be deleted, and its slot can be used by another account.",
            )
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete") { _, _ -> deleteWithUndo(account) }
            .show()
    }

    /**
     * Remove the account immediately but keep its WebView session data
     * until the undo window closes, so "Undo" fully restores it.
     */
    private fun deleteWithUndo(account: Account) {
        val index = accounts.indexOfFirst { it.id == account.id }
        if (index < 0) return
        accounts.removeAt(index)
        AccountStore.saveAll(this, accounts)
        refresh()

        var undone = false
        val cleanup = Runnable {
            if (!undone) {
                cleanupWebViewData(account.slot)
                AccountStore.clearOpenedStamp(this, account.slot)
            }
        }
        val handler = Handler(Looper.getMainLooper())
        handler.postDelayed(cleanup, UNDO_WINDOW_MS)

        val snackbar = Snackbar.make(
            root, "Account \"${account.name}\" deleted", Snackbar.LENGTH_LONG,
        ).setAction("Undo") {
            undone = true
            handler.removeCallbacks(cleanup)
            accounts.add(index.coerceAtMost(accounts.size), account)
            AccountStore.saveAll(this, accounts)
            refresh()
        }
        // Keep programmatic text on the mockup typeface (Libre Franklin;
        // action bold like the mockup toast button) instead of the
        // Material default sans.
        ResourcesCompat.getFont(this, R.font.libre_franklin)?.let { tf ->
            snackbar.view.findViewById<TextView>(
                com.google.android.material.R.id.snackbar_text,
            )?.typeface = tf
            snackbar.view.findViewById<TextView>(
                com.google.android.material.R.id.snackbar_action,
            )?.typeface = Typeface.create(tf, 700, false)
        }
        snackbar.show()
    }

    /**
     * Best-effort removal of the deleted account's WebView storage.
     * The suffixed directory name is app_webview_<suffix>; try both
     * spellings because the exact suffix join is an implementation detail.
     */
    private fun cleanupWebViewData(slot: Int) {
        try {
            val dataDir = applicationInfo.dataDir
            for (name in listOf("app_webview_acc$slot", "app_webviewacc$slot")) {
                File(dataDir, name).takeIf { it.exists() }?.deleteRecursively()
            }
        } catch (_: Exception) {
        }
    }

    private fun relativeTime(timeMs: Long): String {
        val diff = System.currentTimeMillis() - timeMs
        val minutes = diff / 60_000
        val hours = diff / 3_600_000
        val days = diff / 86_400_000
        return when {
            diff < 60_000 -> "just now"
            minutes < 60 -> "$minutes min ago"
            hours < 24 && isToday(timeMs) -> "$hours h ago"
            isYesterday(timeMs) ->
                "yesterday " + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timeMs))
            days < 7 -> "$days d ago"
            else -> SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(timeMs))
        }
    }

    private fun isToday(timeMs: Long): Boolean {
        val a = Calendar.getInstance().apply { timeInMillis = timeMs }
        val b = Calendar.getInstance()
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    private fun isYesterday(timeMs: Long): Boolean {
        val a = Calendar.getInstance().apply { timeInMillis = timeMs }
        val b = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val UNDO_WINDOW_MS = 6_000L
    }
}
