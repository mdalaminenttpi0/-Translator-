package com.example.bijoy

/**
 * Bidirectional converter between Bijoy (SutonnyMJ) ANSI encoding and Unicode Bengali.
 * Supports automatic Bijoy detection, pre-base vowel reordering (ি, ে, ৈ),
 * post-consonant reph (র্) reordering, phalas (্র, ্য), and standard Bijoy conjuncts.
 */
object BijoyConverter {

    private val unambiguousBijoyMarkers = setOf(
        '†', '‡', 'ˆ', '‰', 'Š', '‹', 'Œ', 'Ž', 'š', '›', 'Ÿ', 'ÿ', 'Ö'
    )

    private val extendedBijoyMarkers = setOf(
        '¡', '¢', '¤', '¦', '¨', 'ª', '¬', '®', '¯', 'µ', '¶', '·', '¸', '¹', 'º',
        'À', 'Á', 'Â', 'Ã', 'Ä', 'Å', 'Æ', 'Ç', 'È', 'É', 'Ê', 'Ë', 'Ì', 'Í', 'Î', 'Ï',
        'Ð', 'Ñ', 'Ò', 'Ó', 'Ô', 'Õ', 'Ø', 'Ù', 'Ú', 'Û', 'Ü', 'Ý', 'Þ', 'ß',
        'à', 'â', 'ã', 'ä', 'å', 'æ', 'ç', 'è', 'ê', 'ë', 'ì', 'î', 'ï', 'ð', 'ñ',
        'ò', 'ô', 'õ', 'ö', 'ø', 'ù', 'û', 'ü', 'ý', 'þ'
    )

    private val commonEnglishStopWords = setOf(
        "the", "and", "for", "with", "this", "that", "from", "are", "was", "you",
        "not", "have", "can", "will", "app", "screen", "translate", "detect", "word", "words"
    )

    private val bijoySignatureRegex = Regex(
        "(Avwg|Avgvi|evsjv|‡Zvg|†Zvg|fv‡jv|cÖ|wkÿ|Kg©|weÁ|wKš‘|Zzwg|Avgiv|†mvbvi|†`k|‡`k|¯’|¯‘|¯\\^|¯‹|¯ú|¯Í|¯§|¯—|š‘|š’|ší)"
    )

    fun containsBengaliUnicode(text: String): Boolean {
        return text.any { it in '\u0980'..'\u09FF' }
    }

    /**
     * Heuristic detector to distinguish Bijoy ANSI strings (like "Avgvi †mvbvi evsjv")
     * from plain English, punctuation (smart quotes/bullets/copyright), or Unicode Bengali.
     */
    fun isLikelyBijoyAnsi(text: String): Boolean {
        if (text.isBlank() || containsBengaliUnicode(text)) return false
        if (text.any { it in unambiguousBijoyMarkers }) return true
        if (bijoySignatureRegex.containsMatchIn(text)) return true

        // Extended markers (like ©, ¯, à..þ) count only when directly inside a Bijoy-like token
        val tokens = text.trim().split(Regex("\\s+"))
        val hasEmbeddedExtendedMarker = tokens.any { token ->
            token.length >= 2 &&
                token.any { it in extendedBijoyMarkers || it == '©' } &&
                token.any { it in 'A'..'Z' || it in 'a'..'z' }
        }
        if (hasEmbeddedExtendedMarker) return true

        val lowerWords = tokens.map { it.lowercase().trim(',', '.', '!', '?', ':', ';') }
        if (lowerWords.count { it in commonEnglishStopWords } >= 1) return false

        // Check for pure-ASCII Bijoy kar/consonant combinations (e.g. "evsjv", "Avwg", "Kiv")
        var bijoyLikeWords = 0
        for (word in tokens) {
            if (word.length >= 3) {
                val hasInternalUpper = word.drop(1).any { it in 'A'..'Z' && it != 'I' }
                val hasBijoyKar = word.any { it in charArrayOf('v', 'w', 'x', 'y', 'z', '`', '_') }
                if (hasInternalUpper && hasBijoyKar) {
                    bijoyLikeWords++
                }
            }
        }
        return bijoyLikeWords > 0 && bijoyLikeWords * 2 >= tokens.size
    }

