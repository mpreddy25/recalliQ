package app.recalliq.domain.extract

import app.recalliq.domain.model.Fact
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.port.Extraction
import app.recalliq.domain.port.FactExtractor

/**
 * Reads labelled facts (PNR, amounts, dates, warranty end, Wi-Fi password...) from text.
 * Runs once at index time and gives exact values instantly, which is why the fast path
 * can answer most questions without waking the language model.
 * Ported from prototype-web/web/js/ai/extractor.js.
 */
class RuleBasedFactExtractor : FactExtractor {

    private data class Pattern(val key: String, val label: String, val regex: Regex)

    private val date = """\d{1,2}[-/ ](?:[A-Za-z]{3,9}|\d{1,2})[-/ ,]+\d{2,4}"""
    private val money = """(?:Rs\.?|INR|₹)?\s*([\d,]*\d(?:\.\d{2})?)"""
    private val i = RegexOption.IGNORE_CASE

    // First match wins per key. Group 1 is the value.
    private val patterns = listOf(
        Pattern("pnr", "PNR", Regex("""\bPNR(?:\s*(?:no|number))?\.?[\s:-]*([A-Z0-9]{6}|\d{10})\b""")),
        Pattern("flight", "Flight", Regex("""\bFlight(?:\s*no)?\.?[\s:]*([A-Z0-9]{2}[\s-]?\d{3,4})\b""", i)),
        Pattern("seat", "Seat", Regex("""\bSeat(?:\s*no)?\.?[\s:]*(\d{1,2}[A-K])\b""", i)),
        Pattern("departure", "Departure", Regex("""\bDepart(?:ure|s)?[\s:]*(\d{1,2}:\d{2}(?:\s*[AP]M)?)""", i)),
        Pattern("arrival", "Arrival", Regex("""\bArriv(?:al|es)[\s:]*(\d{1,2}:\d{2}(?:\s*[AP]M)?)""", i)),
        Pattern("password", "Wi-Fi password", Regex("""\b(?:Password|Passcode|Pwd)[\s:]*(\S{4,})""", i)),
        Pattern("network", "Wi-Fi network", Regex("""\b(?:Network|SSID)(?:\s*name)?[\s:]*(\S{3,})""", i)),
        Pattern("warrantyEnd", "Warranty valid till", Regex("""warranty[^\n]*?(?:till|until|upto|up to|expires?(?: on)?)[\s:]*($date)""", i)),
        Pattern("compressor", "Compressor warranty", Regex("""Compressor(?:\s*warranty)?[\s:]*(\d+\s*years?)""", i)),
        Pattern("dueDate", "Due date", Regex("""\bDue\s*(?:date|on|by)[\s:]*($date)""", i)),
        Pattern("amount", "Amount", Regex("""\b(?:Grand Total|Total Paid|Amount Due|Amount Payable|Amount Paid|Net Payable|Total)[\s:]*$money""", i)),
        Pattern("amount", "Amount", Regex("""(?:Rs\.?|INR|₹)\s*([\d,]*\d(?:\.\d{2})?)""", i)),
        Pattern("amount", "Amount", Regex("""^\s*(\d{1,3}(?:,\d{2,3})+(?:\.\d{2})?)\s*$""", RegexOption.MULTILINE)),
        Pattern("payee", "Paid to", Regex("""\bPaid to[\s:]*([^\n]+)""", i)),
        Pattern("upiRef", "UPI reference", Regex("""\b(?:UPI Ref(?:erence)?|UTR)(?:\s*(?:no|id))?\.?[\s:]*(\d{8,})""", i)),
        Pattern("dob", "Date of birth", Regex("""(?:DOB|Date of Birth|Birth Date|जन्म तिथि)[^\d\n]{0,20}(\d{1,2}[-/.]\d{1,2}[-/.]\d{4})""", i)),
        Pattern("invoice", "Invoice number", Regex("""\bInvoice\s*(?:no|number)\.?[\s:]*([A-Z0-9/-]+)""", i)),
        Pattern("consumer", "Consumer number", Regex("""\bConsumer\s*(?:no|number)\.?[\s:]*([\d ]+\d)""", i)),
        Pattern("units", "Units consumed", Regex("""\bUnits(?:\s*consumed)?[\s:]*(\d+)""", i)),
        Pattern("date", "Date", Regex("($date)")),
    )

    /** Numbers a person owns. Every occurrence is kept, each tied to the name next to it if there is one. */
    private val personal = listOf(
        Pattern("phone", "Phone", Regex("""((?:\+91[\s-]?)?[6-9]\d{4}[\s-]?\d{5})\b""")),
        Pattern("email", "Email", Regex("""([\w.+-]+@[\w-]+\.[\w.-]*\w)""")),
        // PrivacyFilter has already masked these to their last 4 characters.
        Pattern("aadhaar", "Aadhaar", Regex("""(XXXX XXXX \d{4})""")),
        Pattern("pan", "PAN", Regex("""\b(XXXXX\d{4}[A-Z])\b""")),
    )

