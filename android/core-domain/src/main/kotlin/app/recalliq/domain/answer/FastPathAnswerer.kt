package app.recalliq.domain.answer

import app.recalliq.domain.extract.DocumentTypes
import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.Fact
import app.recalliq.domain.model.Hit
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.MemoryItem

/**
 * The fast path: works out which fact the question asks for and reads it from the best hit.
 * Answers in microseconds with exact values, so the language model only wakes for questions
 * this cannot answer. Ported from prototype-web/web/js/ai/fieldAnswerer.js.
 */
class FastPathAnswerer(private val minCoverage: Double = MIN_COVERAGE) {

    fun answer(query: String, hits: List<Hit>): Answer {
        PaymentCardAnswerer.answer(query, hits)?.let { return it }
        // A named document (voter ID, passport, policy...) is read for its holder, whatever field is asked.
        DocumentTypes.asked(query)?.let { (type, keys) ->
            val only = type.title.takeIf { keys == listOf("expiry") }
            PersonFactResolver(minCoverage).resolve(query, keys, hits, ::sentenceFor, only)?.let { return it }
        }
        val asked = INTENTS.firstOrNull { it.first.containsMatchIn(query) }?.second.orEmpty()
        // Before the coverage gate: a number tied to the asked name is strong evidence on its own.
        if (asked.isNotEmpty() && asked.all { it in PERSON_FACTS }) {
            PersonFactResolver(minCoverage).resolve(query, asked, hits, ::sentenceFor)?.let { return it }
        }
        val top = hits.firstOrNull()
        if (top == null || top.coverage < minCoverage) return Answer.NotFound
        val direct = directAnswers(asked, hits.filter { it.coverage >= maxOf(minCoverage, top.coverage * PEER_COVERAGE) })
        if (direct.size > 1) return Answer.Several(direct)
        if (direct.size == 1) return direct.single()

        val item = top.item
        val fact = HEADLINE[item.kind].orEmpty().firstNotNullOfOrNull { k -> item.facts.firstOrNull { it.key == k } }
            ?: return Answer.Exact(item.title, "Best match", "Here is the closest match.", item, direct = false)
        val sentence = if (asked.isEmpty()) sentenceFor(fact, item)
        else "I could not read that detail, but this is the closest match."
        return Answer.Exact(fact.value, fact.label, sentence, item, direct = false)
    }

    /** The first asked fact that any of these hits holds, read from every hit that has it, newest item first. */
    private fun directAnswers(asked: List<String>, hits: List<Hit>): List<Answer.Exact> =
        asked.firstNotNullOfOrNull { key ->
            hits.mapNotNull { hit ->
                hit.item.facts.firstOrNull { it.key == key }
                    ?.let { Answer.Exact(it.value, it.label, sentenceFor(it, hit.item), hit.item, direct = true) }
            }.ifEmpty { null }
        }.orEmpty().sortedByDescending { it.item.savedAt }

    private fun sentenceFor(fact: Fact, item: MemoryItem): String {
        val get = item::fact
        val value = fact.value
        return when (fact.key) {
            "amount" -> when {
                item.kind == ItemKind.RECEIPT ->
                    "You paid $value to ${get("payee") ?: item.title}${get("date")?.let { " on $it" } ?: ""}."
                get("dueDate") != null -> "${item.title}: $value, due on ${get("dueDate")}."
                else -> "${item.title}: $value in total."
            }
            "warrantyEnd" -> "Your ${item.title.replace(Regex(" (warranty )?bill$", RegexOption.IGNORE_CASE), "")} warranty is valid till $value."
            "compressor" -> "The compressor is covered for $value."
            "pnr" -> "${item.title}${get("date")?.let { " on $it" } ?: ""}${get("departure")?.let { ", departing $it" } ?: ""}."
            "departure" -> "Your flight leaves at $value${get("date")?.let { " on $it" } ?: ""}."
            "arrival" -> "Your flight lands at $value."
            "seat" -> "You are in seat $value."
            "password" -> get("network")?.let { "For the network $it." } ?: "From ${item.title}."
            "dueDate" -> "${item.title} is due on $value${get("amount")?.let { ". Amount: $it" } ?: ""}."
            "aadhaar" -> "Aadhaar${fact.holder?.let { " of $it" } ?: ""}. Only the last 4 digits are stored; open the card to see the full number."
            "pan" -> "PAN${fact.holder?.let { " of $it" } ?: ""}. Only the last 4 characters are stored; open the card to see the full number."
            "dob" -> "Date of birth${fact.holder?.let { " of $it" } ?: ""}."
            in DocumentTypes.CARD_KEYS -> "${fact.label}${fact.holder?.let { " of $it" } ?: ""}, from the ${item.title.lowercase()}."
            "phone", "email" -> fact.holder ?: listOfNotNull(get("person"), get("company")).joinToString(", ").ifEmpty { item.title }
            "person" -> listOfNotNull(get("person"), get("company")).joinToString(", ").ifEmpty { item.title }
            else -> "From ${item.title}."
        }
    }