    // Multi-char sequences ordered longest-first for greedy replacement
    private val bijoyToUniMulti: List<Pair<String, String>> = listOf(
        // Vowels & compound forms
        "Av" to "আ",
        "A" to "অ",
        "B" to "ই",
        "C" to "ঈ",
        "D" to "উ",
        "E" to "ঊ",
        "F" to "ঋ",
        "G" to "এ",
        "H" to "ঐ",
        "I" to "ও",
        "J" to "ঔ",

        // Multi-character SutonnyMJ conjuncts
        "K¬" to "ক্ল",
        "K¡" to "ক্স",
        "K&l" to "ক্ষ",
        "ÿ¥" to "ক্ষ্ম",
        "ÿ" to "ক্ষ",
        "Mø" to "গ্ল",
        "M&a" to "গ্ধ",
        "M&b" to "গ্ন",
        "M&g" to "গ্ম",
        "M&e" to "গ্ব",
        "O&K" to "ঙ্ক",
        "O&M" to "ঙ্গ",
        "P&P" to "চ্চ",
        "P&Q" to "চ্ছ",
        "R&R" to "জ্জ",
        "R&S" to "জ্ঝ",
        "R&e" to "জ্ব",
        "Á" to "জ্ঞ",
        "U&U" to "ট্ট",
        "W&W" to "ড্ড",
        "Y&U" to "ণ্ট",
        "Y&V" to "ণ্ঠ",
        "Y&W" to "ণ্ড",
        "Z&Z" to "ত্ত",
        "Z&_" to "ত্থ",
        "Z&b" to "ত্ন",
        "Z&g" to "ত্ম",
        "Z&e" to "ত্ব",
        "`&`" to "দ্দ",
        "`&a" to "দ্ধ",
        "`&e" to "দ্ব",
        "`&g" to "দ্ম",
        "b&U" to "ন্ট",
        "b&V" to "ন্ঠ",
        "b&W" to "ন্ড",
        "b&Z" to "ন্ত",
        "b&_" to "ন্থ",
        "b&`" to "ন্দ",
        "b&a" to "ন্ধ",
        "b&b" to "ন্ন",
        "b&g" to "ন্ম",
        "b&m" to "ন্স",
        "c&Z" to "প্ত",
        "c&c" to "প্প",
        "c&j" to "প্ল",
        "c&m" to "প্স",
        "e&`" to "ব্দ",
        "e&a" to "ব্ধ",
        "e&e" to "ব্ব",
        "e&j" to "ব্ল",
        "g&b" to "ম্ন",
        "g&c" to "ম্প",
        "g&d" to "ম্ফ",
        "g&e" to "ম্ব",
        "g&f" to "ম্ভ",
        "g&g" to "ম্ম",
        "g&j" to "ম্ল",
        "j&K" to "ল্ক",
        "j&M" to "ল্গ",
        "j&U" to "ল্ট",
        "j&W" to "ল্ড",
        "j&c" to "ল্প",
        "j&g" to "ল্ম",
        "j&j" to "ল্ল",
        "k&P" to "শ্চ",
        "k&Q" to "শ্ছ",
        "k&b" to "শ্ন",
        "k&g" to "শ্ম",
        "k&e" to "শ্ব",
        "k&j" to "শ্ল",
        "l&K" to "ষ্ক",
        "l&U" to "ষ্ট",
        "l&V" to "ষ্ঠ",
        "l&Y" to "ষ্ণ",
        "l&c" to "ষ্প",
        "l&d" to "ষ্ফ",
        "l&g" to "ষ্ম",
        "m&K" to "স্ক",
        "m&L" to "স্খ",
        "m&U" to "স্ট",
        "m&Z" to "স্ত",
        "m&_" to "স্থ",
        "m&b" to "স্ন",
        "m&c" to "স্প",
        "m&d" to "স্ফ",
        "m&e" to "স্ব",
        "m&g" to "স্ম",
        "m&j" to "স্ল",
        "n&Y" to "হ্ণ",
        "n&b" to "হ্ন",
        "n&g" to "হ্ম",
        "n&j" to "হ্ল",

        // Common SutonnyMJ '¯' (sa/ha prefix) ligatures
        "¯’" to "স্থ",
        "¯‘" to "স্থ",
        "¯^" to "স্ব",
        "¯‹" to "স্ক",
        "¯ú" to "স্প",
        "¯Í" to "স্ত",
        "¯§" to "স্ম",
        "¯—" to "স্ত",
        "¯—" to "স্ত",
        "¯œ" to "স্ন",
        "¯’" to "স্থ",
        "¯’" to "স্থ",

        // Common SutonnyMJ 'š' / '›' / 'œ' / 'K…' / 'MÖ' / 'cÖ' ligatures
        "š‘" to "ন্তু",
        "š’" to "ন্থ",
        "ší" to "ন্ত",
        "›`" to "ন্দ",
        "›a" to "ন্ধ",
        "›U" to "ন্ট",
        "›W" to "ন্ড",
        "œ" to "স্ম",
        "³" to "ক্ত",
        "´" to "ক্ম",
        "µ" to "ক্র",
        "¶" to "ক্ষ",
        "·" to "ক্স",
        "¸" to "গু",
        "¹" to "ঙ্গ",
        "º" to "ল্ক",
        "»" to "ল্গ",
        "¼" to "ল্ট",
        "½" to "ল্ড",
        "¾" to "ল্প",
        "¿" to "ল্ম",
        "À" to "ক্ক",
        "Â" to "ক্ট",
        "Ã" to "ক্ত",
        "Ä" to "ক্ন",
        "Å" to "ক্ম",
        "Æ" to "ক্স",
        "Ç" to "গু",
        "È" to "গ্ধ",
        "É" to "গ্ন",
        "Ê" to "গ্ম",
        "Ë" to "গ্ল",
        "Ì" to "ঘ্ন",
        "Í" to "ঙ্ক",
        "Î" to "ঙ্খ",
        "Ï" to "ঙ্গ",
        "Ð" to "ঙ্ঘ",
        "Ñ" to "চ্চ",
        "Ò" to "চ্ছ",
        "Ó" to "চ্ঞ",
        "Ô" to "জ্জ",
        "Õ" to "জ্ঝ",
        "Ö" to "্র",
        "×" to "ঞ্চ",
        "Ø" to "ঞ্ছ",
        "Ù" to "ঞ্জ",
        "Ú" to "ঞ্ঝ",
        "Û" to "ট্ট",
        "Ü" to "ড্ড",
        "Ý" to "ণ্ট",
        "Þ" to "ণ্ঠ",
        "ß" to "ণ্ড",
        "à" to "ত্ত",
        "á" to "ত্থ",
        "â" to "ত্ন",
        "ã" to "ত্ম",
        "ä" to "থ্ব",
        "å" to "দ্দ",
        "æ" to "দ্ধ",
        "ç" to "দ্ব",
        "è" to "দ্ম",
        "é" to "ধ্ব",
        "ê" to "ন্ট",
        "ë" to "ন্ঠ",
        "ì" to "ন্ড",
        "í" to "ন্ত",
        "î" to "ন্থ",
        "ï" to "ন্দ",
        "ð" to "ন্ধ",
        "ñ" to "ন্ন",
        "ò" to "ন্ম",
        "ó" to "ন্স",
        "ô" to "প্ট",
        "õ" to "প্ত",
        "ö" to "প্ন",
        "÷" to "প্প",
        "ø" to "প্স",
        "ù" to "ফ্ল",
        "ú" to "ব্জ",
        "û" to "ব্দ",
        "ü" to "ব্ধ",
        "ý" to "ব্ব",
        "þ" to "ব্ল",
        "‹" to "ভ্র",
        "Œ" to "ম্ন",
        "Ž" to "ম্ম",
        "‘" to "ম্ল",
        "’" to "ল্ল",
        "“" to "শ্চ",
        "”" to "শ্ম",
        "•" to "শ্ব",
        "–" to "শ্ল",
        "—" to "ষ্ক",
        "˜" to "ষ্ট",
        "™" to "ষ্ঠ",
        "›" to "ষ্প",
        "ž" to "স্ক",
        "Ÿ" to "স্ট",
        "¡" to "স্ত",
        "¢" to "স্থ",
        "£" to "স্ন",
        "¤" to "স্প",
        "¥" to "স্ফ",
        "¦" to "স্ব",
        "§" to "স্ম",
        "¯" to "হ্ম",
        "®" to "হৃ",
        "­" to "হ্ল",
        "°" to "্ট",
        "±" to "্ড",
        "²" to "্ন",
        "³" to "্ত",
        "¬" to "্ল",
        "ª" to "্র",
        "¨" to "্য",
        "©" to "র্"
    )

