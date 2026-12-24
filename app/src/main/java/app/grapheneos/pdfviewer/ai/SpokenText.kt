package app.grapheneos.pdfviewer.ai

/**
 * Prepares text for reading aloud: cuts pages into sentences, and writes out in Arabic words what the
 * natural voice cannot read by itself (numbers, units, percent and Greek letters).
 */
internal object SpokenText {
    /**
     * Sentences of [text], for reading and marking one at a time. Lines of a paragraph are joined;
     * a heading or a list item on a line of its own stays a sentence of its own. Very long sentences
     * are cut at commas, or else between words.
     */
    fun sentences(text: String, maxLength: Int = 320): List<String> {
        val result = mutableListOf<String>()
        for (paragraph in paragraphs(text)) {
            for (raw in paragraph.split(SENTENCE_END)) {
                var sentence = raw.trim().trimStart('.', ' ')
                while (sentence.length > maxLength) {
                    val cut = listOf(
                        sentence.lastIndexOf("، ", maxLength), sentence.lastIndexOf(", ", maxLength),
                        sentence.lastIndexOf(' ', maxLength)
                    ).firstOrNull { it > maxLength / 3 } ?: (maxLength - 1)
                    result += sentence.substring(0, cut + 1).trim()
                    sentence = sentence.substring(cut + 1).trim()
                }
                if (sentence.any { it.isLetterOrDigit() }) result += sentence
            }
        }
        return result
    }

    private val SENTENCE_END = Regex("(?<=[.!?؟;؛…])\\s+")
    private val LIST_ITEM = Regex("^([•▪●○◦➢✓*·–-]|\\p{Nd}{1,2}[.)-])\\s*\\S.*")

    private fun paragraphs(text: String): List<String> {
        val lines = text.replace(Regex("-\\n(?=\\p{L})"), "").lines().map { it.trim() }
        val longest = lines.maxOfOrNull { it.length } ?: 0
        val result = mutableListOf<StringBuilder>()
        var previous = ""
        for (line in lines) {
            // A line that stops well before the edge of the page ends what it says.
            if (previous.isEmpty() || line.isEmpty() || previous.length < longest * 0.6 || LIST_ITEM.matches(line)) {
                result += StringBuilder(line)
            } else {
                result.last().append(' ').append(line)
            }
            previous = line
        }
        return result.map { it.toString().replace(Regex("\\s+"), " ") }.filter { it.isNotEmpty() }
    }

    /** [text], which is Arabic, with everything that is not a word written as Arabic words. */
    fun arabic(text: String): String {
        var out = text.map { c -> DIGITS[c] ?: c }.joinToString("")
        // Marks of direction, tatweel, bullets and arrows are not read.
        out = out.replace(Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFFـ•▪●○◦➢✓*]"), "")
            .replace(Regex("\\s*[→←⇒⇐➔]\\s*"), "، ")
        out = out.replace(Regex("(\\d)[٬,](?=\\d{3}(?!\\d))"), "$1").replace('٫', '.')
        out = UNIT.replace(out) { match ->
            val (number, units) = match.destructured
            "$number " + units.split('/').joinToString(" لكل ") { UNITS.getValue(it.trim().lowercase()) }
        }
        out = out.replace(Regex("(\\d)\\s*[-–]\\s*(?=\\d)"), "$1 إلى ")
            .replace(Regex("(\\d)\\s*[%٪]"), "$1 بالمئة").replace(Regex("[%٪]\\s*(\\d+(\\.\\d+)?)"), "$1 بالمئة")
            .replace(Regex("\\s=\\s"), " يساوي ")
        out = out.map { c -> GREEK[c]?.let { " $it " } ?: c.toString() }.joinToString("")
        out = NUMBER.replace(out) { match ->
            val (whole, fraction) = match.destructured
            val spelled = spell(whole) + if (fraction.isEmpty()) "" else " فاصلة " + spell(fraction)
            // A number written onto a word, as in "B12", is a word of its own.
            " $spelled "
        }
        return out.replace(Regex(" +([.،؛:!؟)])"), "$1").replace(Regex("\\( +"), "(").replace(Regex(" {2,}"), " ").trim()
    }

