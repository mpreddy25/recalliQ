package app.recalliq.domain.text

/**
 * Shared text handling for the built-in embedder and the ranker. Ported from the web
 * prototype (prototype-web/web/js/index/text.js) so both apps answer the same way.
 */
object Terms {
    private val STOP = ("a an the my me i we you your our is are was were be do does did of for from to in on at by with and or " +
        "it its this that what whats when where who whom whose which how much many show find get give tell please can could " +
        "have has had will would saved save photographed screenshot photo picture image need want number no details detail about")
        .split(' ').toSet()

    /** Words people use for the same thing. A learned embedding model makes this less important. */
    private val CONCEPTS = mapOf(
        "aircon" to "ac conditioner aircon cooling",
        "bill" to "bill invoice receipt tax",
        "pay" to "pay paid payment spend spent cost price amount total rupees rs upi gpay phonepe",
        "warranty" to "warranty guarantee expiry expire expires claim claims valid validity",
        "travel" to "flight pnr plane airline travel trip ticket booking departure depart leave leaves arrival arrive seat boarding fly flying",
        "wifi" to "wifi network internet ssid hotspot",
        "password" to "password passcode pwd",
        "cafe" to "cafe coffee kaapi restaurant",
        "contact" to "phone mobile call contact email mail card",
        "grocery" to "grocery groceries kirana store shop supermarket",
        "electricity" to "electricity electric power current units",
        "due" to "due deadline overdue late",
        "aadhaar" to "aadhaar aadhar adhaar adhar uid",
    )
    private val WORD_TO_CONCEPT: Map<String, String> =
        CONCEPTS.flatMap { (concept, words) -> words.split(' ').map { it to "#$concept" } }.toMap()

    private val WIFI = Regex("""wi[\s-]?fi""")
    private val AIRCON = Regex("""\bair\s*-?\s*con(ditioner|ditioning)?\b""")
    private val AC_DOTS = Regex("""\ba\.c\.?(?=\s|$)""")
    private val POSSESSIVE = Regex("""['’]s\b""")
    private val WORD = Regex("[a-z0-9]+")
    private val DIGIT = Regex("\\d")

    private fun normalize(text: String): String = text.lowercase()
        .replace(WIFI, "wifi")
        .replace(AIRCON, "ac")
        .replace(AC_DOTS, "ac")
        .replace(POSSESSIVE, "")

    private fun singular(w: String) = if (w.length > 4 && w.endsWith("s") && !w.endsWith("ss")) w.dropLast(1) else w

    /** Other words for the same concept, for keyword search. */
    fun variants(word: String): List<String> =
        WORD_TO_CONCEPT[word]?.let { CONCEPTS.getValue(it.drop(1)).split(' ') } ?: listOf(word)

    /** Meaningful words, in order. */
    fun words(text: String): List<String> = WORD.findAll(normalize(text)).map { it.value }
        .filter { it !in STOP && (it.length > 1 || DIGIT.containsMatchIn(it)) }
        .toList()

    /** Words mapped to a shared concept (prefixed with #) where one is known. */
    fun terms(text: String): List<String> = words(text).map { WORD_TO_CONCEPT[it] ?: singular(it) }

    /** True when the words are equal, share a long prefix (live typing) or differ by one typo. */
    fun similar(a: String, b: String): Boolean {
        if (a == b) return true
        if (a.startsWith('#') || b.startsWith('#') || a.length < 4 || b.length < 4 || DIGIT.containsMatchIn(a + b)) return false
        return b.startsWith(a) || oneEdit(a, b)
    }

    private fun oneEdit(a: String, b: String): Boolean {
        if (a.length < 5 || kotlin.math.abs(a.length - b.length) > 1) return false
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        var j = 0
        while (j < minOf(a.length, b.length) - i && a[a.length - 1 - j] == b[b.length - 1 - j]) j++
        return maxOf(a.length, b.length) - i - j <= 1
    }
}
