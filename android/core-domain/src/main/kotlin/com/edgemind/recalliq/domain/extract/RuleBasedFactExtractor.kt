package com.edgemind.recalliq.domain.extract

import com.edgemind.recalliq.domain.model.Fact
import com.edgemind.recalliq.domain.model.ItemKind
import com.edgemind.recalliq.domain.port.Extraction
import com.edgemind.recalliq.domain.port.FactExtractor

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
        Pattern("email", "Email", Regex("""([\w.+-]+@[\w-]+\.[\w.-]*\w)""")),
        Pattern("phone", "Phone", Regex("""((?:\+91[\s-]?)?[6-9]\d{4}[\s-]?\d{5})\b""")),
        Pattern("invoice", "Invoice number", Regex("""\bInvoice\s*(?:no|number)\.?[\s:]*([A-Z0-9/-]+)""", i)),
        Pattern("consumer", "Consumer number", Regex("""\bConsumer\s*(?:no|number)\.?[\s:]*([\d ]+\d)""", i)),
        Pattern("units", "Units consumed", Regex("""\bUnits(?:\s*consumed)?[\s:]*(\d+)""", i)),
        Pattern("date", "Date", Regex("($date)")),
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
        val amountIndex = facts.indexOfFirst { it.key == "amount" }
        if (amountIndex >= 0) {
            val spelled = amountInWords(text)
            val digits = spelled?.let(::indianGrouping) ?: facts[amountIndex].value
            facts[amountIndex] = facts[amountIndex].copy(value = "₹$digits")
        }

        val lines = text.split('\n').map { it.trim() }.filter { LETTERS.containsMatchIn(it) }
        val place = lines.firstOrNull() ?: "Untitled"
        val match = kinds.firstOrNull { it.third.containsMatchIn(text) }
        var kind = match?.first
        var title: String? = match?.second
        if (kind == null && (value("phone") != null || value("email") != null)) {
            kind = ItemKind.CONTACT
            title = lines.firstOrNull()
            lines.firstOrNull()?.let { facts += Fact("person", "Name", it) }
            lines.getOrNull(2)?.let { facts += Fact("company", "Company", it) }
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

    private fun billTitle(text: String, seller: String): String {
        if (Regex("""\bAC\b|air conditioner""").containsMatchIn(text) && Regex("warranty", i).containsMatchIn(text)) {
            return "AC warranty bill"
        }
        val named = Regex("""^\s*((?:\w+ )?(?:electricity|water|gas|mobile|broadband|internet) bill)\s*$""", setOf(i, RegexOption.MULTILINE))
            .find(text)
        return named?.groupValues?.get(1) ?: "$seller bill"
    }

    companion object {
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
