package app.recalliq.domain.answer

import app.recalliq.domain.extract.PaymentCards
import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.Hit
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.MemoryItem
import app.recalliq.domain.text.Terms

/**
 * "My credit card details", "HDFC card expiry": one answer per card (last 4 digits), with what
 * every source says about it merged, and the photo of the card as the source when there is one.
 */
internal object PaymentCardAnswerer {

    private val i = RegexOption.IGNORE_CASE
    private val ASKS = Regex(
        """credit\s*card|debit\s*card|atm\s*card|\bcards?\b.*\b(?:details|expir\w*|valid|ending|number|last)\b|""" +
            """\b(?:my|all)\s+cards?\b|valid\s*thru|\b(?:visa|master\s?card|rupay|amex)\b""",
        i,
    )
    /** Questions about another card type, which [DocumentTypes] answers. */
    private val OTHER_CARDS = Regex("""aadh?a?a?r|\bpan\b|voter|ration|health|driving|licen[cs]e|\bid card|abha|ayushman|insurance|\bepic\b""", i)
    private val EXPIRY = Regex("""expir|valid|renew""", i)

    /** "from the card photo and 3 statements". */
    private fun sources(items: List<MemoryItem>): String {
        val distinct = items.distinctBy { it.id }
        val photos = distinct.count { it.kind == ItemKind.ID }
        val others = distinct.size - photos
        val parts = listOfNotNull(
            "the card photo".takeIf { photos == 1 }, "$photos card photos".takeIf { photos > 1 },
            "1 statement or message".takeIf { others == 1 }, "$others statements or messages".takeIf { others > 1 },
        )
        return "from " + parts.joinToString(" and ")
    }

    fun asks(query: String) = ASKS.containsMatchIn(query) && !OTHER_CARDS.containsMatchIn(query)

    private class Card(val last4: String) {
        val items = mutableListOf<MemoryItem>()
        val details = linkedMapOf<String, String>()
        var holder: String? = null
    }

    fun answer(query: String, hits: List<Hit>): Answer? {
        if (!asks(query)) return null
        val cards = linkedMapOf<String, Card>()
        // Strongest hits first, so a card photo that matches the question names the card.
        for (hit in hits.sortedByDescending { it.item.kind == ItemKind.ID }) {
            val facts = hit.item.facts
            for (last4 in facts.filter { it.key == PaymentCards.LAST4 }) {
                val card = cards.getOrPut(last4.value) { Card(last4.value) }
                card.items += hit.item
                card.holder = card.holder ?: last4.holder
                facts.filter { it.key in PaymentCards.KEYS && it.key != PaymentCards.LAST4 }.forEach { card.details.putIfAbsent(it.key, it.value) }
            }
        }
        val words = Terms.words(query)
        val issuerAsked = cards.values.mapNotNull { it.details[PaymentCards.ISSUER] }.distinct()
            .filter { issuer -> Terms.words(issuer).any { w -> words.any { Terms.similar(it, w) || it == w } } }
        val typeAsked = when {
            Regex("""credit""", i).containsMatchIn(query) -> "Credit card"
            Regex("""debit|atm""", i).containsMatchIn(query) -> "Debit card"
            else -> null
        }
        val matching = cards.values.filter { c ->
            (issuerAsked.isEmpty() || c.details[PaymentCards.ISSUER] in issuerAsked) &&
                (typeAsked == null || c.details[PaymentCards.TYPE].let { it == null || it == typeAsked })
        }
        if (matching.isEmpty()) return if (cards.isEmpty()) Answer.NotFound else null
        val wantsExpiry = EXPIRY.containsMatchIn(query)
        val answers = matching.map { c ->
            val item = c.items.firstOrNull { it.kind == ItemKind.ID } ?: c.items.maxBy { it.savedAt }
            val name = listOfNotNull(c.details[PaymentCards.ISSUER], c.details[PaymentCards.TYPE]?.lowercase() ?: "card").joinToString(" ")
            val about = listOfNotNull(
                c.details[PaymentCards.NETWORK], c.details[PaymentCards.VARIANT],
                c.details[PaymentCards.EXPIRY]?.let { "valid thru $it" }, c.holder,
                sources(c.items),
            ).joinToString(" · ")
            val expiry = c.details[PaymentCards.EXPIRY]
            if (wantsExpiry && expiry != null) {
                Answer.Exact(expiry, "Valid thru", "${name.replaceFirstChar(Char::titlecase)} ending ${c.last4}. $about".trim(), item, direct = true)
            } else {
                Answer.Exact("•••• ${c.last4}", name.replaceFirstChar(Char::titlecase), about.ifEmpty { "Only the last 4 digits are stored." }, item, direct = true)
            }
        }
        return answers.singleOrNull() ?: Answer.Several(answers)
    }
}
