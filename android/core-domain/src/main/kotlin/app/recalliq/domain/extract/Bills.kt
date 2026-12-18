package app.recalliq.domain.extract

import app.recalliq.domain.model.Fact

/**
 * Bills and dues from SMS, email and chat notifications, screenshots and PDFs: who it is from, the
 * account (last 4 only), amount, due date and bill date; and payment confirmations that settle them.
 */
object Bills {
    const val BILLER = "billBiller"
    const val CATEGORY = "billCategory"
    /** Last 4 characters of the consumer, account or card number. */
    const val ACCOUNT = "billAccount"
    const val AMOUNT = "billAmount"
    /** "2026-12-31", or "--12-31" with no year; resolved against the day it was saved. */
    const val DUE = "billDue"
    const val BILL_DATE = "billDate"
    /** "yes" on a message confirming a payment. */
    const val PAID = "billPaid"
    val KEYS = setOf(BILLER, CATEGORY, ACCOUNT, AMOUNT, DUE, BILL_DATE, PAID)

    private val i = RegexOption.IGNORE_CASE
    private val DUE_WORDS = Regex("""due\s*(?:date|on|by)?|pay\s*(?:by|before)|last\s*date|payment\s*due|is\s*due|amount\s*due|minimum\s*(?:amount\s*)?due|total\s*(?:amount\s*)?due|amount\s*payable|bill\s*(?:amount|of|for|generated)|premium\s*(?:due|of)|emi\s*(?:of|due|is)|renewal|recharge\s*(?:due|expires|ends)""", i)
    private val PAID_WORDS = Regex("""payment\s*(?:of\s*(?:rs\.?|inr|₹)?\s?[\d,.]+\s*)?(?:has been\s*|is\s*)?(?:received|successful|successfully|done|completed|confirmed)|paid\s*successfully|thank\s*you\s*for\s*(?:your|the)?\s*payment|has\s*been\s*paid|bill\s*paid|received\s*(?:your\s*)?payment|we\s*have\s*received|payment\s*confirmation|successfully\s*paid""", i)
    /** Messages that mention a due date but are not a bill to pay. */
    private val NOT_BILL = Regex("""\botp\b|offer|cashback|coupon|discount|loan\s*(?:of|up\s*to|upto)\s*(?:rs|₹)|pre-?approved|win\b""", i)
    private val DUE_DATE = Offers.DateAfter("""(?:due\s*(?:date|on|by)?|pay\s*(?:by|before|on or before)|last\s*date(?:\s*(?:for|of)\s*payment)?|payable\s*(?:by|before|on or before)|before|by)\s*(?:is\s*)?[:\-]?\s*""")
    private val BILL_DATE_RE = Offers.DateAfter("""(?:bill\s*date|statement\s*date|invoice\s*date|dated|generated\s*on)\s*[:\-]?\s*""")
    private val MONEY = """(?:rs\.?|inr|₹)\s?(\d[\d,]*(?:\.\d{1,2})?)"""
    private val AMOUNT_NEAR = Regex("""(?:total\s*(?:amount\s*)?due|amount\s*(?:due|payable)|bill\s*(?:amount\s*)?(?:of|is|for)?|due\s*amount|premium(?:\s*amount)?|emi(?:\s*amount)?|payable|minimum\s*(?:amount\s*)?due|outstanding)\s*(?:is|of|:|-)?\s*$MONEY""", i)
    private val AMOUNT_ANY = Regex(MONEY, i)
    private val ACCOUNT_RE = Regex("""(?:consumer|account|a/c|acct|service|usc|customer|ca|subscriber|policy|loan|connection|k)\s*(?:no|number|num|id)?\.?\s*[:\-]?\s*(?:[Xx*]+)?(\d{4,16})\b""", i)
    private val CARD_ENDING = Regex("""(?:card|a/c)\s*(?:no\.?\s*)?(?:ending|ending\s*with|ending\s*in|xx+|\*+)\s*(?:[Xx*]+)?\s*(\d{4})\b""", i)

