package app.grapheneos.pdfviewer.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextNormalizerTest {
    private fun same(expected: String, vararg written: String) {
        for (text in written) assertEquals(text, expected, TextNormalizer.normalize(text))
    }

    @Test
    fun oneSpellingForArabicLetters() {
        same("التهاب اللوزه", "إلتهاب اللوزة", "اِلْتِهَاب اللَّوْزَة", "التـــهاب اللوزه", "ٱلتهاب اللوزة")
        same("مستشفي", "مستشفى", "مستشفي")
        same("12", "١٢", "۱۲")
    }

    @Test
    fun persianLettersAreTheArabicOnes() {
        // Fonts name these letters U+06CC, U+06A9, U+06C1, U+06BE and U+06D5.
        same("كيلو", "کیلو")
        same("هل", "\u06C1ل", "\u06BEل")
        same("جرعه", "جرع\u06D5", "جرعة")
    }

    @Test
    fun shapedFormsAreTheirPlainLetters() {
        same("لا", "ﻻ", "ﻼ")
        same("قلب", "ﻗﻠﺐ")
        // Persian yaa and kaf by their shaped forms.
        same("كي", "\uFB8E\uFBFC")
    }

    @Test
    fun latinLigaturesAreTheirLetters() {
        same("definition of insufficiency", "deﬁnition of insuﬃciency")
        same("influx", "inﬂux")
    }

    @Test
    fun invisibleCharactersDoNotCutAWord() {
        same("القلب", "ال\u200Fقلب", "ال\u200Dقلب", "\u202Bالقلب\u202C", "ال\u00ADقلب")
        same("cardiomyopathy", "cardio\u00ADmyopathy", "cardio\u200Bmyopathy")
    }

    @Test
    fun accentsAndSmallDigits() {
        same("sjogren", "Sjögren", "Sjo\u0308gren", "SJÖGREN")
        same("co2 b12 m2", "CO₂ B₁₂ m²", "CO2 B12 m2")
        same("5 μg", "5 µg", "5 μg")
        same("2 3", "2×3", "2÷3")
    }

    @Test
    fun matchesPointAtTheOriginalText() {
        val text = "مقدمة ثم وبالق\u200Fلـْـب شيء"
        val (snippet, ranges) = TextNormalizer.snippet(text, listOf("قلب"))
        assertEquals(1, ranges.size)
        assertEquals("ق\u200Fلـْـب", snippet.substring(ranges[0]))
        val (latin, at) = TextNormalizer.snippet("the deﬁnition", listOf("definition"))
        assertEquals("deﬁnition", latin.substring(at[0]))
    }

    @Test
    fun everyJoinedPrefixIsSearchable() {
        for (word in listOf("القلب", "والقلب", "بالقلب", "وبالقلب", "للقلب", "وللقلب", "فبالقلب", "وكالقلب", "وقلب", "لقلب", "ولقلب")) {
            assertTrue(word, " قلب" in SearchIndex.indexBody(word))
            assertEquals(word, listOf(1), DocumentSearch.find(listOf(word, "شيء آخر"), "قلب").map { it.page })
            assertEquals(word, 1, TextNormalizer.snippet(word, listOf("قلب")).second.size)
        }
    }

    @Test
    fun searchingTheSamePagesAgainSeesOtherWords() {
        val pages = listOf("قصور القلب", "ضغط الدم")
        assertEquals(listOf(1), DocumentSearch.find(pages, "قلب").map { it.page })
        assertEquals(listOf(2), DocumentSearch.find(pages, "دم").map { it.page })
        assertEquals(listOf(1), DocumentSearch.find(listOf("ضغط الدم"), "دم").map { it.page })
    }
}
