package com.example

import com.example.bijoy.BijoyConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BijoyConverterTest {

    @Test
    fun detectsBijoyAnsiAndIgnoresPlainEnglish() {
        assertTrue(BijoyConverter.isLikelyBijoyAnsi("Avgvi †mvbvi evsjv"))
        assertTrue(BijoyConverter.isLikelyBijoyAnsi("evsjv‡`k"))
        assertFalse(BijoyConverter.isLikelyBijoyAnsi("Hello world, this is a screen translator."))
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
}
