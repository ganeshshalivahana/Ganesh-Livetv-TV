package com.ganesh.livetv

import android.content.Context
import android.content.SharedPreferences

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

    companion object {
        private const val KEY_FAVORITES = "favorites"
        private const val KEY_RECENTS = "recents"
        private const val MAX_RECENTS = 24
    }
}
