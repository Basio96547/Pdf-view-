package app.grapheneos.pdfviewer.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** What a lecture says about one drug. [page] is where it was found, or 0. */
@Serializable
data class Drug(
    val name: String = "",
    val group: String = "",
    val mechanism: String = "",
    val uses: String = "",
    val adverse: String = "",
    val interactions: String = "",
    val page: Int = 0
) {
    /** The back of the drug's card: only what the lecture gave, and the page to check it on. */
    fun describe(): String = listOf(
        "الصنف / Class" to group,
        "الآلية / Mechanism" to mechanism,
        "الاستعمال / Uses" to uses,
        "الآثار الجانبية / Adverse effects" to adverse,
        "التداخلات / Interactions" to interactions
    ).filter { it.second.isNotBlank() }
        .joinToString("\n") { "${it.first}: ${it.second.trim()}" } +
        if (page > 0) "\n(صفحة $page)" else ""
}

@Serializable
private data class DrugList(val drugs: List<Drug> = emptyList())

object DrugExtraction {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; coerceInputValues = true }

    /**
     * The pages, each labelled with its number, grouped into parts of at most [budget] characters.
     * A page longer than that goes into several parts, each with its label.
     */
    fun parts(pages: List<String>, budget: Int): List<String> {
        val result = mutableListOf<StringBuilder>()
        pages.forEachIndexed { index, text ->
            if (text.isBlank()) return@forEachIndexed
            val label = "[page ${index + 1}]\n"
            for (piece in AiPrompts.chunk(text, budget - label.length)) {
                val labelled = label + piece
                val last = result.lastOrNull()
                if (last == null || last.length + labelled.length + 2 > budget) {
                    result += StringBuilder(labelled)
                } else {
                    last.append("\n\n").append(labelled)
                }
            }
        }
        return result.map { it.toString() }
    }

    fun prompt(part: String, language: String): String =
        "List every drug the lecture excerpt below teaches. Use only what the excerpt says; leave " +
            "a field empty if it is not there. Reply with JSON only, no other text, in exactly this " +
            "shape: {\"drugs\":[{\"name\":\"...\",\"group\":\"...\",\"mechanism\":\"...\"," +
            "\"uses\":\"...\",\"adverse\":\"...\",\"interactions\":\"...\",\"page\":1}]}. " +
            "Keep drug names in English; write the other fields in $language. \"page\" is the " +
            "number in the [page N] label above the information. If there are no drugs, reply " +
            "{\"drugs\":[]}.\n\nExcerpt:\n$part"

    /** The drugs in a reply, or null when the reply cannot be read. */
    fun parse(raw: String): List<Drug>? {
        val body = AiPrompts.extractJson(raw) ?: return null
        return try {
            json.decodeFromString<DrugList>(body).drugs.filter { it.name.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Joins what the parts said about the same drug. A page number that does not hold the drug's
     * name (the model made it up) is replaced by the first page that does, or dropped.
     */
    fun merge(drugs: List<Drug>, pages: List<String>): List<Drug> =
        drugs.groupBy { it.name.trim().lowercase() }.map { (name, all) ->
            fun first(field: (Drug) -> String) = all.map(field).firstOrNull { it.isNotBlank() }.orEmpty()
            fun holds(page: Int) = page in 1..pages.size && pages[page - 1].contains(name, ignoreCase = true)
            val page = all.map { it.page }.firstOrNull(::holds)
                ?: (1..pages.size).firstOrNull(::holds) ?: 0
            Drug(
                all.first().name.trim(), first { it.group }, first { it.mechanism }, first { it.uses },
                first { it.adverse }, first { it.interactions }, page
            )
        }
}