    private val BILLERS = listOf(
        "Electricity" to listOf("TGSPDCL", "TSSPDCL", "TSNPDCL", "TGNPDCL", "APSPDCL", "APEPDCL", "APCPDCL", "BESCOM", "HESCOM", "MESCOM", "GESCOM",
            "CESC", "TNEB", "TANGEDCO", "TNPDCL", "MSEDCL", "Mahavitaran", "Tata Power", "Adani Electricity", "BSES", "KSEB", "UPPCL", "PSPCL", "WBSEDCL", "Torrent Power"),
        "Water" to listOf("HMWSSB", "BWSSB", "Jal Board", "CMWSSB"),
        "Gas" to listOf("Indane", "HP Gas", "Bharat Gas", "Mahanagar Gas", "IGL", "Adani Gas", "Gujarat Gas", "Bhagyanagar Gas"),
        "Broadband" to listOf("ACT Fibernet", "Airtel Xstream", "JioFiber", "Hathway", "BSNL", "Excitel", "Tata Play Fiber"),
        "DTH" to listOf("Tata Play", "Dish TV", "d2h", "Sun Direct", "Airtel Digital TV"),
        "Mobile" to listOf("Airtel", "Jio", "Vi", "Vodafone Idea"),
        "Insurance" to listOf("LIC", "HDFC Life", "ICICI Prudential", "SBI Life", "Max Life", "Star Health", "Niva Bupa", "Care Health", "Bajaj Allianz", "Tata AIA"),
        "Loan EMI" to listOf("Bajaj Finserv", "HDFC Bank Loan", "Home Credit", "Tata Capital", "Muthoot"),
        "Subscription" to listOf("Netflix", "Hotstar", "Prime", "Spotify", "YouTube Premium"),
    ).flatMap { (cat, names) -> names.map { n -> n to cat } }.sortedByDescending { it.first.length }
        .map { (n, cat) -> Triple(n, cat, Regex("""(?<![A-Za-z])${Regex.escape(n).replace("\\ ", "\\s*")}(?![A-Za-z])""", if (n.length <= 3) setOf() else setOf(i))) }
    private val CATEGORY_WORDS = listOf(
        "Credit card" to Regex("""credit\s*card|card\s*statement|card\s*ending""", i),
        "Electricity" to Regex("""electricity|power\s*bill|units\s*consumed|kwh""", i),
        "Water" to Regex("""water\s*bill|water\s*charges""", i),
        "Gas" to Regex("""gas\s*(?:bill|cylinder|booking)|lpg""", i),
        "Broadband" to Regex("""broadband|fiber|fibernet|internet\s*bill|wi-?fi\s*bill""", i),
        "Mobile" to Regex("""postpaid|mobile\s*bill|prepaid\s*plan|recharge""", i),
        "DTH" to Regex("""\bdth\b|set\s*top\s*box""", i),
        "Loan EMI" to Regex("""\bemi\b|loan""", i),
        "Insurance" to Regex("""premium|policy""", i),
        "Rent" to Regex("""\brent\b|maintenance\s*charges|society\s*dues""", i),
        "Subscription" to Regex("""subscription|membership|renewal""", i),
    )
    private val SENDER = Regex("""(?:SMS from|message from) [A-Z]{2}-([A-Z0-9]{3,9})""")

    /** A bill to pay: a due-type word and an amount or a due date. */
    fun isBill(text: String): Boolean = DUE_WORDS.containsMatchIn(text) && !NOT_BILL.containsMatchIn(text) && !PAID_WORDS.containsMatchIn(text) &&
        (AMOUNT_ANY.containsMatchIn(text) || DUE_DATE.find(text) != null)

    fun isPayment(text: String): Boolean = PAID_WORDS.containsMatchIn(text) && !Regex("""\botp\b""", i).containsMatchIn(text)

    fun facts(text: String): List<Fact> {
        val bill = isBill(text)
        val paid = !bill && isPayment(text)
        if (!bill && !paid) return emptyList()
        val out = mutableListOf<Fact>()
        val known = BILLERS.firstOrNull { it.third.containsMatchIn(text) }
        val card = PaymentCards.issuerIn(text)?.takeIf { CATEGORY_WORDS[0].second.containsMatchIn(text) }
        val category = (if (card != null) "Credit card" else null) ?: known?.second ?: CATEGORY_WORDS.firstOrNull { it.second.containsMatchIn(text) }?.first
        val biller = card?.let { "$it credit card" } ?: known?.first ?: SENDER.find(text)?.groupValues?.get(1)?.let(::senderName)
        biller?.let { out += Fact(BILLER, "From", it) }
        category?.let { out += Fact(CATEGORY, "Bill type", it) }
        (CARD_ENDING.find(text) ?: ACCOUNT_RE.find(text))?.groupValues?.get(1)?.let { out += Fact(ACCOUNT, "Account", "••" + it.takeLast(4)) }
        val amount = (AMOUNT_NEAR.find(text) ?: AMOUNT_ANY.find(text))?.groupValues?.get(1)?.trimEnd('.')
        amount?.let { out += Fact(AMOUNT, if (paid) "Paid" else "Amount due", "₹$it") }
        if (bill) DUE_DATE.find(text)?.let { out += Fact(DUE, "Due date", it) }
        BILL_DATE_RE.find(text)?.let { out += Fact(BILL_DATE, "Bill date", it) }
        if (paid) out += Fact(PAID, "Payment", "yes")
        return out
    }

    /** "SBICRD" → a readable name for a sender id; known bank ids get their name. */
    private fun senderName(id: String): String = SENDERS[id] ?: id.lowercase().replaceFirstChar(Char::titlecase)
    private val SENDERS = mapOf(
        "SBICRD" to "SBI Card", "HDFCBK" to "HDFC Bank", "ICICIB" to "ICICI Bank", "AXISBK" to "Axis Bank", "KOTAKB" to "Kotak",
        "TSSPDC" to "TGSPDCL", "TGSPDC" to "TGSPDCL", "APSPDC" to "APSPDCL", "BESCOM" to "BESCOM", "AIRTEL" to "Airtel", "JIOINF" to "Jio",
    )
}
