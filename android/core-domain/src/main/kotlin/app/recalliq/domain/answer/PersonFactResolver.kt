package app.recalliq.domain.answer

import app.recalliq.domain.extract.DocumentTypes
import app.recalliq.domain.extract.RuleBasedFactExtractor
import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.Fact
import app.recalliq.domain.model.Hit
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.MemoryItem
import app.recalliq.domain.text.Terms

/**
 * Answers "whose number is it" questions: phone, email, Aadhaar, PAN, date of birth.
 * A number counts only when it is bound to the asked person (on their card, or next to their
 * name) or sits on the right kind of document. A name that merely appears near some other
 * number is shown as a place to look, never as the answer.
 */
internal class PersonFactResolver(private val minCoverage: Double) {

    /** [relative] is set when the person is only named as someone's father, husband or in the address. */
    private data class Candidate(val hit: Hit, val fact: Fact, val tier: Int, val nameMatches: Int, val relative: Fact? = null, val own: Boolean = false)

    /** Null when the question names no one and no document type fits; the caller then answers as before. */
    /** [document] limits answers to one document type, as in "passport expiry". */
    fun resolve(query: String, keys: List<String>, hits: List<Hit>, sentence: (Fact, MemoryItem) -> String, document: String? = null): Answer? {
        val person = Terms.words(query).filter { it !in FACT_WORDS }.distinct()
        val candidates = hits.flatMap { hit -> hit.item.facts.filter { it.key in keys }.mapNotNull { candidate(hit, it, person, document) } }
            .sortedWith(
                compareByDescending<Candidate> { it.tier }.thenByDescending { it.nameMatches }
                    .thenByDescending { keys.size - keys.indexOf(it.fact.key) }
                    .thenByDescending { it.hit.score }.thenByDescending { it.hit.item.savedAt },
            )
            .distinctBy { normalise(it.fact.value) }
        val cardQuestion = keys.all { it in DocumentTypes.CARD_KEYS }
        val missing = missingTitle(person, keys, document)
        if (candidates.isEmpty()) {
            if (person.isEmpty()) return null
            val mentions = hits.map { it.item }.filter { mentions(it, person) }.take(MAX_MENTIONS)
            // For a card, say which card is missing and show the closest items instead of nothing.
            if (cardQuestion) return Answer.Mentions(mentions.ifEmpty { closest(hits) }, missing)
            return if (mentions.isEmpty()) Answer.NotFound else Answer.Mentions(mentions)
        }
        val ownCardFound = candidates.any { it.own && it.tier >= 0 }
        fun exact(c: Candidate): Answer.Exact {
            val ownTitle = DocumentTypes.ownerTitles(c.fact.key)?.firstOrNull()
            // Read from another document because their own card is not on the phone: say so plainly.
            if (cardQuestion && c.relative == null && !c.own && !ownCardFound && ownTitle != null && person.isNotEmpty()) {
                val who = person.joinToString(" ") { it.replaceFirstChar(Char::titlecase) }
                return Answer.Exact(
                    c.fact.value, "${c.fact.label}, from ${c.hit.item.title.lowercase().let { if (c.hit.item.kind == ItemKind.ID) it else "a document" }}",
                    "No $ownTitle of $who was found on this phone; this number is written in another document.", c.hit.item, direct = true,
                )
            }
            return Answer.Exact(c.fact.value, c.fact.label, c.relative?.let { relativeSentence(it, c.fact, c.hit.item) } ?: sentence(c.fact, c.hit.item), c.hit.item, direct = true)
        }
        val own = candidates.filter { it.tier >= 0 || person.isEmpty() }
        // Named only as a relative everywhere: that is someone else's number, so show where the name appears.
        if (own.isEmpty()) return Answer.Mentions(candidates.map { it.hit.item }.distinctBy { it.id }.take(MAX_MENTIONS), missing.takeIf { cardQuestion })
        if (PLURAL.containsMatchIn(query) && own.size > 1) return Answer.Several(own.map(::exact))
        // "My PAN" with no name to go by and cards of several people: show each card, never guess whose.
        if (person.isEmpty() && cardQuestion && own.mapNotNull { it.fact.holder?.lowercase() }.distinct().size > 1) return Answer.Several(own.map(::exact))
        val best = candidates.first()
        val tied = candidates.getOrNull(1)?.let { it.tier == best.tier && it.nameMatches == best.nameMatches } == true
        return Answer.Best(exact(best), candidates.drop(1).take(MAX_OTHERS).map(::exact), ambiguous = tied)
    }

