package app.recalliq.domain.answer

import app.recalliq.domain.extract.Bills
import app.recalliq.domain.extract.DocumentTypes
import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.Choice
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.Profile
import app.recalliq.domain.text.Terms

/**
 * Friendlier answers: when the answers belong to different people, accounts or connections, ask which
 * one is meant instead of guessing; and remember what the user picked for that kind of question.
 */
object FollowUp {
    /** Picked this many times, a choice becomes the default for that kind of question. */
    const val DEFAULT_AFTER = 2
    private const val MAX_CHOICES = 5

    private val STOP = setOf(
        "what", "whats", "is", "the", "my", "me", "i", "a", "an", "of", "for", "when", "where", "which", "show", "tell", "give", "find",
        "please", "pls", "number", "no", "details", "do", "does", "have", "am", "are", "was", "to", "in", "on", "s", "naa", "na", "cheppu",
    )

    /** "When is my electricity bill due?" → "bill due electricity". Names stay, so each person has their own. */
    fun topic(question: String): String =
        Terms.words(question).map { it.lowercase() }.filter { it !in STOP && it.length > 1 }.distinct().sorted().joinToString(" ")

    /** Who or what tells the answers apart: the holder, else the account and biller. Null when nothing does. */
    fun label(a: Answer.Exact): String? {
        val item = a.item
        val f = item.facts
        f.firstOrNull { it.value == a.value && it.holder != null }?.holder?.let { return name(it) }
        if (item.kind == ItemKind.ID) f.firstOrNull { it.key == "person" }?.value?.let { return name(it) }
        f.firstOrNull { it.key == Bills.ACCOUNT }?.value?.let { acc ->
            return listOfNotNull(acc, f.firstOrNull { it.key == "person" }?.value?.let(::name), f.firstOrNull { it.key == Bills.BILLER }?.value).joinToString(" · ")
        }
        if (item.kind == ItemKind.CONTACT) return item.title.takeIf { it.isNotBlank() }
        return null
    }

    private fun name(s: String) = s.split(' ').filter { it.isNotBlank() }.joinToString(" ") { w -> w.lowercase().replaceFirstChar(Char::titlecase) }

    private fun question(a: Answer.Exact, query: String): String {
        val bill = BillTracker.typeIn(query)
        return when {
            a.item.facts.any { it.key == Bills.ACCOUNT } -> "Which ${bill?.lowercase()?.let { "$it " } ?: ""}${if (bill == "Credit card") "card" else "connection"}?"
            a.item.kind == ItemKind.ID -> "Whose ${DocumentTypes.byTitle(a.item.title)?.noun ?: a.label.substringBefore(" ·")}?"
            a.item.kind == ItemKind.CONTACT -> "Which person?"
            else -> "Which one do you mean?"
        }
    }

    /**
     * [answer] with several answers for different people or accounts becomes a question, unless the user
     * has picked one of them for this [topic] often enough: then that one comes first, still changeable.
     */
    fun apply(answer: Answer, query: String, topic: String, profile: Profile, resolved: String = query): Answer {
        val all = when (answer) {
            is Answer.Several -> answer.answers
            is Answer.Best -> listOf(answer.best) + answer.others
            else -> return answer
        }
        val pick = profile.picks[topic]
        // "Not right?" picked a particular item for this question: it leads from now on.
        if (pick != null && pick.key.startsWith("item:")) {
            val chosen = all.firstOrNull { "item:${it.item.id}" == pick.key }
            if (chosen != null) return Answer.Best(chosen, all.filter { it !== chosen }, ambiguous = false)
        }
        val labelled = all.map { it to label(it) }
        var choices = labelled.filter { it.second != null }.distinctBy { it.second!!.lowercase() }.take(MAX_CHOICES)
            .map { (a, l) -> Choice(l!!, a) }
        // The question names someone ("Pradeep's health card"): only choices for that person count.
        val asked = Terms.words(resolved).map { it.lowercase() }.filter { it.length > 2 }.toSet()
        val named = choices.filter { c -> Terms.words(c.label).any { it.lowercase() in asked } }
        if (named.size == 1) return answer
        if (named.size > 1) choices = named
        // Same person or account everywhere (duplicates), or nothing to tell them apart: no question.
        if (choices.size < 2 || (answer is Answer.Best && !answer.ambiguous && labelled.first().second == labelled.getOrNull(1)?.second)) return answer
        if (answer is Answer.Best && !answer.ambiguous) return answer
        val preselected = pick?.takeIf { it.count >= DEFAULT_AFTER }?.let { p -> choices.indexOfFirst { it.label == p.key }.takeIf { it >= 0 } }
        return Answer.Choose(question(choices.first().answer, query), choices, topic, preselected)
    }

    /** The profile after the user picked [key] for [topic]. */
    fun picked(profile: Profile, topic: String, key: String): Profile {
        val before = profile.picks[topic]
        val count = if (before?.key == key) before.count + 1 else 1
        return profile.copy(picks = profile.picks + (topic to app.recalliq.domain.model.Pick(key, count)))
    }

    // Who is "chinnanna"?

    private val PERSON_FACT = Regex("""(?i)(?:\bmy|\bnaa|\bna|నా)\s+([\p{L}\p{M}]{3,20})(?:'s|’s|s'|\s*(?:yokka|gari|ది|గారి))?\s+(?:phone|mobile|number|contact|whatsapp|email|e-mail|pan|aadha?ar|birthday|address|voter|passport|driving|licen[cs]e)""")
    private val NOT_PEOPLE = setOf(
        "own", "new", "old", "home", "house", "office", "work", "card", "credit", "debit", "bank", "account", "pan", "aadhaar", "aadhar", "voter",
        "ration", "gas", "electricity", "consumer", "policy", "vehicle", "car", "bike", "flight", "ticket", "booking", "order", "phone", "mobile",
        "personal", "alternate", "second", "other", "contact", "emergency", "company", "business", "registered", "current", "permanent", "email",
    )

    /** The word for a person the question uses that is neither a known relation, a saved alias nor a known name. */
    fun unknownPerson(question: String, profile: Profile, knownNames: (String) -> Boolean): String? {
        val term = PERSON_FACT.find(question)?.groupValues?.get(1)?.lowercase() ?: return null
        if (term in NOT_PEOPLE || term in profile.aliases || PeopleInQuestion.relationOf(term) != null) return null
        if (profile.family.any { f -> f.relation.equals(term, true) || Terms.words(f.name).any { it.equals(term, true) } }) return null
        if (profile.name.split(' ').any { it.equals(term, true) }) return null
        return term.takeUnless(knownNames)
    }
}
