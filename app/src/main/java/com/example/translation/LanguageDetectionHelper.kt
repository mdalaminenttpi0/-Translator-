package com.example.translation

import com.example.bijoy.BijoyConverter
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentificationOptions
import com.google.mlkit.nl.translate.TranslateLanguage
import kotlinx.coroutines.tasks.await

/**
 * High-accuracy hybrid language detector combining:
 * 1. Deterministic Unicode script & Bijoy ANSI detection (never fails on short words/lines).
 * 2. ML Kit LanguageIdentification with lowered confidence threshold (0.34f).
 * 3. Top-candidate fallback via identifyPossibleLanguages() before falling back to English/default.
 */
object LanguageDetectionHelper {

    private val identifier by lazy {
        LanguageIdentification.getClient(
            LanguageIdentificationOptions.Builder()
                .setConfidenceThreshold(0.34f)
                .build()
        )
    }

    fun detectScriptLanguage(
        text: String,
        autoDecodeBijoy: Boolean
    ): String? {
        if (text.isBlank()) return null
        if (BijoyConverter.containsBengaliUnicode(text) ||
            (autoDecodeBijoy && BijoyConverter.isLikelyBijoyAnsi(text))
        ) {
            return TranslateLanguage.BENGALI
        }

        var bengaliCount = 0
        var devanagariCount = 0
        var arabicCount = 0
        var urduSpecificCount = 0
        var japaneseKanaCount = 0
        var koreanCount = 0
        var cjkCount = 0

        text.forEach { ch ->
            when (ch.code) {
                in 0x0980..0x09FF -> bengaliCount++
                in 0x0900..0x097F -> devanagariCount++
                in 0x0600..0x06FF, in 0x0750..0x077F -> {
                    arabicCount++
                    if (ch.code in intArrayOf(0x0679, 0x067E, 0x0688, 0x0691, 0x06BA, 0x06BE, 0x06C1, 0x06D2)) {
                        urduSpecificCount++
                    }
                }
                in 0x3040..0x30FF -> japaneseKanaCount++
                in 0xAC00..0xD7AF, in 0x1100..0x11FF -> koreanCount++
                in 0x4E00..0x9FFF -> cjkCount++
            }
        }

        return when {
            bengaliCount > 0 -> TranslateLanguage.BENGALI
            devanagariCount > 0 -> TranslateLanguage.HINDI
            arabicCount > 0 -> if (urduSpecificCount > 0) TranslateLanguage.URDU else TranslateLanguage.ARABIC
            japaneseKanaCount > 0 -> TranslateLanguage.JAPANESE
            koreanCount > 0 -> TranslateLanguage.KOREAN
            cjkCount > 0 -> TranslateLanguage.CHINESE
            else -> null
        }
    }

    suspend fun detectLanguage(
        text: String,
        autoDecodeBijoy: Boolean,
        fallback: String
    ): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return fallback

        val normalized = if (autoDecodeBijoy && BijoyConverter.isLikelyBijoyAnsi(trimmed)) {
            BijoyConverter.bijoyToUnicode(trimmed)
        } else {
            trimmed
        }

        detectScriptLanguage(normalized, autoDecodeBijoy = false)?.let { return it }

        val hasAsciiLatin = normalized.any { it in 'A'..'Z' || it in 'a'..'z' }
        val lowerWords = normalized.lowercase().split(Regex("\\s+"))
            .map { it.trim(',', '.', '!', '?', ':', ';', '"', '\'', '(', ')') }
            .filter { it.isNotEmpty() }

        val quickEnglishWords = setOf(
            "the", "and", "for", "with", "this", "that", "from", "are", "was", "you",
            "not", "have", "can", "will", "ok", "cancel", "save", "next", "back",
            "open", "close", "copy", "scan", "lens", "settings", "home", "search",
            "hello", "hi", "yes", "no", "error", "loading", "share", "edit", "delete"
        )
        if (hasAsciiLatin && (normalized.length <= 3 || lowerWords.any { it in quickEnglishWords })) {
            return if (fallback in setOf(
                    TranslateLanguage.SPANISH,
                    TranslateLanguage.FRENCH,
                    TranslateLanguage.GERMAN,
                    TranslateLanguage.TURKISH
                ) && lowerWords.none { it in quickEnglishWords }
            ) {
                fallback
            } else {
                TranslateLanguage.ENGLISH
            }
        }

        // Single native call returning ranked possible languages with lowered threshold
        val detected = runCatching {
            val candidates = identifier.identifyPossibleLanguages(normalized).await()
            val supportedSet = LanguageCatalog.languages.map { it.code }.toSet()
            val mappedCandidates = candidates
                .filter { it.languageTag != "und" && it.confidence >= 0.22f }
                .mapNotNull { cand ->
                    TranslateLanguage.fromLanguageTag(cand.languageTag)?.let { code -> code to cand.confidence }
                }
            mappedCandidates.firstOrNull { it.first in supportedSet && it.second >= 0.30f }?.first
                ?: mappedCandidates.firstOrNull { it.first in supportedSet }?.first
                ?: mappedCandidates.firstOrNull()?.first
        }.getOrNull()

        if (detected != null) {
            return detected
        }

        return if (hasAsciiLatin) {
            val latinFallbacks = setOf(
                TranslateLanguage.ENGLISH,
                TranslateLanguage.SPANISH,
                TranslateLanguage.FRENCH,
                TranslateLanguage.GERMAN,
                TranslateLanguage.TURKISH
            )
            if (fallback in latinFallbacks) fallback else TranslateLanguage.ENGLISH
        } else {
            fallback
        }
    }
}
