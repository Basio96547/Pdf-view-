package app.grapheneos.pdfviewer.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale

@Serializable
data class MindNode(val title: String, val children: List<MindNode> = emptyList())

@Serializable
data class Mcq(
    val question: String,
    val options: List<String> = emptyList(),
    /** Zero based index into [options]. */
    val answer: Int = 0,
    val explanation: String = ""
)

@Serializable
data class CardDraft(val front: String, val back: String)

@Serializable
data class Quiz(val mcq: List<Mcq> = emptyList(), val cards: List<CardDraft> = emptyList())

/** Prompt templates and parsers for the structured answers the model produces. */
object AiPrompts {
    /**
     * Longest text sent to the model at once, to stay inside its context window: about 6,000
     * characters for the default 8K context, much more for a long one (a whole lecture), and
     * less for a model built with a context under 4K.
     */
    val MAX_CONTEXT_CHARS: Int get() = contextChars(AiEngine.contextTokens)

    /** Characters that fit [tokens], leaving room for the instructions and the answer. */
    internal fun contextChars(tokens: Int): Int = when {
        tokens < 4096 -> tokens * 6000 / 4096
        tokens <= 8192 -> 6000
        else -> ((tokens - 3000) * 1.6).toInt().coerceAtMost(60_000)
    }

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun isArabic(text: String): Boolean {
        var arabic = 0
        var latin = 0
        for (ch in text) {
            when {
                ch in '؀'..'ۿ' || ch in 'ݐ'..'ݿ' -> arabic++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latin++
            }
        }
        return arabic > latin
    }

    /** The language the explanations are written in: the app language. */
    fun answerLanguage(locale: Locale = Locale.getDefault()): String =
        if (locale.language == "ar") "Arabic" else "English"

    fun clip(text: String): String =
        if (text.length <= MAX_CONTEXT_CHARS) text else text.substring(0, MAX_CONTEXT_CHARS)

    /** Most characters of a whole document that are read; the rest is ignored. */
    const val MAX_DOCUMENT_CHARS = 120_000

    /** Size of the pieces a long document is cut into before they are condensed. */
    val CHUNK_CHARS: Int get() = maxOf(minOf(5_000, MAX_CONTEXT_CHARS), MAX_CONTEXT_CHARS / 2)

    /**
     * Splits [text] into pieces of at most [size] characters, preferring to cut at blank lines,
     * then line ends, then spaces, so sentences are kept together.
     */
    fun chunk(text: String, size: Int = CHUNK_CHARS): List<String> {
        require(size > 0)
        val chunks = mutableListOf<String>()
        var rest = text.trim()
        while (rest.length > size) {
            val window = rest.substring(0, size)
            val cut = listOf(window.lastIndexOf("\n\n"), window.lastIndexOf('\n'), window.lastIndexOf(' '))
                .firstOrNull { it >= size / 2 } ?: size
            chunks.add(rest.substring(0, cut).trim())
            rest = rest.substring(cut).trim()
        }
        if (rest.isNotEmpty()) chunks.add(rest)
        return chunks
    }

    /** Asks for compact study notes of one part of a long document. */
    fun notes(part: String, index: Int, total: Int, language: String = answerLanguage()): String =
        "This is part $index of $total of a lecture. Write compact study notes of it as short " +
            "bullet points that keep every important definition, number, name and relationship. " +
            "Use at most 12 bullets. ${styleRules(language)}\n\nContent:\n$part"

    private fun styleRules(language: String) =
        "Answer in $language. Keep technical and medical terms in English, followed by a short " +
            "$language gloss in parentheses when the answer is not in English. Be accurate and concise."

    fun explain(text: String, language: String = answerLanguage()): String =
        "You are a study assistant. Explain the following lecture content clearly for a student, " +
            "with short sections and the key points first. ${styleRules(language)}\n\n" +
            "Content:\n${clip(text)}"

    fun explainTerm(text: String, language: String = answerLanguage()): String =
        "Explain the following word or passage in simple terms: give its meaning, then one short " +
            "example. ${styleRules(language)}\n\nText:\n${clip(text)}"

    fun summarize(text: String, language: String = answerLanguage()): String =
        "Summarize the following text for a student: start with one sentence that gives the main " +
            "idea, then up to 5 short bullet points with the key facts. ${styleRules(language)}" +
            "\n\nText:\n${clip(text)}"

    fun simplify(text: String, language: String = answerLanguage()): String =
        "Rewrite the following text in much simpler words so that a beginner understands it, " +
            "without losing the important facts. ${styleRules(language)}\n\nText:\n${clip(text)}"

