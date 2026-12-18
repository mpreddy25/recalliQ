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
        // English, Hindi, Tamil and Telugu words, in Latin and Telugu script, so mixed questions work.
        "wife" to listOf("wife", "spouse", "missus", "patni", "biwi", "bharya", "aavida", "pellam", "bhaarya", "భార్య", "ఆవిడ", "పెళ్ళాం"),
        "husband" to listOf("husband", "spouse", "pati", "bharta", "aayana", "mogudu", "భర్త", "ఆయన", "మొగుడు"),
        "son" to listOf("son", "beta", "koduku", "abbayi", "కొడుకు", "అబ్బాయి"),
        "daughter" to listOf("daughter", "beti", "kuthuru", "ammayi", "కూతురు", "అమ్మాయి"),
        "brother" to listOf("brother", "bro", "bhai", "anna", "thambi", "tammudu", "thammudu", "అన్న", "అన్నయ్య", "తమ్ముడు"),
        "sister" to listOf("sister", "sis", "didi", "akka", "behen", "chelli", "chellelu", "అక్క", "చెల్లి", "చెల్లెలు"),
        "father" to listOf("father", "dad", "daddy", "papa", "appa", "nanna", "naanna", "pitaji", "నాన్న", "నాన్నగారు"),
        "mother" to listOf("mother", "mom", "mum", "mummy", "amma", "maa", "mataji", "అమ్మ"),
    )
    private val SELF = Regex("""(?i)\b(?:my|mine|myself|me|i)\b""")

    fun relationOf(word: String): String? {
        val w = word.trim().lowercase()
        return RELATIONS.entries.firstOrNull { (key, words) -> w == key || w in words }?.key
    }

    fun rewrite(question: String, profile: Profile): Rewrite {
        var q = question
        var missing = false
        // Words the user taught come first: "chinnanna" may be a younger brother in one family, an uncle in another.
        for ((term, target) in profile.aliases) {
            val regex = Regex("""(?i)(?<![\p{L}\p{M}])(?:(?:my|naa|na|నా)\s+)?${Regex.escape(term)}(?:'s|s'|’s|\s*(?:yokka|gari|ది|గారి))?(?![\p{L}\p{M}])""")
            if (!regex.containsMatchIn(q)) continue
            q = q.replace(regex, target.removePrefix(RELATION_PREFIX).let { if (target.startsWith(RELATION_PREFIX)) "my $it" else it })
        }
        for ((relation, words) in RELATIONS) {
            // Telugu script has no \b word edges, so its words are matched between spaces or ends.
            val regex = Regex("""(?i)(?<![\p{L}\p{M}])(?:(?:my|naa|na|నా)\s+)?(?:${words.joinToString("|")})(?:'s|s'|’s|\s*(?:yokka|ది|గారి))?(?![\p{L}\p{M}])""")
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

    /** An alias that points at a relation rather than a name: "relation:brother". */
    const val RELATION_PREFIX = "relation:"

    const val TIP = "Add your name and family in Privacy → About you for better answers."
}
