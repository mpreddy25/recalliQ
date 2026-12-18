package app.recalliq.domain.extract

import app.recalliq.domain.model.Fact
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Month
import java.time.format.TextStyle
import java.util.Locale

/**
 * Coupons and offers, from SMS, chat notifications, screenshots and PDFs: merchant, code, benefit,
 * minimum order and the last valid day. Read with rules only, so it works offline in milliseconds.
 */
object Offers {
    const val MERCHANT = "offerMerchant"
    const val CODE = "offerCode"
    const val BENEFIT = "offerBenefit"
    const val MIN_ORDER = "offerMinOrder"
    /** "2026-12-31"; "--12-31" when no year was printed; "+7d" for "valid for 7 days". Resolved by [validTill]. */
    const val EXPIRY = "offerExpiry"
    val KEYS = setOf(MERCHANT, CODE, BENEFIT, MIN_ORDER, EXPIRY)

    private val i = RegexOption.IGNORE_CASE
    private val OFFER_WORDS = Regex("""\boffers?\b|coupon|promo|cashback|discount|\d\s?%\s*off|\boff\b on|voucher|\bdeal\b|\bsale\b|free delivery|use code""", i)
    /** Messages that only look like offers: bills, payments made, account alerts. */
    private val NOT_OFFER = Regex("""debited|credited to your|payment of .* (?:is )?successful|bill (?:is )?due|statement|account balance|emi of""", i)
    private val CODE_RE = Regex("""(?i:(?:use|apply)\s+(?:the\s+)?(?:promo\s*|coupon\s*)?code|coupon(?:\s*code)?|promo\s*code|voucher\s*code|\bcode)\s*(?i:is|:|-|=)?\s*['"“]?([A-Z0-9][A-Z0-9-]{3,19})\b""")
    private val BENEFITS = listOf(
        Regex("""((?:flat\s*)?(?:₹|rs\.?\s?|inr\s?)\s?\d[\d,]*\s*(?:/-\s*)?(?:off|discount|cashback|instant discount))""", i),
        Regex("""((?:flat\s*|upto\s*|up to\s*)?\d{1,2}\s?%\s*(?:off|discount|cashback)(?:\s*(?:up\s?to|upto)\s*(?:₹|rs\.?\s?)\s?\d[\d,]*)?)""", i),
        Regex("""(cashback\s*(?:of\s*)?(?:up\s?to\s*)?(?:₹|rs\.?\s?)\s?\d[\d,]*)""", i),
        Regex("""(free delivery|free shipping|buy\s*1\s*get\s*1(?:\s*free)?|bogo)""", i),
    )
    private val MIN_ORDER_RE = Regex("""min(?:imum)?\.?\s*(?:order|purchase|txn|transaction|spend|cart)(?:\s*value)?\s*(?:of|:)?\s*(?:₹|rs\.?\s?|inr\s?)\s?(\d[\d,]*)""", i)
    private const val MONTHS = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?|aug(?:ust)?|sep(?:t|tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
    private val UNTIL = """(?:valid\s*(?:till|until|upto|up to|thru|through|by|before)|expires?\s*(?:on|by)?|expiring\s*(?:on)?|use\s*(?:it\s*)?(?:by|before)|offer\s*ends?\s*(?:on)?|ends?\s*on|last\s*date|till|until|before)\s*[:\-]?\s*"""
    private val DATE_NUMERIC = Regex("""$UNTIL(\d{1,2})[/.-](\d{1,2})[/.-](\d{2,4})""", i)
    private val DATE_ISO = Regex("""$UNTIL(\d{4})-(\d{2})-(\d{2})""", i)
    private val DATE_DAY_MONTH = Regex("""$UNTIL(\d{1,2})(?:st|nd|rd|th)?\s*($MONTHS)[a-z]*[,'\s]*(\d{2,4})?""", i)
    private val DATE_MONTH_DAY = Regex("""$UNTIL($MONTHS)[a-z]*\s*(\d{1,2})(?:st|nd|rd|th)?(?:,?\s*(\d{4}))?""", i)
    private val VALID_FOR = Regex("""valid\s*(?:for|only for)\s*(?:the\s*next\s*)?(\d{1,3})\s*(day|hour)s?""", i)
    private val TODAY = Regex("""valid\s*(?:only\s*)?(?:for\s*)?today|today only|ends tonight|ends today""", i)

    private val MERCHANTS = listOf(
        "Swiggy Instamart", "Swiggy", "Zomato", "Blinkit", "Zepto", "BigBasket", "Amazon", "Flipkart", "Myntra", "Ajio", "Nykaa", "Meesho",
        "Tata Neu", "Tata CLiQ", "Croma", "Reliance Digital", "JioMart", "Lenskart", "FirstCry", "Licious", "Dunzo", "Uber", "Ola", "Rapido",
        "PhonePe", "Paytm", "Google Pay", "GPay", "CRED", "MobiKwik", "Amazon Pay", "Domino's", "Dominos", "McDonald's", "KFC", "Pizza Hut",
        "Burger King", "Starbucks", "MakeMyTrip", "Goibibo", "Cleartrip", "EaseMyTrip", "IRCTC", "redBus", "BookMyShow", "PVR", "INOX",
        "Airtel", "Jio", "Vodafone Idea", "Decathlon", "Pharmeasy", "1mg", "Netmeds", "Apollo", "Urban Company", "Bajaj Finserv",
        "HDFC Bank", "ICICI Bank", "SBI Card", "Axis Bank", "Kotak", "IDFC First", "Yes Bank", "AU Bank", "OneCard",
    ).sortedByDescending { it.length }
    private val MERCHANT_RES = MERCHANTS.associateWith { Regex("""(?<![A-Za-z])${Regex.escape(it).replace("\\ ", "\\s*")}(?![A-Za-z])""", i) }
    /** "SMS from VM-SWIGGY" or "AX-AMAZON-S": the brand in the sender id. */
    private val SENDER = Regex("""SMS from [A-Z]{2}-([A-Z0-9]{3,9})""")

    fun isOffer(text: String): Boolean =
        OFFER_WORDS.containsMatchIn(text) && !NOT_OFFER.containsMatchIn(text) &&
            (CODE_RE.containsMatchIn(text) || BENEFITS.any { it.containsMatchIn(text) })

    fun merchantIn(text: String): String? = MERCHANT_RES.entries.firstOrNull { it.value.containsMatchIn(text) }?.key
        ?.let { if (it == "Dominos") "Domino's" else if (it == "GPay") "Google Pay" else it }
        ?: SENDER.find(text)?.groupValues?.get(1)?.lowercase()?.replaceFirstChar(Char::titlecase)

    fun facts(text: String, fallbackMerchant: String?): List<Fact> {
        if (!isOffer(text)) return emptyList()
        val out = mutableListOf<Fact>()
        (merchantIn(text) ?: fallbackMerchant)?.let { out += Fact(MERCHANT, "Merchant", it.take(40)) }
        CODE_RE.findAll(text).map { it.groupValues[1].trimEnd('-') }
            .firstOrNull { c -> c.any(Char::isLetter) && c !in NOT_CODES }
            ?.let { out += Fact(CODE, "Coupon code", it) }
        BENEFITS.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1) }?.let { out += Fact(BENEFIT, "Offer", tidy(it)) }
        MIN_ORDER_RE.find(text)?.let { out += Fact(MIN_ORDER, "Minimum order", "₹" + it.groupValues[1]) }
        expiry(text)?.let { out += Fact(EXPIRY, "Valid till", it) }
        return out
    }

    private val NOT_CODES = setOf("HTTPS", "HTTP", "WWW", "VALID", "TERMS", "APPLY", "OFFER", "STOP", "SMS")

    private fun tidy(s: String) = s.replace(Regex("""\s+"""), " ").replace(Regex("""(?i)\brs\.?\s?|inr\s?"""), "₹").trim()

    private fun expiry(text: String): String? {
        DATE_ISO.find(text)?.let { m -> return iso(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
        DATE_NUMERIC.find(text)?.let { m ->
            val y = m.groupValues[3].let { if (it.length == 2) 2000 + it.toInt() else it.toInt() }
            return iso(y, m.groupValues[2].toInt(), m.groupValues[1].toInt())
        }
        DATE_DAY_MONTH.find(text)?.let { m -> return withMonth(m.groupValues[2], m.groupValues[1].toInt(), m.groupValues[3]) }
        DATE_MONTH_DAY.find(text)?.let { m -> return withMonth(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3]) }
        VALID_FOR.find(text)?.let { m ->
            val n = m.groupValues[1].toInt()
            return "+${if (m.groupValues[2].lowercase() == "hour") (n + 23) / 24 else n}d"
        }
        if (TODAY.containsMatchIn(text)) return "+0d"
        return null
    }

    private fun withMonth(name: String, day: Int, year: String): String? {
        val month = Month.entries.firstOrNull { name.lowercase().startsWith(it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH).lowercase()) } ?: return null
        if (year.isBlank()) return "--%02d-%02d".format(month.value, day).takeIf { day in 1..31 }
        val y = if (year.length == 2) 2000 + year.toInt() else year.toInt()
        return iso(y, month.value, day)
    }

    private fun iso(y: Int, m: Int, d: Int) = runCatching { LocalDate.of(y, m, d).toString() }.getOrNull()

    /** The last valid day, using the day the offer was saved for "valid for 7 days" or a date with no year. */
    fun validTill(value: String, savedAt: String): LocalDate? {
        val saved = runCatching { LocalDateTime.parse(savedAt).toLocalDate() }.getOrElse { runCatching { LocalDate.parse(savedAt.take(10)) }.getOrNull() }
        return when {
            value.startsWith("+") && value.endsWith("d") -> saved?.plusDays(value.drop(1).dropLast(1).toLongOrNull() ?: return null)
            value.startsWith("--") -> saved?.let { s ->
                val (m, d) = value.drop(2).split('-').map(String::toInt)
                runCatching { LocalDate.of(s.year, m, d) }.getOrNull()?.let { if (it.isBefore(s.minusDays(7))) it.plusYears(1) else it }
            }
            else -> runCatching { LocalDate.parse(value) }.getOrNull()
        }
    }
}
