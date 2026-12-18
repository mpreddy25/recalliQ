package app.recalliq.domain.text

/**
 * Telugu and Devanagari script to Latin letters, for names: "రవి" → "ravi", "प्रदीप" → "pradeep".
 * Simple and phonetic; enough to match a contact saved in English. Other scripts are returned as they are.
 */
object Transliterate {
    private val TELUGU_CONSONANTS = mapOf(
        'క' to "k", 'ఖ' to "kh", 'గ' to "g", 'ఘ' to "gh", 'ఙ' to "n", 'చ' to "ch", 'ఛ' to "chh", 'జ' to "j", 'ఝ' to "jh", 'ఞ' to "n",
        'ట' to "t", 'ఠ' to "th", 'డ' to "d", 'ఢ' to "dh", 'ణ' to "n", 'త' to "t", 'థ' to "th", 'ద' to "d", 'ధ' to "dh", 'న' to "n",
        'ప' to "p", 'ఫ' to "ph", 'బ' to "b", 'భ' to "bh", 'మ' to "m", 'య' to "y", 'ర' to "r", 'ల' to "l", 'వ' to "v", 'శ' to "sh",
        'ష' to "sh", 'స' to "s", 'హ' to "h", 'ళ' to "l", 'ఱ' to "r",
    )
    private val TELUGU_VOWELS = mapOf(
        'అ' to "a", 'ఆ' to "aa", 'ఇ' to "i", 'ఈ' to "ee", 'ఉ' to "u", 'ఊ' to "oo", 'ఋ' to "ru", 'ఎ' to "e", 'ఏ' to "e", 'ఐ' to "ai",
        'ఒ' to "o", 'ఓ' to "o", 'ఔ' to "au",
    )
    private val TELUGU_SIGNS = mapOf(
        'ా' to "aa", 'ి' to "i", 'ీ' to "ee", 'ు' to "u", 'ూ' to "oo", 'ృ' to "ru", 'ె' to "e", 'ే' to "e", 'ై' to "ai", 'ొ' to "o", 'ో' to "o", 'ౌ' to "au",
    )
    private const val TELUGU_VIRAMA = '్'
    private val DEVA_CONSONANTS = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ट' to "t", 'ठ' to "th",
        'ड' to "d", 'ढ' to "dh", 'ण' to "n", 'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n", 'प' to "p", 'फ' to "ph",
        'ब' to "b", 'भ' to "bh", 'म' to "m", 'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h",
    )
    private val DEVA_VOWELS = mapOf('अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo", 'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au")
    private val DEVA_SIGNS = mapOf('ा' to "aa", 'ि' to "i", 'ी' to "ee", 'ु' to "u", 'ू' to "oo", 'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au")
    private const val DEVA_VIRAMA = '्'

    fun toLatin(word: String): String {
        val telugu = word.any { it.code in 0x0C00..0x0C7F }
        val deva = word.any { it.code in 0x0900..0x097F }
        if (!telugu && !deva) return word
        val consonants = if (telugu) TELUGU_CONSONANTS else DEVA_CONSONANTS
        val vowels = if (telugu) TELUGU_VOWELS else DEVA_VOWELS
        val signs = if (telugu) TELUGU_SIGNS else DEVA_SIGNS
        val virama = if (telugu) TELUGU_VIRAMA else DEVA_VIRAMA
        val out = StringBuilder()
        var i = 0
        while (i < word.length) {
            val c = word[i]
            val next = word.getOrNull(i + 1)
            when {
                c in consonants -> {
                    out.append(consonants[c])
                    when {
                        next == virama -> i++
                        next != null && next in signs -> { out.append(signs[next]); i++ }
                        // Hindi drops the last "a": "प्रदीप" is "pradeep", not "pradeepa".
                        deva && (next == null || next !in signs && next !in consonants) -> Unit
                        deva && i == word.lastIndex -> Unit
                        else -> if (!(deva && next == null)) out.append('a')
                    }
                }
                c in vowels -> out.append(vowels[c])
                c == 'ం' || c == 'ं' || c == 'ँ' -> out.append('n')
                c == 'ః' || c == 'ः' -> out.append('h')
                else -> if (c.code !in 0x0900..0x0DFF) out.append(c)
            }
            i++
        }
        var s = out.toString()
        // Telugu names end in "u" or "a" only when written so; Hindi words lose a trailing "a".
        if (deva && s.endsWith("a") && !word.endsWith("ा")) s = s.dropLast(1)
        return s
    }
}
