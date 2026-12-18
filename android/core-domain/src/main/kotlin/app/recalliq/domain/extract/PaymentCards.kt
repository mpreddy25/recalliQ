package app.recalliq.domain.extract

import app.recalliq.domain.extract.RuleBasedFactExtractor.Companion.personName
import app.recalliq.domain.model.Fact

/**
 * Credit and debit cards, from a photo of the card or from statements and SMS ("card ending 4321").
 * Only the last 4 digits are ever kept: PrivacyFilter masks the card number and drops the CVV
 * before any text reaches this code.
 */
object PaymentCards {
    private val i = RegexOption.IGNORE_CASE

    const val LAST4 = "cardLast4"
    const val EXPIRY = "cardExpiry"
    const val ISSUER = "cardIssuer"
    const val NETWORK = "cardNetwork"
    const val TYPE = "cardType"
    const val VARIANT = "cardVariant"
    val KEYS = setOf(LAST4, EXPIRY, ISSUER, NETWORK, TYPE, VARIANT)

    /** Issuers by the name printed on cards and statements. */
    private val ISSUERS = listOf(
        "HDFC" to "hdfc", "ICICI" to "icici", "SBI" to "\\bsbi\\b|state bank", "Axis" to "\\baxis\\b", "Kotak" to "kotak",
        "Yes Bank" to "yes bank", "IndusInd" to "indusind", "IDFC First" to "idfc", "RBL" to "\\brbl\\b", "AU Bank" to "\\bau (?:small finance )?bank",
        "Standard Chartered" to "standard chartered", "Citi" to "\\bciti(?:bank)?\\b", "HSBC" to "hsbc", "American Express" to "american express|\\bamex\\b",
        "Bank of Baroda" to "bank of baroda|\\bbob\\b", "PNB" to "punjab national|\\bpnb\\b", "Canara" to "canara", "Union Bank" to "union bank",
        "Federal Bank" to "federal bank", "Bank of India" to "bank of india", "IDBI" to "\\bidbi\\b", "Indian Bank" to "indian bank", "DBS" to "\\bdbs\\b",
        "OneCard" to "onecard", "Amazon Pay" to "amazon pay", "Flipkart Axis" to "flipkart",
    ).map { (name, pattern) -> name to Regex(pattern, i) }
    private val NETWORKS = listOf(
        "Visa" to "\\bvisa\\b", "Mastercard" to "master\\s?card", "RuPay" to "rupay", "American Express" to "american express|\\bamex\\b",
        "Maestro" to "maestro", "Diners Club" to "diners",
    ).map { (name, pattern) -> name to Regex(pattern, i) }
    private val VARIANTS = Regex(
        """\b(platinum|gold|signature|infinite|world|titanium|classic|select|regalia|millennia|moneyback|coral|rubyx|sapphiro|""" +
            """emeralde|magnus|ace|neo|prime|elite|simplyclick|cashback|business|corporate)\b""", i,
    )
    private val CREDIT = Regex("""credit\s*card|\bcredit\b""", i)
    private val DEBIT = Regex("""debit\s*card|\bdebit\b|atm card""", i)

    /** The number as PrivacyFilter left it: "XXXX XXXX XXXX 4321". */
    private val MASKED_NUMBER = Regex("""XXXX XXXX XXXX (\d{4})""")
    /** "card ending 4321", "card no. XX4321", "Card XXXX1234" in statements and SMS. */
    private val MENTION = Regex("""\bcard\s*(?:no\.?|number)?\s*(?:ending(?:\s*(?:in|with))?|[xX*•]{2,}|ending\s*[xX*]+)\s*[:\-]?\s*[xX*•]*\s*(\d{4})\b""", i)
    private val EXPIRY_DATE = Regex("""(?:valid\s*(?:thru|through|till|upto|up to)|good\s*thru|expiry(?:\s*date)?|expires?(?:\s*end)?|exp\.?)\s*[:\-]?\s*(?:\R\s*)?(0[1-9]|1[0-2])\s*/\s*(\d{2}(?:\d{2})?)\b""", i)
    private val ANY_MMYY = Regex("""(?<![\d/])(0[1-9]|1[0-2])\s*/\s*(\d{2})(?![\d/])""")
    private val CARD_WORDS = Regex("""valid\s*(?:thru|from)|good\s*thru|credit\s*card|debit\s*card|member since|card\s*holder""", i)