    private val kinds = listOf(
        Triple(ItemKind.TRAVEL, "Flight booking", Regex("""\bPNR\b|boarding|departure""", i)),
        Triple(ItemKind.WIFI, "Wi-Fi details", Regex("""\bwi-?fi\b|\bSSID\b""", i)),
        Triple(ItemKind.RECEIPT, "UPI receipt", Regex("""\bUPI\b|payment successful""", i)),
        Triple(ItemKind.BILL, "Bill", Regex("""invoice|\bbill\b|warranty|amount due""", i)),
    )

    override fun extract(text: String): Extraction {
        val facts = mutableListOf<Fact>()
        fun value(key: String) = facts.firstOrNull { it.key == key }?.value
        for (p in patterns) {
            if (value(p.key) != null) continue
            p.regex.find(text)?.let { facts += Fact(p.key, p.label, it.groupValues[1].trim()) }
        }
        val owned = personalFacts(text)
        facts += owned
        val amountIndex = facts.indexOfFirst { it.key == "amount" }
        if (amountIndex >= 0) {
            val spelled = amountInWords(text)
            val digits = spelled?.let(::indianGrouping) ?: facts[amountIndex].value
            facts[amountIndex] = facts[amountIndex].copy(value = "₹$digits")
        }

        val lines = text.split('\n').map { it.trim() }.filter { LETTERS.containsMatchIn(it) }
        val place = lines.firstOrNull() ?: "Untitled"
        val card = idCard(text, value("aadhaar"), value("pan"))
        val match = if (card != null) null else kinds.firstOrNull { it.third.containsMatchIn(text) }
        var kind = if (card != null) ItemKind.ID else match?.first
        var title: String? = card ?: match?.second
        if (card != null) {
            cardHolder(lines)?.let { holder ->
                facts += Fact("person", "Name", holder)
                facts.replaceAll { if (it.key in CARD_FACTS && it.holder == null) it.copy(holder = holder) else it }
            }
        } else if (kind == null && (value("phone") != null || value("email") != null)) {
            kind = ItemKind.CONTACT
            title = lines.firstOrNull()
            lines.firstOrNull()?.let { facts += Fact("person", "Name", it) }
            lines.getOrNull(2)?.let { facts += Fact("company", "Company", it) }
            // One person's card: every number on it is theirs. A list or chat keeps per-line names.
            val person = lines.firstOrNull()
            if (person != null && owned.count { it.key == "phone" } <= 2) {
                facts.replaceAll { if (it.key == "phone" || it.key == "email") it.copy(holder = it.holder ?: person) else it }
            }
        }
        when (kind) {
            ItemKind.RECEIPT -> value("payee")?.let { title = it }
            ItemKind.WIFI -> title = "$place Wi-Fi"
            ItemKind.BILL -> title = billTitle(text, place)
            ItemKind.TRAVEL -> TRIP.find(text)?.let { title = it.groupValues[1] }
            else -> Unit
        }
        return Extraction(kind ?: ItemKind.NOTE, title ?: place, facts)
    }

    private fun personalFacts(text: String): List<Fact> {
        val lines = text.split('\n')
        val found = mutableListOf<Fact>()
        for (p in personal) {
            lines.forEachIndexed { n, line ->
                for (m in p.regex.findAll(line)) {
                    if (found.count { it.key == p.key } >= MAX_PER_KEY) return@forEachIndexed
                    val value = m.groupValues[1].trim()
                    if (found.any { it.key == p.key && it.value == value }) continue
                    found += Fact(p.key, p.label, value, holderNear(lines, n, m.range.first))
                }
            }
        }
        return found
    }

    /** The name written before the number on its line ("Ravi: 98…", "Mobile Ravi 98…"), or alone on the line above. */
    private fun holderNear(lines: List<String>, n: Int, at: Int): String? {
        val before = lines[n].substring(0, at).replace(CHAT_PREFIX, "")
        personName(before)?.let { return it }
        val rest = (lines[n].substring(0, at) + lines[n].substring(at).replace(Regex("""^\S+"""), "")).replace(LABELS, "")
        if (rest.isNotBlank()) return null
        return lines.getOrNull(n - 1)?.let(::personName)
    }

    private fun idCard(text: String, aadhaar: String?, pan: String?): String? = when {
        aadhaar != null && AADHAAR_ISSUER.containsMatchIn(text) && CARD_DETAILS.containsMatchIn(text) -> "Aadhaar card"
        pan != null && Regex("income tax department|permanent account number", i).containsMatchIn(text) -> "PAN card"
        else -> null
    }

    /** The "Name" field, else the name line just above the date of birth. */
    private fun cardHolder(lines: List<String>): String? {
        lines.firstNotNullOfOrNull { NAME_FIELD.find(it)?.groupValues?.get(1)?.let(::personName) }?.let { return it }
        val dob = lines.indexOfFirst { CARD_DETAILS.containsMatchIn(it) }
        if (dob < 0) return null
        return (dob - 1 downTo maxOf(0, dob - 3)).asSequence().map { lines[it] }.firstNotNullOfOrNull(::personName)
    }

