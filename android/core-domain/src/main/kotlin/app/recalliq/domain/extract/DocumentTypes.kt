package app.recalliq.domain.extract

import app.recalliq.domain.extract.RuleBasedFactExtractor.Companion.personName
import app.recalliq.domain.model.Fact

/** A number or date read from one kind of document. Group 1 of [regex] is the value. */
data class DocumentField(val key: String, val label: String, val regex: Regex)

/** Where to look for the holder's name when the document has no name label. */
enum class HolderFallback { ABOVE_DETAILS, FIRST_NAME, NONE }

/**
 * One kind of personal document: how to spot it, the numbers it carries and who it belongs to.
 * Every card is read by the same code from this table, so adding a card type is one entry.
 */
data class DocumentType(
    val title: String,
    /** "card", "policy", "certificate": used in sentences such as "Pradeep is the nominee on this policy". */
    val noun: String,
    /** Words printed on the document. */
    val detect: Regex,
    /** One of these (other than an expiry date) has to be found for the type to count. Aadhaar numbers are read in [RuleBasedFactExtractor]. */
    val fields: List<DocumentField>,
    /** Labels whose value is the holder, best first. Matched at the start of a line, after any Hindi label. */
    val holderLabels: List<String> = listOf("name"),
    /** The holder only when no [holderLabels] value is found, otherwise another person (proposer, policyholder). */
    val secondaryLabels: List<String> = emptyList(),
    val fallback: HolderFallback = HolderFallback.NONE,
    /** Question words that ask for this document. */
    val ask: Regex,
    /** A family card: every listed member counts as a holder. */
    val members: Boolean = false,
)

data class CardRead(val type: DocumentType, val holder: String?, val relatives: List<Pair<String, String>>, val facts: List<Fact>)

object DocumentTypes {
    private val i = RegexOption.IGNORE_CASE
    private const val DATE = """(\d{1,2}[-/.]\d{1,2}[-/.]\d{2,4})"""
    private const val CODE = """([A-Z0-9][A-Z0-9/-]*\d[A-Z0-9/-]*)"""

    private fun labelled(key: String, label: String, words: String) =
        DocumentField(key, label, Regex("""\b(?:$words)\s*(?:no\.?|number|#)?\s*[:.\-]?\s*$CODE""", i))

    private val EXPIRY = DocumentField(
        "expiry", "Valid till",
        Regex("""(?:valid\s*(?:till|upto|up to|until)|date of expiry|expiry(?:\s*date)?|policy end date|validity(?:\s*\((?:nt|tr)\))?|to\s*midnight of)\s*[:\-]?\s*$DATE""", i),
    )
    private val POLICY = labelled("policy", "Policy number", "policy|certificate")
    private val MEMBER = labelled("member", "Member ID", "member\\s*id|card\\s*id|uhid|tpa\\s*id|customer\\s*id|beneficiary\\s*id")
    private val NOMINEE = listOf("nominee")

