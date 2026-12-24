package app.grapheneos.pdfviewer.ai

import android.content.Context

/**
 * Adds the Arabic short vowels (tashkeel) to text before a neural voice reads it, using the
 * installed language model. Voices guess the vowels of bare text and often guess wrong; with
 * tashkeel the reading is much closer to natural Arabic.
 *
 * The answer is checked: with its vowels removed it must be the original text, otherwise the
 * original is read as it is, so the model can never change what is said.
 */
object Diacritizer {
    private const val PREFS = "voice_prefs"
    private const val KEY_ENABLED = "auto_tashkeel"
    private const val MAX_CHARS = 600
    private const val CACHE_SIZE = 200

    private val cache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > CACHE_SIZE
    }

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    /** Whether [text] should go through the model: Arabic, mostly without vowels, not too long. */
    fun needsTashkeel(text: String): Boolean {
        if (text.length > MAX_CHARS || !AiPrompts.isArabic(text)) return false
        val letters = text.count { it in 'ء'..'ي' }
        if (letters < 2) return false
        val marks = text.count { it in 'ً'..'ْ' }
        return marks < letters / 3
    }

    /** [text] with tashkeel, or [text] unchanged when there is no model or the answer is not safe. */
    suspend fun diacritize(context: Context, text: String): String {
        if (!isEnabled(context) || !AiEngine.isReady || !needsTashkeel(text)) return text
        synchronized(cache) { cache[text] }?.let { return it }
        val value = try {
            val builder = StringBuilder()
            AiEngine.generate(Prompt(prompt(text)), temperature = 0.0).collect { builder.append(it) }
            accept(text, AiPrompts.cleanAnswer(builder.toString())) ?: text
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            // The model could not run this time (no memory to wake up); the next reading asks again.
            return text
        }
        synchronized(cache) { cache[text] = value }
        return value
    }

    internal fun prompt(text: String): String {
        val noThink = (AiEngine.state.value as? EngineState.Ready)?.modelName?.contains("qwen3", ignoreCase = true) == true
        return "Add full Arabic diacritics (tashkeel) to the text below so it can be read aloud correctly. " +
            "Do not add, remove, reorder or translate any word, number or punctuation mark. " +
            "Leave English words and numbers exactly as they are. Reply with the diacritized text only.\n\n" +
            "Text:\n$text" + if (noThink) "\n/no_think" else ""
    }

    /** The model's answer when it is the same text plus vowels; null when it changed anything else. */
    internal fun accept(original: String, answer: String): String? {
        val whole = answer.trim().removePrefix("Text:").trim()
        // Quotes around the answer may be the model's, or belong to the text.
        return listOf(whole, whole.trim('"', '«', '»'))
            .firstOrNull { it.isNotEmpty() && skeleton(it) == skeleton(original) }
    }

    /** Text without vowels, tatweel and spacing, for comparing an answer with the original. */
    internal fun skeleton(text: String): String = buildString {
        for (c in text) {
            when {
                c in 'ً'..'ٟ' || c == 'ٰ' || c == 'ـ' -> {}
                c.isWhitespace() -> {}
                // The model may write an alef with hamza where the text had a bare alef, or the reverse.
                c == 'أ' || c == 'إ' || c == 'آ' || c == 'ٱ' -> append('ا')
                else -> append(c)
            }
        }
    }
}