    private val bijoySingleChar: Map<Char, String> = mapOf(
        'K' to "ক", 'L' to "খ", 'M' to "গ", 'N' to "ঘ", 'O' to "ঙ",
        'P' to "চ", 'Q' to "ছ", 'R' to "জ", 'S' to "ঝ", 'T' to "ঞ",
        'U' to "ট", 'V' to "ঠ", 'W' to "ড", 'X' to "ঢ", 'Y' to "ণ",
        'Z' to "ত", '_' to "থ", '`' to "দ", 'a' to "ধ", 'b' to "ন",
        'c' to "প", 'd' to "ফ", 'e' to "ব", 'f' to "ভ", 'g' to "ম",
        'h' to "য", 'i' to "র", 'j' to "ল", 'k' to "শ", 'l' to "ষ",
        'm' to "স", 'n' to "হ", 'o' to "ড়", 'p' to "ঢ়", 'q' to "য়",
        'r' to "ৎ", 's' to "ং", 't' to "ঃ", 'u' to "ঁ",
        'v' to "া", 'w' to "ি", 'x' to "ী", 'y' to "ু", 'z' to "ূ",
        '‚' to "ু", 'ƒ' to "ূ", '„' to "ৃ", '…' to "ৃ",
        '†' to "ে", '‡' to "ে", 'ˆ' to "ৈ", '‰' to "ৈ", 'Š' to "ৗ",
        '&' to "্", '|' to "।",
        '0' to "০", '1' to "১", '2' to "২", '3' to "৩", '4' to "৪",
        '5' to "৫", '6' to "৬", '7' to "৭", '8' to "৮", '9' to "৯"
    )

