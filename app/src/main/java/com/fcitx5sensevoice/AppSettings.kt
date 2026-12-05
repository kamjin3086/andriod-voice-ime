package com.fcitx5sensevoice

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.LocaleManagerCompat
import androidx.core.os.LocaleListCompat
import java.util.Locale

internal enum class UiLanguage(val code: String) {
    SYSTEM("system"),
    CHINESE("zh"),
    ENGLISH("en"),
    JAPANESE("ja"),
    KOREAN("ko");

    fun localeOrNull(): Locale? = when (this) {
        SYSTEM -> null
        CHINESE -> Locale.SIMPLIFIED_CHINESE
        ENGLISH -> Locale.ENGLISH
        JAPANESE -> Locale.JAPANESE
        KOREAN -> Locale.KOREAN
    }

    companion object {
        fun fromCode(code: String?): UiLanguage = entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

// Per-app language is owned by AppCompat: framework LocaleManager on API 33+, its own storage below.
internal fun UiLanguage.toLocaleList(): LocaleListCompat =
    localeOrNull()?.let { LocaleListCompat.create(it) } ?: LocaleListCompat.getEmptyLocaleList()

internal fun currentUiLanguage(context: Context): UiLanguage {
    val locale = LocaleManagerCompat.getApplicationLocales(context).get(0) ?: return UiLanguage.SYSTEM
    return UiLanguage.entries.firstOrNull { it.localeOrNull()?.language == locale.language } ?: UiLanguage.SYSTEM
}

internal enum class UiTheme(val code: String, val appCompatMode: Int, val nightMode: Int?) {
    SYSTEM("system", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, null),
    LIGHT("light", AppCompatDelegate.MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_NO),
    DARK("dark", AppCompatDelegate.MODE_NIGHT_YES, Configuration.UI_MODE_NIGHT_YES);

    companion object {
        fun fromCode(code: String?): UiTheme = entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

// AppCompat handles forced night mode for activities; the IME has no delegate, so it overrides the config itself.
internal fun wrapUiTheme(context: Context): Context {
    val nightMode = AppSettings(context).loadUiTheme().nightMode ?: return context
    val config = Configuration(context.resources.configuration)
    config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
    return context.createConfigurationContext(config)
}

internal enum class RecognitionLanguage(val code: String) {
    AUTO("auto"),
    MANDARIN("zh"),
    CANTONESE("yue"),
    ENGLISH("en"),
    JAPANESE("ja"),
    KOREAN("ko");

    companion object {
        fun fromCode(code: String?): RecognitionLanguage = entries.firstOrNull { it.code == code } ?: AUTO
    }
}

internal data class AsrSettings(
    val language: RecognitionLanguage = RecognitionLanguage.AUTO,
    val useInverseTextNormalization: Boolean = true,
    val vadThreshold: Float = DEFAULT_VAD_THRESHOLD,
    val vadMinSilenceSeconds: Float = DEFAULT_VAD_MIN_SILENCE_SECONDS,
) {
    companion object {
        const val DEFAULT_VAD_THRESHOLD = 0.25f
        const val DEFAULT_VAD_MIN_SILENCE_SECONDS = 0.7f
        val DEFAULT = AsrSettings()

        fun fromStoredValues(
            languageCode: String?,
            useInverseTextNormalization: Boolean,
            vadThreshold: Float,
            vadMinSilenceSeconds: Float,
        ): AsrSettings = AsrSettings(
            language = RecognitionLanguage.fromCode(languageCode),
            useInverseTextNormalization = useInverseTextNormalization,
            vadThreshold = vadThreshold.takeIf { it in 0.05f..0.95f } ?: DEFAULT_VAD_THRESHOLD,
            vadMinSilenceSeconds = vadMinSilenceSeconds.takeIf { it in 0.3f..3f }
                ?: DEFAULT_VAD_MIN_SILENCE_SECONDS,
        )
    }
}

internal class AppSettings(context: Context) {
    private val preferences =
        (context.applicationContext ?: context).getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    fun loadUiTheme(): UiTheme = UiTheme.fromCode(preferences.getString(KEY_UI_THEME, UiTheme.SYSTEM.code))

    fun saveUiTheme(theme: UiTheme) {
        preferences.edit().putString(KEY_UI_THEME, theme.code).commit()
    }

    fun loadModelResidency(): ModelResidency =
        ModelResidency.fromCode(preferences.getString(KEY_MODEL_RESIDENCY, ModelResidency.DEFAULT.code))

    fun saveModelResidency(residency: ModelResidency) {
        preferences.edit().putString(KEY_MODEL_RESIDENCY, residency.code).apply()
    }

    fun loadStreamingAsr(): StreamingAsrSettings = StreamingAsrSettings.fromStored(
        preferences.getString(KEY_HOTWORDS, ""),
        preferences.getFloat(KEY_STREAMING_SILENCE, StreamingAsrSettings.DEFAULT_SILENCE_SECONDS),
    )

    fun saveStreamingAsr(settings: StreamingAsrSettings) {
        preferences.edit()
            .putString(KEY_HOTWORDS, settings.hotwords.joinToString("\n"))
            .putFloat(KEY_STREAMING_SILENCE, settings.silenceSeconds)
            .apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "voice_settings"
        const val KEY_UI_THEME = "ui_theme"
        const val KEY_MODEL_RESIDENCY = "model_residency"
        const val KEY_HOTWORDS = "xasr_hotwords"
        const val KEY_STREAMING_SILENCE = "xasr_endpoint_silence"
    }
}