    val AADHAAR = DocumentType(
        "Aadhaar card", "card",
        Regex("""unique identification authority|government of india|भारत सरकार|आधार|aadhaa?r""", i),
        emptyList(), fallback = HolderFallback.ABOVE_DETAILS,
        ask = Regex("""aadh?a?a?r|\buid\b|आधार""", i),
    )
    val PAN = DocumentType(
        "PAN card", "card", Regex("income tax department|permanent account number", i),
        listOf(DocumentField("pan", "PAN", Regex("""\b(XXXXX\d{4}[A-Z])\b"""))), fallback = HolderFallback.FIRST_NAME,
        ask = Regex("""\bpan\b""", i),
    )
    val ALL: List<DocumentType> = listOf(
        AADHAAR,
        PAN,
        DocumentType(
            "Voter ID card", "card", Regex("""election commission|elector|\bepic\b|voter|मतदाता|निर्वाचन""", i),
            listOf(DocumentField("voter", "Voter ID (EPIC)", Regex("""\b([A-Z]{3}\d{7})\b"""))),
            holderLabels = listOf("elector'?s?\\s*name", "name"), ask = Regex("""voter|\bepic\b|election (?:id|card)|मतदाता""", i),
        ),
        DocumentType(
            "Driving licence", "licence", Regex("""driving\s*licen[cs]e|\bD\.?L\.?\s*No|transport department|licensing authority""", i),
            listOf(DocumentField("dl", "Driving licence number", Regex("""\b([A-Z]{2}[- ]?\d{2}(?:[- ]?\d){11})\b""")), EXPIRY),
            fallback = HolderFallback.ABOVE_DETAILS, ask = Regex("""driving|licen[cs]e|\bdl\b""", i),
        ),
        DocumentType(
            "Passport", "passport", Regex("""\bpassport\b|republic of india.*(?:surname|given name)|पासपोर्ट""", setOf(i, RegexOption.DOT_MATCHES_ALL)),
            listOf(DocumentField("passport", "Passport number", Regex("""\b([A-Z]\d{7})\b""")), EXPIRY),
            holderLabels = listOf("given\\s*name(?:\\(s\\)|s)?", "name"), ask = Regex("""passport|पासपोर्ट""", i),
        ),
        DocumentType(
            "Ration card", "card", Regex("""ration\s*card|civil supplies|public distribution|antyodaya|\bNFSA\b|राशन""", i),
            listOf(labelled("ration", "Ration card number", "ration\\s*card|card|rc")),
            holderLabels = listOf("name of (?:the )?head(?: of (?:the )?family)?", "head of (?:the )?family", "\\bhof\\b", "card\\s*holder", "name"),
            ask = Regex("""ration|राशन""", i), members = true,
        ),
        DocumentType(
            "Birth certificate", "certificate", Regex("""birth certificate|certificate of birth|registration of births|जन्म प्रमाण""", i),
            listOf(labelled("birthReg", "Registration number", "registration")),
            holderLabels = listOf("name of (?:the )?child", "child'?s?\\s*name", "name"), ask = Regex("""birth\s*cert""", i),
        ),
        DocumentType(
            "Health card", "card", Regex("""health (?:insurance|card|id|account)|mediclaim|\babha\b|ayushman|pm-?jay|arogya|cashless|\bTPA\b""", i),
            listOf(
                DocumentField("abha", "ABHA number", Regex("""\b(\d{2}-\d{4}-\d{4}-\d{4})\b""")),
                labelled("pmjay", "PM-JAY ID", "pm-?jay\\s*id|ayushman\\s*card"),
                MEMBER, POLICY, EXPIRY,
            ),
            holderLabels = listOf("insured\\s*(?:person|member)?'?s?\\s*name", "name of (?:the )?insured", "member\\s*name", "patient\\s*name", "beneficiary\\s*name", "name"),
            secondaryLabels = listOf("proposer'?s?(?:\\s*name)?", "policy\\s*holder'?s?(?:\\s*name)?"),
            ask = Regex("""health|mediclaim|\babha\b|ayushman|pm-?jay|arogya""", i),
        ),
        DocumentType(
            "Vehicle insurance", "policy", Regex("""motor|vehicle|two wheeler|private car|\bengine no""", i).let { Regex("""\A(?=.*?(?:${it.pattern}))(?=.*?(?:insurance|policy))""", setOf(i, RegexOption.DOT_MATCHES_ALL)) },
            listOf(POLICY, DocumentField("vehicle", "Registration number", Regex("""\b([A-Z]{2}[ -]?\d{1,2}[ -]?[A-Z]{1,3}[ -]?\d{4})\b""")), EXPIRY),
            holderLabels = listOf("insured'?s?\\s*name", "name of (?:the )?insured", "owner'?s?\\s*name", "name"),
            ask = Regex("""(?:vehicle|car|bike|scooter|motor|two wheeler)\s*(?:insurance|policy)""", i),
        ),
        DocumentType(
            "Life insurance", "policy", Regex("""life insurance|life assured|sum assured|\bLIC\b|term plan|jeevan""", i),
            listOf(POLICY, EXPIRY),
            holderLabels = listOf("name of (?:the )?life assured", "life assured'?s?(?:\\s*name)?", "insured'?s?\\s*name", "name"),
            secondaryLabels = listOf("proposer'?s?(?:\\s*name)?", "policy\\s*holder'?s?(?:\\s*name)?"),
            ask = Regex("""life insurance|\blic\b|jeevan|term (?:plan|insurance)""", i),
        ),
        DocumentType(
            "Insurance policy", "policy", Regex("""insurance|policy schedule|\bpolicy\b|बीमा""", i),
            listOf(POLICY, EXPIRY),
            holderLabels = listOf("insured'?s?\\s*name", "name of (?:the )?insured", "name"),
            secondaryLabels = listOf("proposer'?s?(?:\\s*name)?", "policy\\s*holder'?s?(?:\\s*name)?"),
            ask = Regex("""insurance|\bpolicy\b|बीमा""", i),
        ),
    )