    private val preBaseKars = setOf('ি', 'ে', 'ৈ')

    private fun isBengaliConsonant(ch: Char): Boolean {
        return ch in '\u0995'..'\u09B9' || ch in '\u09DC'..'\u09DF'
    }

    /**
     * Converts Bijoy (SutonnyMJ) ANSI string into standard Unicode Bengali.
     */
    fun bijoyToUnicode(input: String): String {
        if (input.isEmpty()) return input

        // Pass 1: greedy replacement of multi-char tokens and single chars
        val raw = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            var matched = false
            // Try longest multi-char matches first (max length 3)
            for ((token, replacement) in bijoyToUniMulti) {
                if (input.startsWith(token, startIndex = i)) {
                    raw.append(replacement)
                    i += token.length
                    matched = true
                    break
                }
            }
            if (!matched) {
                val ch = input[i]
                val mapped = bijoySingleChar[ch]
                if (mapped != null) {
                    raw.append(mapped)
                } else {
                    raw.append(ch)
                }
                i++
            }
        }

        // Pass 2: reorder pre-base kars (ি, ে, ৈ), combine ে+া->ো and ে+ৗ->ৌ, and reposition র্ (reph)
        val chars = raw.toString().toMutableList()
        val out = StringBuilder(chars.size)
        var idx = 0
        while (idx < chars.size) {
            val ch = chars[idx]

            // Handle pre-base kar (ি, ে, ৈ) appearing before consonant (or conjunct)
            if (ch in preBaseKars && idx + 1 < chars.size && isBengaliConsonant(chars[idx + 1])) {
                // Consume full consonant cluster: C (্ C)* (্র|্য)?
                var endCluster = idx + 1
                while (endCluster + 2 < chars.size &&
                    chars[endCluster + 1] == '্' &&
                    isBengaliConsonant(chars[endCluster + 2])
                ) {
                    endCluster += 2
                }
                // Check if reph (র্) follows the cluster in Bijoy order (C + র্ -> র্ + C)
                val hasTrailingReph = endCluster + 2 < chars.size &&
                    chars[endCluster + 1] == 'র' && chars[endCluster + 2] == '্'
                if (hasTrailingReph) {
                    out.append("র্")
                }

                // Append the consonant cluster
                for (k in (idx + 1)..endCluster) {
                    out.append(chars[k])
                }

                val afterClusterIdx = if (hasTrailingReph) endCluster + 3 else endCluster + 1

                // Combine ে + া => ো and ে + ৗ => ৌ
                if (ch == 'ে' && afterClusterIdx < chars.size && chars[afterClusterIdx] == 'া') {
                    out.append('ো')
                    idx = afterClusterIdx + 1
                } else if (ch == 'ে' && afterClusterIdx < chars.size && chars[afterClusterIdx] == 'ৗ') {
                    out.append('ৌ')
                    idx = afterClusterIdx + 1
                } else {
                    out.append(ch)
                    idx = afterClusterIdx
                }
                continue
            }

            // Handle trailing reph (C + র্ -> র্ + C) when not preceded by a pre-base kar
            if (isBengaliConsonant(ch)) {
                var endCluster = idx
                while (endCluster + 2 < chars.size &&
                    chars[endCluster + 1] == '্' &&
                    isBengaliConsonant(chars[endCluster + 2])
                ) {
                    endCluster += 2
                }
                if (endCluster + 2 < chars.size &&
                    chars[endCluster + 1] == 'র' &&
                    chars[endCluster + 2] == '্'
                ) {
                    // Check it's actually Bijoy reph (which came from '©')
                    // Wait: in Bijoy, '©' mapped to "র্", and '্র' came from 'ª'/'Ö' which is '্' + 'র'.
                    // So "র্" right after a consonant is always reph!
                    out.append("র্")
                    for (k in idx..endCluster) {
                        out.append(chars[k])
                    }
                    idx = endCluster + 3
                    continue
                }
            }

            out.append(ch)
            idx++
        }

