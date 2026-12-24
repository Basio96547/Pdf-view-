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
    fun longTextIsCutBetweenWords() {
        // Slides often have no full stop at all.
        val word = "الالتهابات"
        val text = List(200) { "$word$it" }.joinToString(" ")
        val chunks = TtsController.splitForSpeech(text, 400)
        assertTrue(chunks.all { it.length <= 400 })
        assertEquals(text, chunks.joinToString(" "))
        assertEquals(listOf(400, 400, 100), TtsController.splitForSpeech("x".repeat(900), 400).map { it.length })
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