    /** Fact keys that belong to a card's holder. */
    val CARD_KEYS: Set<String> = ALL.flatMap { t -> t.fields.map { it.key } }.toSet() + setOf("aadhaar", "dob")

    /** Words that name a document or a field of one, never the person asked about. */
    val ASK_WORDS = setOf(
        "voter", "epic", "election", "ration", "driving", "licence", "license", "dl", "passport", "insurance", "policy", "health",
        "abha", "ayushman", "pmjay", "pm", "jay", "arogya", "mediclaim", "vehicle", "car", "bike", "scooter", "motor", "wheeler",
        "life", "lic", "jeevan", "term", "plan", "birth", "certificate", "cert", "registration", "expiry", "expire", "expires",
        "expired", "valid", "validity", "renew", "renewal", "till", "member", "no", "number", "details", "copy",
    )
    private val ASK_EXPIRY = Regex("""expir|valid|renew""", i)

    /** The document a question asks about and the fact keys to read from it, most specific first. */
    fun asked(query: String): Pair<DocumentType, List<String>>? {
        // Most specific first: "vehicle insurance" before "insurance".
        val type = (ALL - AADHAAR - PAN).firstOrNull { it.ask.containsMatchIn(query) } ?: return null
        if (ASK_EXPIRY.containsMatchIn(query)) return type to listOf("expiry")
        return type to type.fields.map { it.key }.filter { it != "expiry" }
    }

    fun byTitle(title: String) = ALL.firstOrNull { it.title == title }

    /** The card types a number belongs to: a PAN is a PAN card's, even when a health policy quotes it. Null: any ID document. */
    fun ownerTitles(key: String): Set<String>? = when (key) {
        "aadhaar" -> setOf(AADHAAR.title)
        "dob" -> null
        else -> ALL.filter { t -> t.fields.any { it.key == key } }.map { it.title }.toSet().takeIf { it.isNotEmpty() && "expiry" != key }
    }

