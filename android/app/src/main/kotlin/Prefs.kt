package com.bible.app

import android.content.Context
import kotlinx.serialization.Serializable

@Serializable
data class Settings(
    /** system | light | dark | sepia */
    val theme: String = "system",
    val dynamicColor: Boolean = false,
    val fontScale: Float = 1f,
    val lineSpacing: Float = 1.6f,
    val showOriginal: Boolean = true,
    val showFootnotes: Boolean = true,
    val showVerseNumbers: Boolean = true,
    /** system | es | en | ko */
    val uiLanguage: String = "system",
    val currentTranslation: Int = -1,
    val dailyGoal: Int = 3,
    val autoMarkRead: Boolean = true,
    val keepScreenOn: Boolean = false,
    val planId: String? = null,
    val planStartDay: Long = 0,
    val pausedAutomaticEditions: Set<Int> = emptySet(),
)

/** Ajustes en SharedPreferences privadas, guardados como un solo JSON. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("bible_settings", Context.MODE_PRIVATE)

    fun load(): Settings {
        val stored = sp.getString(KEY, null)
            ?.let { runCatching { AppJson.decodeFromString(Settings.serializer(), it) }.getOrNull() }
            ?: Settings()
        // Earlier welcome screens pinned the detected language as a fixed choice.
        // Apply the new automatic default once; later manual choices remain intact.
        if (!sp.getBoolean("device_language_v1", false)) {
            val automatic = stored.copy(uiLanguage = "system")
            sp.edit().putBoolean("device_language_v1", true)
                .putString(KEY, AppJson.encodeToString(Settings.serializer(), automatic)).apply()
            return automatic
        }
        return stored
    }

    fun save(settings: Settings) {
        sp.edit().putString(KEY, AppJson.encodeToString(Settings.serializer(), settings)).apply()
    }

    var cachedCatalog: String?
        get() = sp.getString("production_catalog", null)
        set(value) { sp.edit().putString("production_catalog", value).apply() }

    private companion object { const val KEY = "settings_v2" }
}
