package app.grapheneos.pdfviewer.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SpeechLogicTest {
    private class Native {
        @Volatile var freed = 0
    }

    @Test
    fun aVoiceInUseIsFreedWhenItsSentenceEnds() {
        val slot = NativeSlot<Native> { it.freed++ }
        val first = Native()
        val second = Native()
        val speaking = CountDownLatch(1)
        val finish = CountDownLatch(1)
        slot.set(first)
        var freedWhileSpeaking = -1
        val worker = Thread {
            slot.use {
                speaking.countDown()
                finish.await(5, TimeUnit.SECONDS)
                freedWhileSpeaking = it.freed
            }
        }.apply { start() }
        speaking.await(5, TimeUnit.SECONDS)
        slot.set(second)
        slot.set(null)
        finish.countDown()
        worker.join(5000)
        assertEquals(0, freedWhileSpeaking)
        assertEquals(1, first.freed)
        assertEquals(1, second.freed)
        slot.use { error("there is no voice") }
    }

    @Test
    fun aVoiceNobodyUsesIsFreedAtOnceAndOnlyOnce() {
        val slot = NativeSlot<Native> { it.freed++ }
        val voice = Native()
        slot.set(voice)
        slot.use { assertEquals(voice, it) }
        assertEquals(0, voice.freed)
        slot.set(null)
        slot.set(null)
        assertEquals(1, voice.freed)
    }

    @Test
    fun theNativeVoiceFindsItsCallback() {
        val invoke = SamplesCallback { true }.javaClass.getMethod("invoke", FloatArray::class.java)
        assertEquals(Int::class.javaObjectType, invoke.returnType)
    }

    @Test
    fun longTextIsCutBetweenWords() {
        // Slides often have no full stop at all.
        val word = "الالتهابات"
        val text = List(200) { "$word$it" }.joinToString(" ")
        val sentences = SpokenText.sentences(text, 320)
        assertTrue(sentences.all { it.length <= 320 })
        assertEquals(text, sentences.joinToString(" "))
        assertEquals(listOf(320, 320, 260), SpokenText.sentences("x".repeat(900), 320).map { it.length })
    }

    @Test
    fun linesOfAParagraphAreOneSentenceAndHeadingsAreNot() {
        val page = """
            فشل القلب
            هو عجز القلب عن ضخ كمية كافية من الدم لتلبية
            حاجة الجسم من الأوكسجين. يصيب كبار السن.
            • ضيق النفس
            • وذمة الساقين
            12
        """.trimIndent()
        assertEquals(
            listOf(
                "فشل القلب",
                "هو عجز القلب عن ضخ كمية كافية من الدم لتلبية حاجة الجسم من الأوكسجين.",
                "يصيب كبار السن.",
                "• ضيق النفس",
                "• وذمة الساقين",
                "12"
            ),
            SpokenText.sentences(page)
        )
        assertEquals(emptyList<String>(), SpokenText.sentences(" \n . • \n"))
    }

    @Test
    fun numbersAndUnitsAreSaidInArabic() {
        assertEquals("الجرعة خمسة ملغ لكل كيلوغرام لكل يوم", SpokenText.arabic("الجرعة 5 mg/kg/day"))
        assertEquals("ينخفض خمسة وعشرون بالمئة خلال اثنان إلى ثلاثة أيام", SpokenText.arabic("ينخفض 25% خلال 2-3 أيام"))
        assertEquals("الحرارة سبعة وثلاثون فاصلة خمسة درجة مئوية", SpokenText.arabic("الحرارة ٣٧٫٥ °C"))
        assertEquals("مستقبلات بيتا واحد", SpokenText.arabic("مستقبلات β1"))
        // Only digits of a number become words; a drug keeps its name.
        assertEquals("الدواء Amoxicillin خمسمئة ملغ", SpokenText.arabic("الدواء Amoxicillin 500mg"))
        assertEquals("بلا أرقام", SpokenText.arabic("بلا أرقام"))
    }

    @Test
    fun wholeNumbersAreSpelled() {
        val numbers = mapOf(
            0 to "صفر", 12 to "اثنا عشر", 45 to "خمسة وأربعون", 200 to "مئتان", 1_000 to "ألف",
            2_026 to "ألفان وستة وعشرون", 5_000 to "خمسة آلاف", 11_000 to "أحد عشر ألف", 3_000_100 to "ثلاثة ملايين ومئة"
        )
        for ((number, words) in numbers) assertEquals(words, SpokenText.words(number))
        assertEquals("الرقم صفر تسعة ثلاثة", SpokenText.arabic("الرقم 093"))
        assertEquals("العدد مليون", SpokenText.arabic("العدد 1,000,000"))
    }

    @Test
    fun theChosenVoiceIsRemembered() {
        val choices = VoiceChoice.Speaker.entries.map { VoiceChoice.Natural(it) } +
            VoiceChoice.Installed + VoiceChoice.Phone("com.samsung.SMT")
        for (choice in choices) assertEquals(choice, VoiceChoice.parse(VoiceChoice.format(choice)))
        val natural = VoiceChoice.Natural(VoiceChoice.Speaker.Woman)
        assertEquals(natural, VoiceChoice.parse(null))
        assertEquals(natural, VoiceChoice.parse("natural:Child"))
    }

    @Test
    fun tashkeelIsAcceptedOnlyForTheSameText() {
        assertEquals("القَلْبُ", Diacritizer.accept("القلب", "القَلْبُ"))
        assertEquals("القَلْبُ", Diacritizer.accept("القلب", "Text: «القَلْبُ»"))
        assertNull(Diacritizer.accept("القلب", "القَلْبُ عضو"))
        assertNull(Diacritizer.accept("القلب", ""))
    }

    @Test
    fun quotesOfTheTextStay() {
        assertEquals("«القَلْبُ» عُضْوٌ", Diacritizer.accept("«القلب» عضو", "«القَلْبُ» عُضْوٌ"))
        assertEquals("قَالَ: \"نَعَمْ\"", Diacritizer.accept("قال: \"نعم\"", "قَالَ: \"نَعَمْ\""))
    }
}