    /** True for a photo or scan of the card itself. */
    fun isCard(text: String): Boolean = MASKED_NUMBER.containsMatchIn(text) &&
        (NETWORKS.any { it.second.containsMatchIn(text) } || CARD_WORDS.containsMatchIn(text)) &&
        // A statement or letter quotes the number too; the card itself is a few short lines.
        text.lines().count { it.isNotBlank() } <= MAX_CARD_LINES && !STATEMENT.containsMatchIn(text)

    fun title(text: String): String = when {
        CREDIT.containsMatchIn(text) -> "Credit card"
        DEBIT.containsMatchIn(text) -> "Debit card"
        else -> "Payment card"
    }

    fun issuerIn(text: String): String? = ISSUERS.firstOrNull { it.second.containsMatchIn(text) }?.first

    /** Card facts in [text]; empty when it names no card. */
    fun facts(text: String, lines: List<String>, card: Boolean): List<Fact> {
        // A statement quotes the masked number or "card ending 1234"; a card photo shows the masked number.
        val found = MASKED_NUMBER.findAll(text) + (if (card) emptySequence() else MENTION.findAll(text))
        val last4 = found.map { it.groupValues[1] }.distinct().toList()
        // Outside cards and statements a masked 16-digit number may be anything: keep it only with card words.
        if (!card && MENTION.find(text) == null && !CARD_CONTEXT.containsMatchIn(text)) return emptyList()
        if (last4.isEmpty()) return emptyList()
        val holder = if (card) holder(lines) else null
        val shared = buildList {
            issuerIn(text)?.let { add(Fact(ISSUER, "Bank", it)) }
            NETWORKS.firstOrNull { it.second.containsMatchIn(text) }?.first?.let { add(Fact(NETWORK, "Network", it)) }
            when {
                CREDIT.containsMatchIn(text) -> add(Fact(TYPE, "Type", "Credit card"))
                DEBIT.containsMatchIn(text) -> add(Fact(TYPE, "Type", "Debit card"))
            }
            if (card) {
                VARIANTS.find(text)?.let { m -> add(Fact(VARIANT, "Variant", m.value.lowercase().replaceFirstChar(Char::titlecase))) }
                (EXPIRY_DATE.find(text) ?: ANY_MMYY.findAll(text).lastOrNull())?.let { m ->
                    add(Fact(EXPIRY, "Valid thru", "${m.groupValues[1]}/${m.groupValues[2].takeLast(2)}", holder))
                }
            }
        }
        // A statement can list several cards; each keeps the shared details.
        return last4.take(MAX_CARDS).map { Fact(LAST4, "Card ending", it, holder) } + shared
    }

    /** The embossed name: a name line that is not the bank, network or variant. */
    private fun holder(lines: List<String>): String? = lines.firstNotNullOfOrNull { line ->
        if (ISSUERS.any { it.second.containsMatchIn(line) } || NETWORKS.any { it.second.containsMatchIn(line) } ||
            VARIANTS.containsMatchIn(line) || NOT_HOLDER.containsMatchIn(line)
        ) return@firstNotNullOfOrNull null
        personName(line)?.takeIf { it.split(' ').size >= 2 }
    }

    private val NOT_HOLDER = Regex("""(?i)\b(bank|card|valid|thru|from|member|since|customer|care|international|electronic|use|only|debit|credit)\b""")
    private const val MAX_CARDS = 4
    private const val MAX_CARD_LINES = 30
    private val CARD_CONTEXT = Regex("""credit\s*card|debit\s*card|\bcard\b|visa|master\s?card|rupay|amex""", i)
    private val STATEMENT = Regex("""statement|total amount due|minimum amount due|amount due|transaction|payment due|reward points|dear\s|credit limit|available limit|opening balance""", i)
}