    /** The document type of this text and who it belongs to, or null for anything that is not one. */
    fun read(text: String, lines: List<String>, isAadhaar: Boolean): CardRead? {
        // Most files are not cards: a plain word check first keeps indexing fast on long documents.
        if (!isAadhaar && text.lowercase().let { lower -> HINTS.none { it in lower } }) return null
        val type = if (isAadhaar) AADHAAR else ALL.drop(1).firstOrNull { t ->
            t.detect.containsMatchIn(text) && t.fields.any { it.key != "expiry" && it.regex.containsMatchIn(text) }
        } ?: return null
        val skip = notHolderLines(lines)
        val relatives = relatives(lines).toMutableList()
        var holders = labelValues(lines, skip, type.holderLabels)
        if (type == byTitle("Passport")) {
            val surname = labelValues(lines, skip, listOf("surname")).firstOrNull()
            if (surname != null) holders = holders.map { if (surname in it) it else "$it $surname" }.ifEmpty { listOf(surname) }
        }
        val secondary = labelValues(lines, skip, type.secondaryLabels)
        if (holders.isEmpty()) holders = secondary
        else secondary.filter { s -> holders.none { it.equals(s, ignoreCase = true) } }.forEach { relatives += "Policyholder" to it }
        if (holders.isEmpty()) holders = listOfNotNull(fallbackHolder(lines, skip, type.fallback))
        if (type.members) {
            // Members are listed with their relation to the head ("Wife", "Son"): each is a holder of the family card.
            holders = (holders + members(lines)).distinctBy { it.lowercase() }
            relatives.removeAll { (_, name) -> holders.any { it.equals(name, ignoreCase = true) } }
        }
        val holder = holders.takeIf { it.isNotEmpty() }?.joinToString(", ")
        val facts = type.fields.flatMap { f ->
            f.regex.findAll(text).map { it.groupValues[1].trim() }.distinct().take(MAX_PER_FIELD).map { Fact(f.key, f.label, it, holder) }.toList()
        }
        return CardRead(type, holder, relatives.distinct(), facts)
    }

    /** Values of the first label in [labels] that gives a name: "Name: Ravi", or "Name" with the name on the next line. */
    private fun labelValues(lines: List<String>, skip: Set<Int>, labels: List<String>): List<String> {
        for (label in labels) {
            val regex = LABEL_REGEXES.getOrPut(label) { Regex("""^\s*(?:[^A-Za-z]*/\s*)?(?:$label)\s*[:.\-/]?\s*(.*)$""", i) }
            val found = lines.indices.filter { it !in skip }.mapNotNull { n ->
                val m = regex.find(lines[n]) ?: return@mapNotNull null
                val inline = m.groupValues[1]
                if (inline.isNotBlank()) personName(inline) else lines.getOrNull(n + 1)?.takeIf { n + 1 !in skip }?.let(::personName)
            }
            if (found.isNotEmpty()) return found.distinct()
        }
        return emptyList()
    }

    private fun fallbackHolder(lines: List<String>, skip: Set<Int>, fallback: HolderFallback): String? {
        if (fallback == HolderFallback.NONE) return null
        val details = lines.indexOfFirst { CARD_DETAILS.containsMatchIn(it) }
        if (details < 0) return null
        val above = lines.indices.filter { it !in skip && it < details }
        return if (fallback == HolderFallback.FIRST_NAME) above.firstNotNullOfOrNull { personName(lines[it]) }
        else above.reversed().take(3).firstNotNullOfOrNull { personName(lines[it]) }
    }

    /** Family members on a ration card: "2. Lakshmi Devi  Wife  40". */
    private fun members(lines: List<String>): List<String> = lines.mapNotNull { line ->
        if (!MEMBER_ROLE.containsMatchIn(line)) return@mapNotNull null
        personName(line.replace(MEMBER_ROLE, " ").replace(Regex("""[\d|().]+"""), " ").trim())
    }

    /** Relation lines ("S/O: …", "Father's Name" and the line under it) and the address block up to its PIN code. */
    fun notHolderLines(lines: List<String>): Set<Int> {
        val skip = HashSet<Int>()
        var addressFrom = -1
        lines.forEachIndexed { n, line ->
            if (ADDRESS.containsMatchIn(line)) addressFrom = n
            // An address runs to its PIN code, and is never longer than a few lines.
            if (addressFrom >= 0) skip += n
            if (addressFrom >= 0 && (PIN.containsMatchIn(line) || n - addressFrom >= MAX_ADDRESS_LINES)) addressFrom = -1
            val relation = RELATION.find(line) ?: return@forEachIndexed
            skip += n
            if (personName(line.substring(relation.range.last + 1)) == null) skip += n + 1
        }
        return skip
    }