    private fun billTitle(text: String, seller: String): String {
        if (Regex("""\bAC\b|air conditioner""").containsMatchIn(text) && Regex("warranty", i).containsMatchIn(text)) {
            return "AC warranty bill"
        }
        val named = Regex("""^\s*((?:\w+ )?(?:electricity|water|gas|mobile|broadband|internet) bill)\s*$""", setOf(i, RegexOption.MULTILINE))
            .find(text)
        return named?.groupValues?.get(1) ?: "$seller bill"
    }

    companion object {
        /** Raise when the rules change, so stored items are read again (IngestItemUseCase.refreshFacts). */
        const val VERSION = 2
        private const val MAX_PER_KEY = 30
        private val CARD_FACTS = setOf("aadhaar", "pan", "dob")
        private val CHAT_PREFIX = Regex("""^\[?\d{1,2}/\d{1,2}/\d{2,4},? \d{1,2}:\d{2}(?:\s?[APap][Mm])?\]?\s*-?\s*""")
        private val LABELS = Regex("""(?i)\b(mobile|mob|phone|ph|tel|cell|contact|whatsapp|email|e-mail|no|number)\b|[\s:.,()+-]""")
        private val AADHAAR_ISSUER = Regex("""unique identification authority|government of india|भारत सरकार|आधार|aadhaa?r""", RegexOption.IGNORE_CASE)
        private val CARD_DETAILS = Regex("""\b(dob|date of birth|year of birth|male|female)\b|जन्म|पुरुष|महिला""", RegexOption.IGNORE_CASE)
        private val NAME_FIELD = Regex("""^\s*Name\s*[:/-]?\s*(.+)$""", RegexOption.IGNORE_CASE)
        private val NOT_NAMES = setOf(
            "government", "india", "income", "tax", "department", "permanent", "account", "number", "card", "unique",
            "identification", "authority", "address", "signature", "father", "issue", "date", "dob", "male", "female", "dear",
            "your", "the", "and", "hello", "hi", "thanks", "call", "me", "at", "is", "of", "to",
        )

        /** "Ravi", "Brother - Ravi", "PRADEEP KUMAR"; not sentences, numbers or document headings. */
        fun personName(raw: String): String? {
            val words = raw.replace(LABELS_ONLY, " ").split(' ', '-', ':', ',').map { it.trim('.', ' ') }.filter { it.isNotEmpty() }
            if (words.isEmpty() || words.size > 4) return null
            if (words.any { w -> !w.all { it.isLetter() || it == '.' } || w.lowercase() in NOT_NAMES }) return null
            // Names are capitalised ("Ravi said" is not one); scripts without case, like Devanagari, pass.
            if (words.any { it.first().isLowerCase() } || words.none { it.length >= 3 }) return null
            return words.joinToString(" ")
        }

        private val LABELS_ONLY = Regex("""(?i)\b(mobile|mob|phone|ph|tel|cell|contact|whatsapp|email|e-mail|name|no|number)\b\.?""")
        private val LETTERS = Regex("[A-Za-z]{3}")
        private val TRIP = Regex("""^(.+? to .+)$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

        private val NUMBER_WORDS: Map<String, Long> = buildMap {
            ("zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen " +
                "seventeen eighteen nineteen").split(' ').forEachIndexed { n, w -> put(w, n.toLong()) }
            "twenty thirty forty fifty sixty seventy eighty ninety".split(' ').forEachIndexed { n, w -> put(w, (n + 2) * 10L) }
        }

        /**
         * UPI apps print the amount in words too. OCR often misreads the rupee sign as a digit,
         * so the words are the safer source when they are present.
         */
        fun amountInWords(text: String): Long? {
            val words = Regex("""Rupees\s+([A-Za-z\s-]+?)\s+Only""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)
                ?: return null
            var total = 0L
            var part = 0L
            for (w in words.lowercase().split(Regex("[\\s-]+"))) {
                when {
                    w in NUMBER_WORDS -> part += NUMBER_WORDS.getValue(w)
                    w == "hundred" -> part *= 100
                    w == "thousand" -> { total += part * 1_000; part = 0 }
                    w == "lakh" || w == "lakhs" -> { total += part * 100_000; part = 0 }
                    w == "crore" || w == "crores" -> { total += part * 10_000_000; part = 0 }
                    w != "and" -> return null
                }
            }
            return (total + part).takeIf { it > 0 }
        }

        /** 120500 -> "1,20,500", the way Indian receipts write amounts. */
        fun indianGrouping(n: Long): String {
            val s = n.toString()
            if (s.length <= 3) return s
            val last3 = s.takeLast(3)
            val rest = s.dropLast(3).reversed().chunked(2).joinToString(",").reversed()
            return "$rest,$last3"
        }
    }
}
