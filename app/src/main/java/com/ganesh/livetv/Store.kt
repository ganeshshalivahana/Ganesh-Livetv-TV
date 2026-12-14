package com.ganesh.livetv

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri

/** Favorites + recents, keyed by [Channel.id]. Tiny SharedPreferences store. */
class Store(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("ganesh_livetv", Context.MODE_PRIVATE)

    fun favorites(): Set<String> = prefs.getStringSet(KEY_FAVORITES, emptySet()).orEmpty().toSet()

    fun setFavorite(id: String, favorite: Boolean): Set<String> {
        val next = favorites().toMutableSet()
        if (favorite) next += id else next -= id
        prefs.edit().putStringSet(KEY_FAVORITES, next).apply()
        return next
    }

    /** Most-recent-first channel ids, capped at [MAX_RECENTS]. */
    fun recents(): List<String> =
        prefs.getString(KEY_RECENTS, "").orEmpty().split('|').filter { it.isNotBlank() }

    fun pushRecent(id: String): List<String> {
        val next = (listOf(id) + recents().filter { it != id }).take(MAX_RECENTS)
        prefs.edit().putString(KEY_RECENTS, next.joinToString("|")).apply()
        return next
    }

    // ---- stream health (auto-fallback feedback) ---------------------------
    fun healthyIds(): Set<String> = prefs.getStringSet(KEY_HEALTHY, emptySet()).orEmpty().toSet()
    fun brokenIds(): Set<String> = prefs.getStringSet(KEY_BROKEN, emptySet()).orEmpty().toSet()

    fun markHealthy(id: String) {
        val healthy = healthyIds() + id
        val broken = brokenIds() - id
        prefs.edit().putStringSet(KEY_HEALTHY, healthy).putStringSet(KEY_BROKEN, broken).apply()
    }

    fun markBroken(id: String) {
        val broken = brokenIds() + id
        val healthy = healthyIds() - id
        prefs.edit().putStringSet(KEY_BROKEN, broken).putStringSet(KEY_HEALTHY, healthy).apply()
    }

    // ---- theme accent ------------------------------------------------------
    fun accentName(): String = prefs.getString(KEY_ACCENT, "Gold") ?: "Gold"

    fun setAccentName(name: String) {
        prefs.edit().putString(KEY_ACCENT, name).apply()
    }

    // ---- EPG reminders: "channelId|startMs|Uri.encode(title)" -------------
    fun reminders(): Set<String> = prefs.getStringSet(KEY_REMINDERS, emptySet()).orEmpty().toSet()

    fun setReminder(key: String, enabled: Boolean) {
        val next = reminders().toMutableSet()
        if (enabled) next += key else next -= key
        prefs.edit().putStringSet(KEY_REMINDERS, next).apply()
    }

    fun clearReminders() {
        prefs.edit().remove(KEY_REMINDERS).apply()
    }

    fun reminderKey(channelId: String, startMs: Long, title: String): String =
        "$channelId|$startMs|${Uri.encode(title)}"

    /** Favorite channel names for the home-screen widget. */
    fun setWidgetNames(names: List<String>) {
        prefs.edit().putString(KEY_WIDGET_NAMES, names.joinToString("\n")).apply()
    }

    fun widgetNames(): String = prefs.getString(KEY_WIDGET_NAMES, "").orEmpty()

    /** HD-enhance (Lanczos upscale + contrast) preference. Default ON; the
     *  player auto-disables it for a channel if processing ever fails. */
    fun enhanceEnabled(): Boolean = prefs.getBoolean(KEY_ENHANCE, true)

    fun setEnhanceEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY_ENHANCE, value).apply()
    }

    companion object {
        private const val KEY_FAVORITES = "favorites"
        private const val KEY_RECENTS = "recents"
        private const val KEY_ENHANCE = "enhance"
        private const val KEY_HEALTHY = "healthy_ids"
        private const val KEY_BROKEN = "broken_ids"
        private const val KEY_ACCENT = "accent_name"
        private const val KEY_REMINDERS = "reminders"
        private const val KEY_WIDGET_NAMES = "widget_names"
        private const val MAX_RECENTS = 24
    }
}