    /**
     * Tiers: 30 bound to the person on their own card of the asked type, 25 that card with the name but no
     * holder read, 20 bound to the person in another document, 10 another ID document carrying the name,
     * or the asked card when no name is given. Below 0: the person is only a relative there.
     */
    private fun candidate(hit: Hit, fact: Fact, person: List<String>, document: String?): Candidate? {
        val item = hit.item
        val card = fact.key in DocumentTypes.CARD_KEYS
        val isId = item.kind == ItemKind.ID
        val ownType = if (card) isId && DocumentTypes.ownerTitles(fact.key).let { it == null || item.title in it } else item.kind == ItemKind.CONTACT
        if (document != null && item.title != document) return null
        if (person.isEmpty()) {
            // A card number asked with no name comes only from that card: an offer letter quoting someone's PAN is not one.
            if (card) return if (ownType) Candidate(hit, fact, 10, 0, own = true) else null
            return if (hit.coverage >= minCoverage || ownType) Candidate(hit, fact, if (ownType) 10 else 0, 0, own = ownType) else null
        }
        val holderWords = fact.holder?.let(Terms::words).orEmpty()
        // "Pradeep Kumar": a holder sharing only the surname is another person.
        val givenName = person.size < 2 || holderWords.any { Terms.similar(person.first(), it) }
        val matches = if (givenName) person.count { p -> holderWords.any { Terms.similar(p, it) } } else 0
        // "Pradeep Kumar" on Rahul Kumar's card: the father's name matches better than the shared surname.
        val asRelative = if (isId) relativeFact(item, person) else null
        val relativeMatches = asRelative?.let { r -> person.count { p -> Terms.words(r.value).any { Terms.similar(p, it) } } } ?: 0
        return when {
            matches > 0 && relativeMatches > matches && isId -> Candidate(hit, fact, -10, 0, asRelative)
            matches > 0 -> Candidate(hit, fact, if (ownType) 30 else 20, matches, own = ownType)
            // A card whose holder could not be read, but which carries the name outside any father or address line.
            card && isId && fact.holder == null && mentions(DocumentTypes.holderText(item.text), person) ->
                Candidate(hit, fact, if (ownType) 25 else 10, 0, own = ownType)
            // The person is this card holder's father, husband or care-of: kept last, never the answer.
            card && isId -> asRelative?.let { Candidate(hit, fact, -10, 0, it) }
            else -> null
        }
    }

    private fun relativeFact(item: MemoryItem, person: List<String>): Fact? {
        item.facts.firstOrNull { f -> f.key == RuleBasedFactExtractor.RELATIVE && Terms.words(f.value).any { w -> person.any { Terms.similar(it, w) } } }
            ?.let { return it }
        return if (mentions(item.text, person)) Fact(RuleBasedFactExtractor.RELATIVE, "Address", person.joinToString(" ")) else null
    }

    private fun relativeSentence(relative: Fact, fact: Fact, item: MemoryItem): String {
        val whose = fact.holder?.let { "It is $it's ${fact.label.lowercase()}." } ?: "It belongs to someone else."
        val noun = DocumentTypes.byTitle(item.title)?.noun ?: "card"
        val name = relative.value.split(' ').joinToString(" ") { w -> w.lowercase().replaceFirstChar(Char::titlecase) }
        val role = when (relative.label) {
            "Care of", "Address" -> "appears in the address on this $noun"
            "Nominee", "Policyholder" -> "is the ${relative.label.lowercase()} on this $noun"
            else -> "appears as ${relative.label.lowercase()} on this $noun"
        }
        return "$name $role. $whose"
    }

    private fun closest(hits: List<Hit>) = hits.sortedByDescending { it.item.kind == ItemKind.ID }.map { it.item }.take(MAX_MENTIONS)

    /** "Couldn't find Pradeep Kumar's PAN card". */
    private fun missingTitle(person: List<String>, keys: List<String>, document: String?): String {
        val what = document ?: when (val key = keys.firstOrNull()) {
            "aadhaar" -> "Aadhaar card"
            "dob" -> "date of birth"
            "phone" -> "phone number"
            "email" -> "email"
            else -> DocumentTypes.ALL.firstOrNull { t -> t.fields.any { it.key == key } }?.title ?: "card"
        }
        val who = person.joinToString(" ") { it.replaceFirstChar(Char::titlecase) }
        return if (who.isEmpty()) "Couldn't find that $what" else "Couldn't find $who's $what"
    }

    private fun mentions(item: MemoryItem, person: List<String>) = mentions("${item.title} ${item.text}", person)

    private fun mentions(text: String, person: List<String>): Boolean {
        val words = Terms.words(text)
        return person.any { p -> words.any { Terms.similar(p, it) } }
    }

    private fun normalise(value: String) = value.filter(Char::isLetterOrDigit).lowercase().takeLast(10)

    private companion object {
        const val MAX_OTHERS = 2
        const val MAX_MENTIONS = 3
        val PLURAL = Regex("""\ball\b|\bnumbers\b|\blist\b|\bevery\b""", RegexOption.IGNORE_CASE)

        /** Words that say which fact is asked, not whose. */
        val FACT_WORDS = setOf(
            "phone", "mobile", "cell", "contact", "call", "whatsapp", "email", "mail", "id", "card", "birth", "dob", "birthday",
            "date", "born", "aadhaar", "aadhar", "adhaar", "adhar", "uid", "pan", "permanent", "account", "numbers", "all", "list",
            "every", "digits", "ph", "tel",
        ) + DocumentTypes.ASK_WORDS
    }
}
