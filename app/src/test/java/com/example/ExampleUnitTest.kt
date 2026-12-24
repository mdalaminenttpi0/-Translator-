package com.example

import com.example.bijoy.BijoyConverter
import com.example.translation.LanguageDetectionHelper
import com.google.mlkit.nl.translate.TranslateLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BijoyConverterTest {

    @Test
    fun detectsBijoyAnsiAndIgnoresPlainEnglish() {
        assertTrue(BijoyConverter.isLikelyBijoyAnsi("Avgvi †mvbvi evsjv"))
        assertTrue(BijoyConverter.isLikelyBijoyAnsi("evsjv‡`k"))
        assertTrue(BijoyConverter.isLikelyBijoyAnsi("Kg©"))
        assertFalse(BijoyConverter.isLikelyBijoyAnsi("Hello world, this is a screen translator."))
        assertFalse(BijoyConverter.isLikelyBijoyAnsi("It’s “News • Today” — Copyright © 2025…"))
        assertFalse(BijoyConverter.isLikelyBijoyAnsi("Learn JavaScript and AndroidView today"))
        assertFalse(BijoyConverter.isLikelyBijoyAnsi("আমার সোনার বাংলা"))
    }

    @Test
    fun convertsClassicBijoyPhrasesToUnicode() {
        assertEquals("আমার সোনার বাংলা", BijoyConverter.bijoyToUnicode("Avgvi †mvbvi evsjv"))
        assertEquals("বাংলাদেশ", BijoyConverter.bijoyToUnicode("evsjv‡`k"))
        assertEquals("শিক্ষা", BijoyConverter.bijoyToUnicode("wkÿv"))
        assertEquals("আমি তোমায় ভালোবাসি।", BijoyConverter.bijoyToUnicode("Avwg †Zvgvq fv‡jvevwm|"))
    }

    @Test
    fun convertsUnicodeToBijoyAndBack() {
        val unicode = "আমার সোনার বাংলা"
        val bijoy = BijoyConverter.unicodeToBijoy(unicode)
        assertEquals(unicode, BijoyConverter.bijoyToUnicode(bijoy))
    }

    @Test
    fun handlesRephAndPreBaseKarsInBijoy() {
        // কর্ম -> Kg© -> কর্ম
        assertEquals("কর্ম", BijoyConverter.bijoyToUnicode("Kg©"))
        assertEquals("Kg©", BijoyConverter.unicodeToBijoy("কর্ম"))
    }

    @Test
    fun detectsScriptLanguagesAccurately() {
        assertEquals(TranslateLanguage.BENGALI, LanguageDetectionHelper.detectScriptLanguage("বাংলাদেশ", autoDecodeBijoy = true))
        assertEquals(TranslateLanguage.BENGALI, LanguageDetectionHelper.detectScriptLanguage("Avgvi †mvbvi evsjv", autoDecodeBijoy = true))
        assertEquals(TranslateLanguage.HINDI, LanguageDetectionHelper.detectScriptLanguage("नमस्ते दुनिया", autoDecodeBijoy = true))
        assertEquals(TranslateLanguage.ARABIC, LanguageDetectionHelper.detectScriptLanguage("مرحبا بالعالم", autoDecodeBijoy = true))
        assertEquals(TranslateLanguage.URDU, LanguageDetectionHelper.detectScriptLanguage("پاکستان زندہ باد", autoDecodeBijoy = true))
        assertEquals(TranslateLanguage.JAPANESE, LanguageDetectionHelper.detectScriptLanguage("こんにちは世界", autoDecodeBijoy = true))
        assertEquals(TranslateLanguage.KOREAN, LanguageDetectionHelper.detectScriptLanguage("안녕하세요", autoDecodeBijoy = true))
        assertEquals(TranslateLanguage.CHINESE, LanguageDetectionHelper.detectScriptLanguage("你好世界", autoDecodeBijoy = true))
        assertNull(LanguageDetectionHelper.detectScriptLanguage("Hello world", autoDecodeBijoy = true))
    }
}
