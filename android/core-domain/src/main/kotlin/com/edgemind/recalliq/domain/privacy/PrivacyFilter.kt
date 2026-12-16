package com.edgemind.recalliq.domain.privacy

/**
 * Fail-closed privacy rules applied before anything is stored:
 * OTP messages are never indexed, and ID / card numbers are masked to their last 4 digits.
 */
object PrivacyFilter {
    private val i = RegexOption.IGNORE_CASE
    private val OTP_WORDS = Regex("""\b(otp|one[- ]time (password|passcode|pin)|verification code|security code|login code)\b""", i)
    private val SHORT_CODE = Regex("""(?<![\d₹.,])\d{4,8}(?![\d,])""")
    private val AADHAAR_SPACED = Regex("""\b([2-9]\d{3})[\s-](\d{4})[\s-](\d{4})\b""")
    private val AADHAAR_PLAIN = Regex("""\b[2-9]\d{11}\b""")
    private val AADHAAR_WORD = Regex("""aadha?ar|\buid\b|\bvid\b""", i)
    private val PAN = Regex("""\b([A-Z]{3}[ABCFGHLJPT][A-Z])(\d{4})([A-Z])\b""")
    private val CARD = Regex("""\b\d(?:[ -]?\d){12,18}\b""")

    /** True for one-time-password messages. They are useless later and dangerous to keep. */
    fun isOtp(text: String): Boolean = OTP_WORDS.containsMatchIn(text) && SHORT_CODE.containsMatchIn(text)

    /** Masks Aadhaar, PAN and card numbers, keeping the last 4 characters so items stay recognisable. */
    fun mask(text: String): String {
        var out = text.replace(AADHAAR_SPACED) { m ->
            val digits = m.value.filter(Char::isDigit)
            if (verhoeffValid(digits)) "XXXX XXXX ${digits.takeLast(4)}" else m.value
        }
        if (AADHAAR_WORD.containsMatchIn(out)) {
            out = out.replace(AADHAAR_PLAIN) { m -> if (verhoeffValid(m.value)) "XXXX XXXX ${m.value.takeLast(4)}" else m.value }
        }
        out = out.replace(PAN) { m -> "XXXXX${m.groupValues[2]}${m.groupValues[3]}" }
        out = out.replace(CARD) { m ->
            val digits = m.value.filter(Char::isDigit)
            if (digits.length in 13..19 && luhnValid(digits)) "XXXX XXXX XXXX ${digits.takeLast(4)}" else m.value
        }
        return out
    }

    fun luhnValid(digits: String): Boolean {
        var sum = 0
        digits.reversed().forEachIndexed { idx, c ->
            var d = c - '0'
            if (idx % 2 == 1) { d *= 2; if (d > 9) d -= 9 }
            sum += d
        }
        return sum % 10 == 0
    }

    private val D = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9), intArrayOf(1, 2, 3, 4, 0, 6, 7, 8, 9, 5),
        intArrayOf(2, 3, 4, 0, 1, 7, 8, 9, 5, 6), intArrayOf(3, 4, 0, 1, 2, 8, 9, 5, 6, 7),
        intArrayOf(4, 0, 1, 2, 3, 9, 5, 6, 7, 8), intArrayOf(5, 9, 8, 7, 6, 0, 4, 3, 2, 1),
        intArrayOf(6, 5, 9, 8, 7, 1, 0, 4, 3, 2), intArrayOf(7, 6, 5, 9, 8, 2, 1, 0, 4, 3),
        intArrayOf(8, 7, 6, 5, 9, 3, 2, 1, 0, 4), intArrayOf(9, 8, 7, 6, 5, 4, 3, 2, 1, 0),
    )
    private val P = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9), intArrayOf(1, 5, 7, 6, 2, 8, 3, 0, 9, 4),
        intArrayOf(5, 8, 0, 3, 7, 9, 6, 1, 4, 2), intArrayOf(8, 9, 1, 6, 0, 4, 3, 5, 2, 7),
        intArrayOf(9, 4, 5, 3, 1, 2, 6, 8, 7, 0), intArrayOf(4, 2, 8, 6, 5, 7, 3, 9, 0, 1),
        intArrayOf(2, 7, 9, 3, 8, 0, 6, 4, 1, 5), intArrayOf(7, 0, 4, 6, 9, 1, 3, 2, 5, 8),
    )

    /** Aadhaar numbers carry a Verhoeff check digit, which separates them from other 12-digit numbers. */
    fun verhoeffValid(digits: String): Boolean {
        var c = 0
        digits.reversed().forEachIndexed { idx, ch -> c = D[c][P[idx % 8][ch - '0']] }
        return c == 0
    }
}
