package app.recalliq.domain.answer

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

    private data class Candidate(val hit: Hit, val fact: Fact, val tier: Int, val nameMatches: Int)

    /** Null when the question names no one and no document type fits; the caller then answers as before. */
    fun resolve(query: String, keys: List<String>, hits: List<Hit>, sentence: (Fact, MemoryItem) -> String): Answer? {
        val person = Terms.words(query).filter { it !in FACT_WORDS }.distinct()
        val candidates = hits.flatMap { hit -> hit.item.facts.filter { it.key in keys }.mapNotNull { candidate(hit, it, keys, person) } }
            .sortedWith(
                compareByDescending<Candidate> { it.tier }.thenByDescending { it.nameMatches }
                    .thenByDescending { keys.size - keys.indexOf(it.fact.key) }
                    .thenByDescending { it.hit.score }.thenByDescending { it.hit.item.savedAt },
            )
            .distinctBy { normalise(it.fact.value) }
        if (candidates.isEmpty()) {
            if (person.isEmpty()) return null
            val mentions = hits.map { it.item }.filter { mentions(it, person) }.take(MAX_MENTIONS)
            return if (mentions.isEmpty()) Answer.NotFound else Answer.Mentions(mentions)
        }
        fun exact(c: Candidate) = Answer.Exact(c.fact.value, c.fact.label, sentence(c.fact, c.hit.item), c.hit.item, direct = true)
        if (PLURAL.containsMatchIn(query) && candidates.size > 1) return Answer.Several(candidates.map(::exact))
        val best = candidates.first()
        val tied = candidates.getOrNull(1)?.let { it.tier == best.tier && it.nameMatches == best.nameMatches } == true
        return Answer.Best(exact(best), candidates.drop(1).take(MAX_OTHERS).map(::exact), ambiguous = tied)
    }

    /** Tier 3: bound to the person on the right document. 2: bound to the person. 1: right document, no name asked. */
    private fun candidate(hit: Hit, fact: Fact, keys: List<String>, person: List<String>): Candidate? {
        val item = hit.item
        val rightDocument = when (fact.key) {
            "aadhaar", "pan", "dob" -> item.kind == ItemKind.ID
            else -> item.kind == ItemKind.CONTACT
        }
        if (person.isEmpty()) {
            return if (hit.coverage >= minCoverage || rightDocument) Candidate(hit, fact, if (rightDocument) 1 else 0, 0) else null
        }
        val holderWords = fact.holder?.let(Terms::words).orEmpty()
        val matches = person.count { p -> holderWords.any { Terms.similar(p, it) } }
        return when {
            matches > 0 -> Candidate(hit, fact, if (rightDocument) 3 else 2, matches)
            // An ID card whose holder could not be read, but which carries the name.
            item.kind == ItemKind.ID && rightDocument && fact.holder == null && mentions(item, person) -> Candidate(hit, fact, 1, 0)
            else -> null
        }
    }

    private fun mentions(item: MemoryItem, person: List<String>): Boolean {
        val words = Terms.words("${item.title} ${item.text}")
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
        )
    }
}
