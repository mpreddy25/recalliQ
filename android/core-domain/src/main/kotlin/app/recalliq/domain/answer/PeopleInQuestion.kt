package app.recalliq.domain.answer

import app.recalliq.domain.model.Profile

/**
 * Puts names in place of "my", "me" and relation words, from the user's About you entries:
 * "my wife's PAN" becomes "Lakshmi Devi PAN". Without an entry the words stay as they are.
 */
object PeopleInQuestion {

    data class Rewrite(val query: String, val missingProfile: Boolean)

    /** Relation words people use, by the relation they mean. */
    private val RELATIONS: Map<String, List<String>> = mapOf(
        "wife" to listOf("wife", "spouse", "missus", "patni", "biwi"),
        "husband" to listOf("husband", "spouse", "pati"),
        "son" to listOf("son"),
        "daughter" to listOf("daughter"),
        "brother" to listOf("brother", "bro", "bhai", "anna", "thambi"),
        "sister" to listOf("sister", "sis", "didi", "akka", "behen"),
        "father" to listOf("father", "dad", "daddy", "papa", "appa", "nanna", "pitaji"),
        "mother" to listOf("mother", "mom", "mum", "mummy", "amma", "maa", "mataji"),
    )
    private val SELF = Regex("""(?i)\b(?:my|mine|myself|me|i)\b""")

    fun relationOf(word: String): String? {
        val w = word.trim().lowercase()
        return RELATIONS.entries.firstOrNull { (key, words) -> w == key || w in words }?.key
    }

    fun rewrite(question: String, profile: Profile): Rewrite {
        var q = question
        var missing = false
        for ((relation, words) in RELATIONS) {
            val regex = Regex("""(?i)\b(?:my\s+)?(?:${words.joinToString("|")})(?:'s|s'|’s)?\b""")
            if (!regex.containsMatchIn(q)) continue
            val member = profile.family.firstOrNull { relationOf(it.relation) == relation && it.name.isNotBlank() }
            if (member != null) q = q.replace(regex, member.name.trim()) else missing = true
        }
        if (SELF.containsMatchIn(q)) {
            if (profile.name.isNotBlank()) q = q.replace(Regex("""(?i)\b(?:my|mine|myself|me|i)\b(?:'s)?"""), profile.name.trim())
            else missing = true
        }
        return Rewrite(q, missing)
    }

    const val TIP = "Add your name and family in Privacy → About you for better answers."
}
