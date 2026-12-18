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
    /** The bank, card or wallet the offer is with: "with SBI Card". */
    const val PARTNER = "offerPartner"
    /** What it is on: "iPhone 16". */
    const val PRODUCT = "offerProduct"
    const val CATEGORY = "offerCategory"
    val KEYS = setOf(MERCHANT, CODE, BENEFIT, MIN_ORDER, EXPIRY, PARTNER, PRODUCT, CATEGORY)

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
    /** A date written after [prefix], in the formats Indian messages use. Shared with [Bills]. */
    class DateAfter(prefix: String) {
        val numeric = Regex("""$prefix(\d{1,2})[/.-](\d{1,2})[/.-](\d{2,4})""", i)
        val isoDate = Regex("""$prefix(\d{4})-(\d{2})-(\d{2})""", i)
        val dayMonth = Regex("""$prefix(\d{1,2})(?:st|nd|rd|th)?[\s-]*($MONTHS)[a-z]*[,'\s-]*(\d{2,4})?""", i)
        val monthDay = Regex("""$prefix($MONTHS)[a-z]*\s*(\d{1,2})(?:st|nd|rd|th)?(?:,?\s*(\d{4}))?""", i)

        /** "2026-12-31", or "--12-31" when no year is printed. */
        fun find(text: String): String? {
            isoDate.find(text)?.let { m -> return iso(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
            numeric.find(text)?.let { m ->
                val y = m.groupValues[3].let { if (it.length == 2) 2000 + it.toInt() else it.toInt() }
                return iso(y, m.groupValues[2].toInt(), m.groupValues[1].toInt())
            }
            dayMonth.find(text)?.let { m -> return withMonth(m.groupValues[2], m.groupValues[1].toInt(), m.groupValues[3]) }
            monthDay.find(text)?.let { m -> return withMonth(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3]) }
            return null
        }
    }
    private val UNTIL_DATE = DateAfter(UNTIL)
    private val VALID_FOR = Regex("""valid\s*(?:for|only for)\s*(?:the\s*next\s*)?(\d{1,3})\s*(day|hour)s?""", i)
    private val TODAY = Regex("""valid\s*(?:only\s*)?(?:for\s*)?today|today only|ends tonight|ends today""", i)

    private val MERCHANTS = listOf(
        "Swiggy Instamart", "Swiggy", "Zomato", "Blinkit", "Zepto", "BigBasket", "Amazon", "Flipkart", "Myntra", "Ajio", "Nykaa", "Meesho",
        "Tata Neu", "Tata CLiQ", "Croma", "Reliance Digital", "Vijay Sales", "JioMart", "DMart", "Lenskart", "FirstCry", "Licious", "Dunzo",
        "Uber", "Ola", "Rapido", "Domino's", "Dominos", "McDonald's", "KFC", "Pizza Hut", "Burger King", "Starbucks", "MakeMyTrip", "Goibibo",
        "Cleartrip", "EaseMyTrip", "IRCTC", "redBus", "BookMyShow", "PVR", "INOX", "Airtel", "Jio", "Vodafone Idea", "Decathlon", "Pharmeasy",
        "1mg", "Netmeds", "Apollo", "Urban Company", "Bajaj Finserv", "Apple", "Samsung", "OnePlus", "Netflix", "Hotstar", "Spotify",
    ).sortedByDescending { it.length }
    /** Banks, cards and wallets: the partner an offer is "with", rarely what it is for. */
    private val PARTNERS = listOf(
        "SBI Card", "HDFC Bank", "ICICI Bank", "Axis Bank", "Kotak", "IDFC First", "Yes Bank", "AU Bank", "OneCard", "RBL Bank", "IndusInd",
        "American Express", "Amex", "Federal Bank", "Bank of Baroda", "Canara Bank", "Paytm", "PhonePe", "Google Pay", "GPay", "CRED",
        "MobiKwik", "Amazon Pay", "Slice", "Simpl", "LazyPay",
    ).sortedByDescending { it.length }
    private fun names(list: List<String>) = list.associateWith { Regex("""(?<![A-Za-z])${Regex.escape(it).replace("\\ ", "\\s*")}(?![A-Za-z])""", i) }
    private val MERCHANT_RES = names(MERCHANTS)
    private val PARTNER_RES = names(PARTNERS)
    /** "SMS from VM-SWIGGY" or "AX-SBICRD": the sender id. */
    private val SENDER = Regex("""SMS from [A-Z]{2}-([A-Z0-9]{3,9})""")
    private val SENDER_PARTNERS = mapOf(
        "SBICRD" to "SBI Card", "SBICARD" to "SBI Card", "SBIINB" to "SBI", "HDFCBK" to "HDFC Bank", "ICICIB" to "ICICI Bank", "AXISBK" to "Axis Bank",
        "KOTAKB" to "Kotak", "IDFCFB" to "IDFC First", "YESBNK" to "Yes Bank", "AUBANK" to "AU Bank", "PAYTM" to "Paytm", "PHONPE" to "PhonePe",
    )
    private val PRODUCT_RE = Regex("""(?:discount|off|cashback|deal|offer|emi|price)s?\s+on\s+(?:the\s+|all\s+|select\s+|new\s+)*([A-Za-z0-9][\w+'& -]{1,28}?)(?=\s*(?:[.,!:;(]|\swith\b|\susing\b|\svia\b|\sat\b|\son\b|\svalid\b|\swhen\b|\sfrom\b|\sbelow\b|\sabove\b|\sfor\b|\s+use\b|\s+t&c|$))""", i)
    private val NOT_PRODUCT = Regex("""^(?:your|orders?|purchases?|payments?|transactions?|shopping|spends?|bills?|first|every|minimum|min|select|all|app|website)\b""", i)

    /** Categories, most specific first: an iPhone offer is Electronics, not Shopping or Banking. */
    private val CATEGORIES = listOf(
        "Loans & Credit" to "loan|\\bemi\\b(?! on)|pre-?approved|top-?up|credit limit|bajaj finserv|personal loan|gold loan",
        "Electronics" to "iphone|ipad|macbook|apple|samsung|oneplus|pixel|laptop|\\btv\\b|television|croma|reliance digital|vijay sales|headphones?|earbuds|smart ?watch|mobiles?|smartphones?|refrigerator|washing machine|\\bac\\b",
        "Fashion & Eyewear" to "lenskart|eyewear|eyeglasses|spectacles|sunglasses|myntra|ajio|apparel|clothing|footwear|shoes|fashion|nykaa|jewell?ery",
        "Groceries" to "blinkit|zepto|bigbasket|instamart|jiomart|dmart|grocer(?:y|ies)",
        "Food & Dining" to "swiggy|zomato|domino|mcdonald|kfc|pizza|burger|starbucks|restaurant|dining|\\bfood\\b|cafe",
        "Travel" to "makemytrip|goibibo|cleartrip|easemytrip|irctc|redbus|flights?|hotels?|\\buber\\b|\\bola\\b|rapido|travel|cabs?|holiday|bus tickets?",
        "Bills & Recharge" to "recharge|airtel|\\bjio\\b|vodafone|electricity|bill payments?|\\bdth\\b|broadband|postpaid|prepaid|fastag|gas cylinder",
        "Entertainment" to "bookmyshow|\\bpvr\\b|inox|netflix|hotstar|prime video|spotify|movies?|concert|ott",
        "Health" to "pharmeasy|1mg|netmeds|apollo|medicines?|pharmacy|health|lab tests?|doctor|insurance",
        "Shopping" to "amazon|flipkart|meesho|tata neu|tata cliq|decathlon|shopping|\\bsale\\b|store",
        "Banking & Cards" to "credit card|debit card|savings account|fixed deposit|lifetime free|\\bbank\\b|\\bcard\\b|wallet|upi",
    ).map { (name, words) -> name to Regex(words, i) }

    fun isOffer(text: String): Boolean =
        OFFER_WORDS.containsMatchIn(text) && !NOT_OFFER.containsMatchIn(text) &&
            (CODE_RE.containsMatchIn(text) || BENEFITS.any { it.containsMatchIn(text) })

    fun merchantIn(text: String): String? = MERCHANT_RES.entries.firstOrNull { it.value.containsMatchIn(text) }?.key
        ?.let { if (it == "Dominos") "Domino's" else it }
        ?: SENDER.find(text)?.groupValues?.get(1)?.takeIf { it !in SENDER_PARTNERS }?.lowercase()?.replaceFirstChar(Char::titlecase)

    fun partnerIn(text: String): String? = PARTNER_RES.entries.firstOrNull { it.value.containsMatchIn(text) }?.key
        ?.let { if (it == "GPay") "Google Pay" else if (it == "Amex") "American Express" else it }
        ?: SENDER.find(text)?.groupValues?.get(1)?.let { SENDER_PARTNERS[it] }

    fun productIn(text: String): String? = PRODUCT_RE.findAll(text).map { it.groupValues[1].trim() }
        .firstOrNull { p -> !NOT_PRODUCT.containsMatchIn(p) && p.any(Char::isLetter) && PARTNER_RES.values.none { it.matches(p) } }

    fun categoryOf(vararg parts: String?): String {
        for (part in parts) {
            if (part.isNullOrBlank()) continue
            CATEGORIES.firstOrNull { it.second.containsMatchIn(part) }?.let { return it.first }
        }
        return "Other"
    }

    val CATEGORY_NAMES: List<String> = CATEGORIES.map { it.first } + "Other"

    fun facts(text: String, fallbackMerchant: String?): List<Fact> {
        if (!isOffer(text)) return emptyList()
        val out = mutableListOf<Fact>()
        val partner = partnerIn(text)
        val product = productIn(text)
        // The brand, else what it is on, else the bank's own offer (a loan, a card), else the first line.
        val merchant = merchantIn(text) ?: partner.takeIf { product == null } ?: fallbackMerchant.takeIf { product == null }
        merchant?.let { out += Fact(MERCHANT, "Merchant", it.take(40)) }
        product?.let { out += Fact(PRODUCT, "On", it) }
        partner?.takeIf { it != merchant }?.let { out += Fact(PARTNER, "With", it) }
        out += Fact(CATEGORY, "Category", categoryOf(product, merchant?.takeIf { it != partner }, text.lines().drop(1).joinToString(" "), partner))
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
        UNTIL_DATE.find(text)?.let { return it }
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
