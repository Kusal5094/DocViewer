package com.example.docviewer.data

import android.content.Context
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppLanguage(val shortLabel: String, val displayName: String) {
    ENGLISH("EN", "English"),
    SINHALA("සිං", "සිංහල"),
    TAMIL("த", "தமிழ்"),
}

enum class ReadingTheme(
    val label: String,
    val background: Color,
    val surface: Color,
    val text: Color,
    val secondaryText: Color,
    val border: Color,
    val headerBg: Color,
    val altRowBg: Color,
    val accent: Color,
    val onAccent: Color,
    val invertPdf: Boolean,
) {
    LIGHT(
        label = "Light",
        background = Color(0xFFF3F4F6),
        surface = Color(0xFFFFFFFF),
        text = Color(0xFF1A1C1E),
        secondaryText = Color(0xFF5F6368),
        border = Color(0xFFDADCE0),
        headerBg = Color(0xFFE8F0FE),
        altRowBg = Color(0xFFF8F9FA),
        accent = Color(0xFF005B7F),
        onAccent = Color(0xFFFFFFFF),
        invertPdf = false,
    ),
    SEPIA(
        label = "Sepia",
        background = Color(0xFFEDE2CC),
        surface = Color(0xFFFAF3E0),
        text = Color(0xFF2C2218),
        secondaryText = Color(0xFF6B5B47),
        border = Color(0xFFD5C4A1),
        headerBg = Color(0xFFE7D8B9),
        altRowBg = Color(0xFFF3E9D2),
        accent = Color(0xFF005B7F),
        onAccent = Color(0xFFFFFFFF),
        invertPdf = false,
    ),
    DARK(
        label = "Dark",
        background = Color(0xFF121212),
        surface = Color(0xFF1E1E1E),
        text = Color(0xFFE8EAED),
        secondaryText = Color(0xFF9AA0A6),
        border = Color(0xFF3C4043),
        headerBg = Color(0xFF283548),
        altRowBg = Color(0xFF252628),
        accent = Color(0xFF87CFF9),
        onAccent = Color(0xFF00344B),
        invertPdf = true,
    ),
    HIGH_CONTRAST(
        label = "High Contrast",
        background = Color(0xFF000000),
        surface = Color(0xFF000000),
        text = Color(0xFFFFFFFF),
        secondaryText = Color(0xFFFFEA00),
        border = Color(0xFFFFFFFF),
        headerBg = Color(0xFF1A1A1A),
        altRowBg = Color(0xFF0F0F0F),
        accent = Color(0xFF00E5FF),
        onAccent = Color(0xFF000000),
        invertPdf = true,
    ),
}

data class ReadingSettings(
    val theme: ReadingTheme = ReadingTheme.LIGHT,
    val defaultTextScale: Float = 1.0f,
    val relaxedLineSpacing: Boolean = false,
    val keepScreenOn: Boolean = true,
    val language: AppLanguage = AppLanguage.ENGLISH,
)

class ReadingPreferencesRepository(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<ReadingSettings> = _settings.asStateFlow()

    fun updateTheme(theme: ReadingTheme) {
        update(_settings.value.copy(theme = theme))
    }

    fun updateDefaultTextScale(scale: Float) {
        update(_settings.value.copy(defaultTextScale = scale.coerceIn(0.75f, 2.5f)))
    }

    fun updateRelaxedLineSpacing(relaxed: Boolean) {
        update(_settings.value.copy(relaxedLineSpacing = relaxed))
    }

    fun updateKeepScreenOn(keepOn: Boolean) {
        update(_settings.value.copy(keepScreenOn = keepOn))
    }

    fun updateLanguage(language: AppLanguage) {
        update(_settings.value.copy(language = language))
    }

    private fun update(newSettings: ReadingSettings) {
        _settings.value = newSettings
        prefs.edit()
            .putString(KEY_THEME, newSettings.theme.name)
            .putFloat(KEY_TEXT_SCALE, newSettings.defaultTextScale)
            .putBoolean(KEY_RELAXED_SPACING, newSettings.relaxedLineSpacing)
            .putBoolean(KEY_KEEP_SCREEN_ON, newSettings.keepScreenOn)
            .putString(KEY_LANGUAGE, newSettings.language.name)
            .apply()
    }

    private fun load(): ReadingSettings {
        val themeName = prefs.getString(KEY_THEME, ReadingTheme.LIGHT.name)
        val theme = runCatching { ReadingTheme.valueOf(themeName ?: "") }.getOrDefault(ReadingTheme.LIGHT)
        val scale = prefs.getFloat(KEY_TEXT_SCALE, 1.0f).coerceIn(0.75f, 2.5f)
        val relaxed = prefs.getBoolean(KEY_RELAXED_SPACING, false)
        val keepOn = prefs.getBoolean(KEY_KEEP_SCREEN_ON, true)
        val langName = prefs.getString(KEY_LANGUAGE, AppLanguage.ENGLISH.name)
        val language = runCatching { AppLanguage.valueOf(langName ?: "") }.getOrDefault(AppLanguage.ENGLISH)
        return ReadingSettings(
            theme = theme,
            defaultTextScale = scale,
            relaxedLineSpacing = relaxed,
            keepScreenOn = keepOn,
            language = language,
        )
    }

    companion object {
        private const val PREFS_NAME = "doc_viewer_reading_prefs"
        private const val KEY_THEME = "theme"
        private const val KEY_TEXT_SCALE = "text_scale"
        private const val KEY_RELAXED_SPACING = "relaxed_spacing"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_LANGUAGE = "app_language"
    }
}
