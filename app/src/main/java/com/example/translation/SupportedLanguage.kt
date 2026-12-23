package com.example.translation

import com.google.mlkit.nl.translate.TranslateLanguage

/**
 * Supported offline translation languages with ML Kit codes, speech recognition tags,
 * native display names, and Bijoy capability flag.
 */
data class SupportedLanguage(
    val code: String,
    val name: String,
    val nativeName: String,
    val speechLocale: String,
    val supportsBijoy: Boolean = false
)

object LanguageCatalog {
    val languages: List<SupportedLanguage> = listOf(
        SupportedLanguage(
            code = TranslateLanguage.BENGALI,
            name = "Bengali",
            nativeName = "বাংলা (Bijoy/Unicode)",
            speechLocale = "bn-BD",
            supportsBijoy = true
        ),
        SupportedLanguage(
            code = TranslateLanguage.ENGLISH,
            name = "English",
            nativeName = "English",
            speechLocale = "en-US"
        ),
        SupportedLanguage(
            code = TranslateLanguage.HINDI,
            name = "Hindi",
            nativeName = "हिन्दी",
            speechLocale = "hi-IN"
        ),
        SupportedLanguage(
            code = TranslateLanguage.ARABIC,
            name = "Arabic",
            nativeName = "العربية",
            speechLocale = "ar-SA"
        ),
        SupportedLanguage(
            code = TranslateLanguage.URDU,
            name = "Urdu",
            nativeName = "اردو",
            speechLocale = "ur-PK"
        ),
        SupportedLanguage(
            code = TranslateLanguage.SPANISH,
            name = "Spanish",
            nativeName = "Español",
            speechLocale = "es-ES"
        ),
        SupportedLanguage(
            code = TranslateLanguage.FRENCH,
            name = "French",
            nativeName = "Français",
            speechLocale = "fr-FR"
        ),
        SupportedLanguage(
            code = TranslateLanguage.GERMAN,
            name = "German",
            nativeName = "Deutsch",
            speechLocale = "de-DE"
        ),
        SupportedLanguage(
            code = TranslateLanguage.JAPANESE,
            name = "Japanese",
            nativeName = "日本語",
            speechLocale = "ja-JP"
        ),
        SupportedLanguage(
            code = TranslateLanguage.KOREAN,
            name = "Korean",
            nativeName = "한국어",
            speechLocale = "ko-KR"
        ),
        SupportedLanguage(
            code = TranslateLanguage.CHINESE,
            name = "Chinese",
            nativeName = "中文",
            speechLocale = "zh-CN"
        ),
        SupportedLanguage(
            code = TranslateLanguage.TURKISH,
            name = "Turkish",
            nativeName = "Türkçe",
            speechLocale = "tr-TR"
        )
    )

    fun byCode(code: String): SupportedLanguage {
        return languages.firstOrNull { it.code == code } ?: languages.first()
    }
}
