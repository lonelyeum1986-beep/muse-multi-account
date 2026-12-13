package com.musemultiaccount.app

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * One Muse account. [slot] (1..10) is the WebView process the account lives
 * in (:acc1..:acc10). Slots are handed out when an account is added and
 * freed when it is deleted.
 */
data class Account(
    val id: String,
    val name: String,
    val email: String,
    val color: Int, // ARGB
    val slot: Int,
    val lastOpenedAt: Long = 0L,
) {
    /**
     * Color actually shown in the UI. Accounts created before the Grafit
     * redesign may carry a legacy bright color; those are mapped onto the
     * Grafit account shades by slot so the whole UI stays monochrome.
     */
    fun displayColor(): Int =
        if (AccountStore.PALETTE.contains(color)) color
        else AccountStore.PALETTE[(slot - 1).coerceAtLeast(0) % AccountStore.PALETTE.size]

    fun initial(): String =
        name.trim().firstOrNull()?.uppercase() ?: "?"
}

object AccountStore {
    private const val PREFS = "muse_multi_account"
    private const val KEY = "accounts_json"
    const val MAX_ACCOUNTS = 10

    /** Grafit account shades from the approved UI preview. */
    val PALETTE = intArrayOf(
        0xFF1C1917.toInt(),
        0xFF57534E.toInt(),
        0xFF78716C.toInt(),
        0xFF334155.toInt(),
        0xFF44403C.toInt(),
        0xFF1E293B.toInt(),
        0xFF6D655E.toInt(),
    )

    fun prefs(ctx: Context): SharedPreferences =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadAll(ctx: Context): MutableList<Account> =
        fromJson(prefs(ctx).getString(KEY, null))

    fun saveAll(ctx: Context, list: List<Account>) {
        prefs(ctx).edit().putString(KEY, toJson(list)).apply()
    }

    fun nextFreeSlot(list: List<Account>): Int? =
        (1..MAX_ACCOUNTS).firstOrNull { slot -> list.none { it.slot == slot } }

    /**
     * "Last opened" is also stamped into a per-slot file. The WebView
     * activities run in their own processes where writing the shared
     * SharedPreferences registry would be unsafe, but each slot writing
     * only its own timestamp file is safe. The home screen merges both.
     */
    fun markOpened(ctx: Context, slot: Int) {
        try {
            File(ctx.filesDir, "last_opened_acc$slot.txt")
                .writeText(System.currentTimeMillis().toString())
        } catch (_: Exception) {
        }
    }

    fun lastOpenedFor(ctx: Context, account: Account): Long {
        val fromFile = try {
            File(ctx.filesDir, "last_opened_acc${account.slot}.txt")
                .takeIf { it.exists() }?.readText()?.trim()?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        }
        return maxOf(account.lastOpenedAt, fromFile)
    }

    fun clearOpenedStamp(ctx: Context, slot: Int) {
        try {
            File(ctx.filesDir, "last_opened_acc$slot.txt").delete()
        } catch (_: Exception) {
        }
    }

    fun toJson(list: List<Account>): String {
        val arr = JSONArray()
        for (a in list) {
            arr.put(
                JSONObject().apply {
                    put("id", a.id)
                    put("name", a.name)
                    put("email", a.email)
                    put("color", a.color)
                    put("slot", a.slot)
                    put("lastOpenedAt", a.lastOpenedAt)
                },
            )
        }
        return arr.toString()
    }

    fun fromJson(raw: String?): MutableList<Account> {
        val out = mutableListOf<Account>()
        if (raw.isNullOrBlank()) return out
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out += Account(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    email = o.optString("email", ""),
                    color = o.getInt("color"),
                    slot = o.getInt("slot"),
                    lastOpenedAt = o.optLong("lastOpenedAt", 0L),
                )
            }
        } catch (_: Exception) {
            // Corrupt registry: start empty rather than crash.
        }
        return out
    }

    fun newId(): String = UUID.randomUUID().toString()
}

/**
 * Light/Dark toggle, persisted. Default follows the system; tapping the
 * toggle stores an explicit light or dark choice.
 */
object ThemeStore {
    private const val KEY = "theme_mode"
    private const val MODE_SYSTEM = 0
    private const val MODE_LIGHT = 1
    private const val MODE_DARK = 2

    fun apply(ctx: Context) {
        try {
            applyInternal(ctx)
        } catch (_: Exception) {
            // Theme must never crash startup; fall back to system mode.
        }
    }

    private fun applyInternal(ctx: Context) {
        val mode = AccountStore.prefs(ctx).getInt(KEY, MODE_SYSTEM)
        AppCompatDelegate.setDefaultNightMode(
            when (mode) {
                MODE_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                MODE_DARK -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            },
        )
    }

    fun isNight(ctx: Context): Boolean =
        (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /** Switch to the opposite of what is currently shown, and persist it. */
    fun toggle(ctx: Context) {
        val next = if (isNight(ctx)) MODE_LIGHT else MODE_DARK
        AccountStore.prefs(ctx).edit().putInt(KEY, next).apply()
        apply(ctx)
    }
}
