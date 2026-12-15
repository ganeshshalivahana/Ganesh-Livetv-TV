package com.ganesh.livetv

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri

/** One saved playlist-library entry (URL or a file copied into app storage). */
data class SavedPlaylist(
    val id: String,
    val name: String,
    val kind: String, // "URL" or "FILE"
    val ref: String, // URL string, or file name inside files/playlists/
    val count: Int,
)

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

    // ---- profiles (Main / Kids have separate favourites + recents) ---------
    fun profile(): String = prefs.getString(KEY_PROFILE, "main") ?: "main"

    fun setProfile(profile: String) {
        prefs.edit().putString(KEY_PROFILE, profile).apply()
    }

    private fun favKey(profile: String) = if (profile == "main") KEY_FAVORITES else "favorites_$profile"
    private fun recKey(profile: String) = if (profile == "main") KEY_RECENTS else "recents_$profile"

    fun favoritesFor(profile: String): Set<String> =
        prefs.getStringSet(favKey(profile), emptySet()).orEmpty().toSet()

    fun setFavoriteFor(id: String, favorite: Boolean, profile: String): Set<String> {
        val next = favoritesFor(profile).toMutableSet()
        if (favorite) next += id else next -= id
        prefs.edit().putStringSet(favKey(profile), next).apply()
        return next
    }

    fun recentsFor(profile: String): List<String> =
        prefs.getString(recKey(profile), "").orEmpty().split('|').filter { it.isNotBlank() }

    fun pushRecentFor(id: String, profile: String): List<String> {
        val next = (listOf(id) + recentsFor(profile).filter { it != id }).take(MAX_RECENTS)
        prefs.edit().putString(recKey(profile), next.joinToString("|")).apply()
        return next
    }

    fun replaceFavorites(profile: String, ids: List<String>) {
        prefs.edit().putStringSet(favKey(profile), ids.toSet()).apply()
    }

    // ---- PIN (SHA-256 hex; gates switching out of the Kids profile) -------
    // Legacy builds stored a bare hashCode Int under KEY_PIN; checkPin still
    // accepts it so an existing PIN keeps working after upgrade.
    fun hasPin(): Boolean = prefs.contains(KEY_PIN_STR) || prefs.contains(KEY_PIN)

    fun setPin(pin: String) {
        prefs.edit().putString(KEY_PIN_STR, sha256Hex(pin)).remove(KEY_PIN).apply()
    }

    fun clearPin() {
        prefs.edit().remove(KEY_PIN_STR).remove(KEY_PIN).apply()
    }

    fun checkPin(pin: String): Boolean {
        val stored = prefs.getString(KEY_PIN_STR, null)
        if (stored != null) return stored == sha256Hex(pin)
        return prefs.getInt(KEY_PIN, Int.MIN_VALUE) == pin.hashCode()
    }

    private fun sha256Hex(value: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    // ---- hidden channels (removed from every list) -------------------------
    fun hiddenIds(): Set<String> = prefs.getStringSet(KEY_HIDDEN, emptySet()).orEmpty().toSet()

    fun setHidden(id: String, hidden: Boolean): Set<String> {
        val next = hiddenIds().toMutableSet()
        if (hidden) next += id else next -= id
        prefs.edit().putStringSet(KEY_HIDDEN, next).apply()
        return next
    }

    fun replaceHidden(ids: Collection<String>) {
        prefs.edit().putStringSet(KEY_HIDDEN, ids.toSet()).apply()
    }

    // ---- favourite display order -------------------------------------------
    fun favoriteOrder(): List<String> =
        prefs.getString(KEY_FAV_ORDER, "").orEmpty().split('|').filter { it.isNotBlank() }

    fun saveFavoriteOrder(order: List<String>) {
        prefs.edit().putString(KEY_FAV_ORDER, order.joinToString("|")).apply()
    }

    // ---- resume-last-channel / welcome --------------------------------------
    fun lastChannelId(): String? = prefs.getString(KEY_LAST_CHANNEL, null)?.takeIf { it.isNotBlank() }

    fun setLastChannelId(id: String?) {
        prefs.edit().apply {
            if (id == null) remove(KEY_LAST_CHANNEL) else putString(KEY_LAST_CHANNEL, id)
        }.apply()
    }

    fun resumeEnabled(): Boolean = prefs.getBoolean(KEY_RESUME, true)

    fun setResumeEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY_RESUME, value).apply()
    }

    fun welcomed(): Boolean = prefs.getBoolean(KEY_WELCOMED, false)

    fun setWelcomed(value: Boolean) {
        prefs.edit().putBoolean(KEY_WELCOMED, value).apply()
    }

    // ---- playback preferences ------------------------------------------------
    fun perfMode(): String = prefs.getString(KEY_PERF, "fast") ?: "fast"

    fun setPerfMode(mode: String) {
        prefs.edit().putString(KEY_PERF, mode).apply()
    }

    // Default OFF: leaving the app must silence playback unless the user
    // explicitly enables background audio in Settings.
    fun bgAudioEnabled(): Boolean = prefs.getBoolean(KEY_BG_AUDIO, false)

    fun setBgAudioEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY_BG_AUDIO, value).apply()
    }

    // ---- saved playlist library ----------------------------------------------
    fun savedPlaylists(): List<SavedPlaylist> {
        val raw = prefs.getString(KEY_SAVED_PLAYLISTS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.lines().mapNotNull { line ->
            val p = line.split("|", limit = 5)
            if (p.size < 5) return@mapNotNull null
            SavedPlaylist(
                id = Uri.decode(p[0]), name = Uri.decode(p[1]), kind = p[2],
                ref = Uri.decode(p[3]), count = p[4].toIntOrNull() ?: 0,
            )
        }
    }

    fun savePlaylists(list: List<SavedPlaylist>) {
        val raw = list.joinToString("\n") { sp ->
            listOf(Uri.encode(sp.id), Uri.encode(sp.name), sp.kind, Uri.encode(sp.ref), sp.count.toString())
                .joinToString("|")
        }
        prefs.edit().putString(KEY_SAVED_PLAYLISTS, raw).apply()
    }

    fun addSavedPlaylist(sp: SavedPlaylist): List<SavedPlaylist> {
        val next = savedPlaylists().filter { it.id != sp.id } + sp
        savePlaylists(next)
        return next
    }

    fun removeSavedPlaylist(id: String): List<SavedPlaylist> {
        val next = savedPlaylists().filter { it.id != id }
        savePlaylists(next)
        return next
    }

    fun activeLibraryId(): String? = prefs.getString(KEY_ACTIVE_LIBRARY, null)?.takeIf { it.isNotBlank() }

    fun setActiveLibraryId(id: String?) {
        prefs.edit().apply {
            if (id == null) remove(KEY_ACTIVE_LIBRARY) else putString(KEY_ACTIVE_LIBRARY, id)
        }.apply()
    }

    // ---- watch history ("millis|channelId" lines, newest first) -------------
    fun history(): List<Pair<Long, String>> =
        prefs.getString(KEY_HISTORY, "").orEmpty().lines().mapNotNull { line ->
            val parts = line.split("|", limit = 2)
            val ts = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val id = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ts to id
        }

    fun pushHistory(id: String) {
        val entry = "${System.currentTimeMillis()}|$id"
        val next = (listOf(entry) + prefs.getString(KEY_HISTORY, "").orEmpty().lines().filter { it.isNotBlank() })
            .take(MAX_HISTORY)
        prefs.edit().putString(KEY_HISTORY, next.joinToString("\n")).apply()
    }

    fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    // ---- EPG keyword alerts ---------------------------------------------------
    fun alertKeywords(): List<String> =
        prefs.getStringSet(KEY_ALERT_KEYWORDS, emptySet()).orEmpty().toList().sorted()

    fun addAlertKeyword(keyword: String): List<String> {
        val next = (alertKeywords() + keyword.trim()).filter { it.isNotBlank() }.distinct()
        prefs.edit().putStringSet(KEY_ALERT_KEYWORDS, next.toSet()).apply()
        return next.sorted()
    }

    fun removeAlertKeyword(keyword: String): List<String> {
        val next = alertKeywords() - keyword
        prefs.edit().putStringSet(KEY_ALERT_KEYWORDS, next.toSet()).apply()
        return next
    }

    fun alertedKeys(): Set<String> = prefs.getStringSet(KEY_ALERTED, emptySet()).orEmpty().toSet()

    fun markAlerted(keys: Collection<String>) {
        prefs.edit().putStringSet(KEY_ALERTED, (alertedKeys() + keys).take(MAX_ALERTED).toSet()).apply()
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
        private const val KEY_PROFILE = "profile"
        private const val KEY_PIN = "pin_hash"
        private const val KEY_PIN_STR = "pin_hash_v2"
        private const val KEY_HIDDEN = "hidden_ids"
        private const val KEY_FAV_ORDER = "favorite_order"
        private const val KEY_LAST_CHANNEL = "last_channel"
        private const val KEY_RESUME = "resume_enabled"
        private const val KEY_WELCOMED = "welcomed"
        private const val KEY_PERF = "perf_mode"
        // v2 key: an earlier backup import may have persisted bg_audio=true;
        // the renamed key resets the preference to the new OFF default.
        private const val KEY_BG_AUDIO = "bg_audio_v2"
        private const val KEY_SAVED_PLAYLISTS = "saved_playlists_v2"
        private const val KEY_ACTIVE_LIBRARY = "active_library_id"
        private const val KEY_HISTORY = "watch_history"
        private const val KEY_ALERT_KEYWORDS = "alert_keywords"
        private const val KEY_ALERTED = "alerted_keys"
        private const val MAX_RECENTS = 24
        private const val MAX_HISTORY = 100
        private const val MAX_ALERTED = 500
    }
}