        return out.toString()
    }

    private val uniToBijoyConjuncts: List<Pair<String, String>> = listOf(
        "ক্ষ্ম" to "ÿ¥",
        "ক্ষ" to "ÿ",
        "জ্ঞ" to "Á",
        "ক্ত" to "³",
        "ক্র" to "µ",
        "ক্ক" to "À",
        "ক্ট" to "Â",
        "ক্ল" to "K¬",
        "ক্স" to "Æ",
        "গু" to "¸",
        "গ্ধ" to "È",
        "গ্ন" to "É",
        "গ্ম" to "Ê",
        "গ্ল" to "Ë",
        "ঙ্ক" to "Í",
        "ঙ্গ" to "¹",
        "চ্চ" to "Ñ",
        "চ্ছ" to "Ò",
        "জ্জ" to "Ô",
        "জ্ব" to "Ö",
        "ঞ্চ" to "×",
        "ঞ্জ" to "Ù",
        "ট্ট" to "Û",
        "ড্ড" to "Ü",
        "ণ্ট" to "Ý",
        "ণ্ঠ" to "Þ",
        "ণ্ড" to "ß",
        "ত্ত" to "à",
        "ত্থ" to "á",
        "ত্ন" to "â",
        "ত্ম" to "ã",
        "দ্দ" to "å",
        "দ্ধ" to "æ",
        "দ্ব" to "ç",
        "দ্ম" to "è",
        "ন্ট" to "ê",
        "ন্ড" to "ì",
        "ন্তু" to "š‘",
        "ন্ত" to "í",
        "ন্থ" to "î",
        "ন্দ" to "ï",
        "ন্ধ" to "ð",
        "ন্ন" to "ñ",
        "ন্ম" to "ò",
        "প্ট" to "ô",
        "প্ত" to "õ",
        "প্প" to "÷",
        "ব্দ" to "û",
        "ব্ধ" to "ü",
        "ব্ল" to "þ",
        "ভ্র" to "‹",
        "ম্ন" to "Œ",
        "ম্ম" to "Ž",
        "ল্ল" to "’",
        "শ্চ" to "“",
        "শ্ম" to "”",
        "শ্ব" to "•",
        "শ্ল" to "–",
        "ষ্ক" to "—",
        "ষ্ট" to "˜",
        "ষ্ঠ" to "™",
        "ষ্প" to "›",
        "স্ক" to "¯‹",
        "স্ট" to "Ÿ",
        "স্ত" to "¯Í",
        "স্থ" to "¯’",
        "স্ন" to "¯œ",
        "স্প" to "¯ú",
        "স্ব" to "¯^",
        "স্ম" to "¯§",
        "হ্ম" to "¯",
        "হৃ" to "®",
        "হ্ল" to "­",
        "্র" to "Ö",
        "্য" to "¨"
    )

    private val uniToBijoySingle: Map<Char, String> = mapOf(
        'অ' to "A", 'আ' to "Av", 'ই' to "B", 'ঈ' to "C", 'উ' to "D",
        'ঊ' to "E", 'ঋ' to "F", 'এ' to "G", 'ঐ' to "H", 'ও' to "I", 'ঔ' to "J",
        'ক' to "K", 'খ' to "L", 'গ' to "M", 'ঘ' to "N", 'ঙ' to "O",
        'চ' to "P", 'ছ' to "Q", 'জ' to "R", 'ঝ' to "S", 'ঞ' to "T",
        'ট' to "U", 'ঠ' to "V", 'ড' to "W", 'ঢ' to "X", 'ণ' to "Y",
        'ত' to "Z", 'থ' to "_", 'দ' to "`", 'ধ' to "a", 'ন' to "b",
        'প' to "c", 'ফ' to "d", 'ব' to "e", 'ভ' to "f", 'ম' to "g",
        'য' to "h", 'র' to "i", 'ল' to "j", 'শ' to "k", 'ষ' to "l",
        'স' to "m", 'হ' to "n", 'ড়' to "o", 'ঢ়' to "p", 'য়' to "q",
        'ৎ' to "r", 'ং' to "s", 'ঃ' to "t", 'ঁ' to "u",
        'া' to "v", 'ি' to "w", 'ী' to "x", 'ু' to "y", 'ূ' to "z",
        'ৃ' to "„", 'ে' to "†", 'ৈ' to "ˆ", 'ৗ' to "Š",
        '্' to "&", '।' to "|",
        '০' to "0", '১' to "1", '২' to "2", '৩' to "3", '৪' to "4",
        '৫' to "5", '৬' to "6", '7' to "7", '৮' to "8", '৯' to "9"
    )

    /**
     * Converts Unicode Bengali text into Bijoy (SutonnyMJ) ANSI encoding.
     */
    fun unicodeToBijoy(input: String): String {
        if (input.isEmpty()) return input

        // Step 1: Reorder Unicode pre-base kars and reph into Bijoy visual order
        val reordered = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            // Check for reph "র্" + consonant cluster
            var hasReph = false
            var clusterStart = i
            if (i + 2 < input.length &&
                input[i] == 'র' &&
                input[i + 1] == '্' &&
                isBengaliConsonant(input[i + 2])
            ) {
                hasReph = true
                clusterStart = i + 2
            }

            if (isBengaliConsonant(input[clusterStart])) {
                var clusterEnd = clusterStart
                while (clusterEnd + 2 < input.length &&
                    input[clusterEnd + 1] == '্' &&
                    isBengaliConsonant(input[clusterEnd + 2])
                ) {
                    clusterEnd += 2
                }
                val cluster = input.substring(clusterStart, clusterEnd + 1)
                val nextIdx = clusterEnd + 1
                val kar = if (nextIdx < input.length) input[nextIdx] else null

                when (kar) {
                    'ি' -> {
                        reordered.append('w').append(cluster)
                        if (hasReph) reordered.append('©')
                        i = nextIdx + 1
                    }
                    'ে' -> {
                        reordered.append('†').append(cluster)
                        if (hasReph) reordered.append('©')
                        i = nextIdx + 1
                    }
                    'ৈ' -> {
                        reordered.append('ˆ').append(cluster)
                        if (hasReph) reordered.append('©')
                        i = nextIdx + 1
                    }
                    'ো' -> {
                        reordered.append('†').append(cluster)
                        if (hasReph) reordered.append('©')
                        reordered.append('v')
                        i = nextIdx + 1
                    }
                    'ৌ' -> {
                        reordered.append('†').append(cluster)
                        if (hasReph) reordered.append('©')
                        reordered.append('Š')
                        i = nextIdx + 1
                    }
                    else -> {
                        reordered.append(cluster)
                        if (hasReph) reordered.append('©')
                        i = nextIdx
                    }
                }
            } else {
                reordered.append(input[i])
                i++
            }
        }

        // Step 2: Map conjuncts and single Unicode chars to Bijoy ANSI
        val preMapped = reordered.toString()
        val out = StringBuilder(preMapped.length)
        var j = 0
        while (j < preMapped.length) {
            var matched = false
            for ((uniSeq, bijoySeq) in uniToBijoyConjuncts) {
                if (preMapped.startsWith(uniSeq, startIndex = j)) {
                    out.append(bijoySeq)
                    j += uniSeq.length
                    matched = true
                    break
                }
            }
            if (!matched) {
                val ch = preMapped[j]
                // Note: '৭' -> "7" check
                val mapped = if (ch == '৭') "7" else uniToBijoySingle[ch]
                if (mapped != null) {
                    out.append(mapped)
                } else {
                    out.append(ch)
                }
                j++
            }
        }
        return out.toString()
    }
}