    /** Translates Arabic to English and anything else to Arabic. */
    fun translate(text: String): String {
        val target = if (isArabic(text)) "English" else "Arabic"
        return "Translate the following text to $target. Keep medical and technical terms " +
            "accurate, and keep the original English term in parentheses when translating to " +
            "Arabic. Output only the translation.\n\nText:\n${clip(text)}"
    }

    fun ask(question: String, pageText: String, language: String = answerLanguage()): String {
        val context = if (pageText.isBlank()) "" else "Lecture content:\n${clip(pageText)}\n\n"
        return "You are a study assistant. Use the lecture content when it is relevant. " +
            "${styleRules(language)}\n\n${context}Question: $question"
    }

    /**
     * A question about the whole lecture, answered from the [excerpts] most related to it; the
     * model names the pages it used as [p. N] so they can be opened.
     */
    fun askCited(question: String, excerpts: List<app.grapheneos.pdfviewer.search.Excerpt>, language: String = answerLanguage()): String {
        val arabic = language == "Arabic"
        val tag = if (arabic) "صفحة" else "p."
        val sources = excerpts.joinToString("\n\n") { "[$tag ${it.page}]\n${it.text}" }
        return "You are a study assistant. Answer the question using only the lecture excerpts below. " +
            "After each fact, cite the page it comes from exactly like [$tag 3]. " +
            "If the excerpts do not contain the answer, say so in one sentence. " +
            "${styleRules(language)}\n\nLecture excerpts:\n$sources\n\nQuestion: $question"
    }

    fun mindMap(text: String, language: String = answerLanguage()): String =
        "Turn the lecture content below into a mind map. Reply with JSON only, no other text, " +
            "in exactly this shape: {\"title\":\"...\",\"children\":[{\"title\":\"...\"," +
            "\"children\":[]}]}. Use at most 3 levels, at most 6 children per node, and short " +
            "titles (under 8 words). Titles are in $language, keep technical terms in English.\n\n" +
            "Content:\n${clip(text)}"

    fun quiz(text: String, language: String = answerLanguage()): String =
        "Create study material from the lecture content below. Reply with JSON only, no other " +
            "text, in exactly this shape: {\"mcq\":[{\"question\":\"...\",\"options\":[\"A\"," +
            "\"B\",\"C\",\"D\"],\"answer\":0,\"explanation\":\"...\"}],\"cards\":[{\"front\":" +
            "\"...\",\"back\":\"...\"}]}. Write 5 multiple-choice questions with exactly 4 " +
            "options each (answer is the zero-based index of the correct option) and 8 flashcards. " +
            "Text is in $language, keep technical terms in English.\n\nContent:\n${clip(text)}"

    fun describeVisuals(language: String = answerLanguage()): String =
        "This is a page from a lecture. Find every image, chart, diagram and table on it and " +
            "explain each one: what it shows, the key values or relationships, and why it matters. " +
            "${styleRules(language)}"

    fun extractText(): String =
        "Read all the text that appears inside the images, charts, diagrams and tables on this " +
            "page, and also any other text you can see. Output only the text, one item per line, " +
            "exactly as written, without commentary."

    /** Removes the reasoning block some models (for example Qwen3) put before the answer. */
    fun cleanAnswer(raw: String): String =
        raw.replace(Regex("(?s)<think>.*?(</think>|$)"), "").trim()

    /** Flashcards to study for [quiz]: its own cards plus its questions with their answers. */
    fun cardsFor(quiz: Quiz): List<CardDraft> {
        val fromQuestions = quiz.mcq.map { question ->
            val options = question.options.mapIndexed { index, option ->
                "${'A' + index}) $option"
            }.joinToString("\n")
            CardDraft(
                front = question.question + "\n" + options,
                back = "${'A' + question.answer}) ${question.options[question.answer]}" +
                    if (question.explanation.isBlank()) "" else "\n${question.explanation}"
            )
        }
        return quiz.cards + fromQuestions
    }

    /**
     * Pulls the JSON object out of a model reply that may contain fences or extra words.
     */
    internal fun extractJson(raw: String): String? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return raw.substring(start, end + 1)
    }

    fun parseMindMap(raw: String): MindNode? {
        val body = extractJson(raw) ?: return null
        return try {
            json.decodeFromString<MindNode>(body).takeIf { it.title.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun parseQuiz(raw: String): Quiz? {
        val body = extractJson(raw) ?: return null
        return try {
            val quiz = json.decodeFromString<Quiz>(body)
            val valid = quiz.mcq.filter { it.options.size >= 2 && it.answer in it.options.indices }
            Quiz(valid, quiz.cards.filter { it.front.isNotBlank() && it.back.isNotBlank() })
                .takeIf { it.mcq.isNotEmpty() || it.cards.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }
}