    /** Not `\d`, which on Android also matches the digits of other scripts. */
    private val NUMBER = Regex("([0-9]+)(?:\\.([0-9]+))?")

    private val DIGITS: Map<Char, Char> = buildMap {
        "٠١٢٣٤٥٦٧٨٩".forEachIndexed { i, c -> put(c, '0' + i) }
        "۰۱۲۳۴۵۶۷۸۹".forEachIndexed { i, c -> put(c, '0' + i) }
        "₀₁₂₃₄₅₆₇₈₉".forEachIndexed { i, c -> put(c, '0' + i) }
    }

    private val GREEK = mapOf(
        'α' to "ألفا", 'β' to "بيتا", 'γ' to "غاما", 'δ' to "دلتا", 'Δ' to "دلتا", 'κ' to "كابا",
        'λ' to "لامدا", 'μ' to "ميو", 'ω' to "أوميغا", 'Ω' to "أوميغا"
    )

    private val UNITS = mapOf(
        "mg" to "ملغ", "g" to "غرام", "kg" to "كيلوغرام", "mcg" to "ميكروغرام", "µg" to "ميكروغرام",
        "μg" to "ميكروغرام", "ml" to "ميليلتر", "l" to "لتر", "dl" to "ديسيلتر", "mm" to "ميليمتر",
        "cm" to "سنتيمتر", "h" to "ساعة", "hr" to "ساعة", "min" to "دقيقة", "day" to "يوم",
        "°c" to "درجة مئوية", "mmhg" to "ميليمتر زئبق", "iu" to "وحدة دولية"
    )

    /** A number and its unit, such as "5 mg/kg/day". */
    private val UNIT = run {
        val unit = UNITS.keys.sortedByDescending { it.length }.joinToString("|", "(?:", ")") { Regex.escape(it) }
        Regex("(\\d)\\s*($unit(?:\\s*/\\s*$unit)*)(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
    }

    /** The whole number [digits] in words; numbers too long to be quantities are read digit by digit. */
    private fun spell(digits: String): String {
        if (digits.length > 9 || (digits.length > 1 && digits.startsWith("0"))) {
            return digits.map { ONES[it - '0'] }.joinToString(" ")
        }
        return words(digits.toInt())
    }

    private val ONES = listOf(
        "صفر", "واحد", "اثنان", "ثلاثة", "أربعة", "خمسة", "ستة", "سبعة", "ثمانية", "تسعة", "عشرة",
        "أحد عشر", "اثنا عشر", "ثلاثة عشر", "أربعة عشر", "خمسة عشر", "ستة عشر", "سبعة عشر", "ثمانية عشر", "تسعة عشر"
    )
    private val TENS = listOf("", "", "عشرون", "ثلاثون", "أربعون", "خمسون", "ستون", "سبعون", "ثمانون", "تسعون")
    private val HUNDREDS =
        listOf("", "مئة", "مئتان", "ثلاثمئة", "أربعمئة", "خمسمئة", "ستمئة", "سبعمئة", "ثمانمئة", "تسعمئة")

    internal fun words(number: Int): String {
        if (number == 0) return ONES[0]
        val parts = mutableListOf<String>()
        group(number / 1_000_000, "مليون", "مليونان", "ملايين")?.let(parts::add)
        group(number / 1_000 % 1_000, "ألف", "ألفان", "آلاف")?.let(parts::add)
        if (number % 1_000 > 0) parts += below1000(number % 1_000)
        return parts.joinToString(" و")
    }

    /** [count] thousands or millions: one, two, "three to ten" and the rest each have their form. */
    private fun group(count: Int, one: String, two: String, few: String): String? = when {
        count == 0 -> null
        count == 1 -> one
        count == 2 -> two
        count % 100 in 3..10 -> below1000(count) + " " + few
        else -> below1000(count) + " " + one
    }

    private fun below1000(number: Int): String {
        val parts = mutableListOf<String>()
        if (number >= 100) parts += HUNDREDS[number / 100]
        val rest = number % 100
        if (rest in 1..19) {
            parts += ONES[rest]
        } else if (rest >= 20) {
            if (rest % 10 > 0) parts += ONES[rest % 10]
            parts += TENS[rest / 10]
        }
        return parts.joinToString(" و")
    }
}