    companion object {
        const val MIN_COVERAGE = 0.5

        /** Questions about a person's numbers, cards or documents: the ones where "my" and "wife" name someone. */
        fun isPersonQuestion(query: String): Boolean = PaymentCardAnswerer.asks(query) || DocumentTypes.asked(query) != null ||
            INTENTS.firstOrNull { it.first.containsMatchIn(query) }?.second.orEmpty().let { it.isNotEmpty() && it.all { k -> k in PERSON_FACTS } }
        /** A hit answers alongside the best one only if it covers nearly as much of the question. */
        private const val PEER_COVERAGE = 0.9
        private val i = RegexOption.IGNORE_CASE

        /** Question pattern -> fact keys to try, in order. First pattern that matches wins. */
        private val PERSON_FACTS = setOf("phone", "email", "aadhaar", "pan", "dob")

        private val INTENTS: List<Pair<Regex, List<String>>> = listOf(
            Regex("""aadh?a?a?r|\buid\b|आधार""", i) to listOf("aadhaar"),
            Regex("""\bpan\b""", i) to listOf("pan"),
            Regex("""date of birth|\bdob\b|birthday|\bborn\b""", i) to listOf("dob"),
            Regex("compressor", i) to listOf("compressor"),
            Regex("""pass(word|code)|\bpwd\b""", i) to listOf("password"),
            Regex("""\bpnr\b|booking (ref|code|number)""", i) to listOf("pnr"),
            Regex("""\bseat\b""", i) to listOf("seat"),
            Regex("""\b(arriv\w*|land|reach)\b""", i) to listOf("arrival"),
            Regex("""(when|what time|time).*(flight|depart|fly|leave)|departure""", i) to listOf("departure"),
            Regex("""flight (number|no)\b|which flight""", i) to listOf("flight"),
            Regex("""\bdue\b|deadline|last date|pay by""", i) to listOf("dueDate", "amount"),
            Regex("""(how much|amount|cost|price|spen[dt]|total|paid|pay)""", i) to listOf("amount"),
            Regex("warranty|guarantee|expir", i) to listOf("warrantyEnd"),
            Regex("e-?mail", i) to listOf("email"),
            Regex("""phone|mobile|contact|call|number of""", i) to listOf("phone", "email"),
            Regex("upi ref|reference|transaction|utr", i) to listOf("upiRef"),
            Regex("invoice", i) to listOf("invoice"),
            Regex("consumer", i) to listOf("consumer"),
            Regex("units", i) to listOf("units"),
            Regex("""\bwho\b""", i) to listOf("person", "payee"),
            Regex("""network|ssid|wi-?fi""", i) to listOf("password", "network"),
            Regex("""\bwhen\b|\bdate\b""", i) to listOf("date", "dueDate"),
        )

        private val HEADLINE: Map<ItemKind, List<String>> = mapOf(
            ItemKind.TRAVEL to listOf("pnr"),
            ItemKind.WIFI to listOf("password"),
            ItemKind.RECEIPT to listOf("amount"),
            ItemKind.BILL to listOf("amount"),
            ItemKind.CONTACT to listOf("phone", "email"),
            ItemKind.ID to listOf("aadhaar", "pan") + DocumentTypes.ALL.flatMap { t -> t.fields.map { it.key } }.filter { it != "expiry" },
            ItemKind.NOTE to emptyList(),
        )
    }
}