    /** Names written as a relative: "S/O: Pradeep" gives ("Father", "Pradeep"); "Nominee: Asha" gives ("Nominee", "Asha"). */
    fun relatives(lines: List<String>): List<Pair<String, String>> = lines.flatMapIndexed { n, line ->
        RELATION.findAll(line).mapNotNull { m ->
            val after = line.substring(m.range.last + 1).split(',', ';').first().replace(Regex("""\d.*"""), "")
            val name = personName(after) ?: lines.getOrNull(n + 1)?.takeIf { after.isBlank() }?.let(::personName)
            name?.let { relationLabel(m.value) to it }
        }.toList()
    }.distinct()

    private fun relationLabel(token: String): String {
        val t = token.lowercase()
        return when {
            "nominee" in t -> "Nominee"
            "mother" in t || "माता" in t -> "Mother"
            "spouse" in t -> "Spouse"
            "guardian" in t || "संरक्षक" in t -> "Guardian"
            "husband" in t || "wife" in t || "पति" in t || Regex("""^w\s*[/\\|lI1]""").containsMatchIn(t) -> "Husband"
            "care" in t || Regex("""^c\s*[/\\|lI1]""").containsMatchIn(t) -> "Care of"
            else -> "Father"
        }
    }

    /** Item text without relation lines and addresses: where a name counts as the holder's. */
    fun holderText(text: String): String {
        val lines = text.split('\n')
        val skip = notHolderLines(lines)
        return lines.filterIndexed { n, _ -> n !in skip }.joinToString("\n")
    }

    private const val MAX_PER_FIELD = 3

    /** Every type's [DocumentType.detect] needs one of these words. */
    private val HINTS = listOf(
        "income tax", "permanent account", "election", "elector", "epic", "voter", "मतदाता", "निर्वाचन", "driving", "licen",
        "transport", "d.l", "dl no", "passport", "पासपोर्ट", "republic of india", "ration", "civil supplies", "public distribution",
        "antyodaya", "nfsa", "राशन", "birth", "जन्म", "health", "mediclaim", "abha", "ayushman", "jay", "arogya", "cashless", "tpa",
        "insurance", "policy", "assured", "lic", "term plan", "jeevan", "बीमा", "motor", "vehicle", "wheeler", "private car", "engine",
    )
    private val LABEL_REGEXES = java.util.concurrent.ConcurrentHashMap<String, Regex>()
    private const val MAX_ADDRESS_LINES = 6
    val CARD_DETAILS = Regex("""\b(dob|date of birth|year of birth|male|female)\b|जन्म|पुरुष|महिला""", i)

    /** S/O, D/O, W/O, C/O (also as OCR reads them: SIO, S/0), S/D/W of, "Son of", "Father's Name", nominee, पिता… */
    val RELATION = Regex(
        """(?i)\b[SDWC]\s*[/\\|lI1]\s*[O0]\b[\s.:,-]*|\bS\s*/\s*D\s*/\s*W\s*(?:of)?\b[\s.:,-]*|\b(?:son|daughter|wife|husband|care) of\b[\s.:,-]*|""" +
            """\bname of (?:the )?(?:father|mother|husband|spouse|guardian|nominee)\b[\s.:,-]*|""" +
            """\b(?:father|mother|husband|spouse|guardian|nominee)(?:'?s)?(?:\s*name)?\b[\s.:,-]*|(?:पिता|माता|पति|पुत्र|पुत्री|संरक्षक)(?:\s*का नाम)?[\s.:,/-]*""",
    )
    private val ADDRESS = Regex("""(?i)\baddress\b|पता""")
    private val PIN = Regex("""\b\d{3}\s?\d{3}\b""")
    private val MEMBER_ROLE = Regex("""(?i)\b(self|head|wife|husband|son|daughter|father|mother|brother|sister|grand ?(?:son|daughter|father|mother)|daughter-in-law|son-in-law)\b""")
}
