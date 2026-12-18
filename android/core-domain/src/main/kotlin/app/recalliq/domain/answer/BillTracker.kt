package app.recalliq.domain.answer

import app.recalliq.domain.extract.Bills
import app.recalliq.domain.extract.Offers
import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.MemoryItem
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Bills one per biller and account: the latest one, marked paid when a later payment confirms it. */
object BillTracker {
    /** PAST: due over a month ago with no payment seen; likely paid elsewhere, so not shown as overdue. */
    enum class Status { UPCOMING, OVERDUE, PAID, NO_DATE, PAST }

    data class Bill(
        val key: String,
        val biller: String,
        val category: String?,
        val account: String?,
        val amount: String?,
        val due: LocalDate?,
        val status: Status,
        val daysLeft: Long?,
        val item: MemoryItem,
        val paidBy: MemoryItem?,
    ) {
        val title: String get() = listOfNotNull(biller, account).joinToString(" · ")
        val when_: String get() = when (status) {
            Status.PAID -> "paid"
            Status.PAST -> "was due ${due}"
            Status.NO_DATE -> "no due date read"
            else -> when {
                daysLeft == null -> ""
                daysLeft > 1 -> "due in $daysLeft days"
                daysLeft == 1L -> "due tomorrow"
                daysLeft == 0L -> "due today"
                else -> "overdue by ${-daysLeft} day${if (daysLeft == -1L) "" else "s"}"
            }
        }
        val summary: String get() = listOfNotNull(title, amount, when_.ifBlank { null }).joinToString(" · ")
    }

    fun all(items: List<MemoryItem>, today: LocalDate): List<Bill> {
        data class Read(val item: MemoryItem, val f: Map<String, String>, val day: LocalDate)
        val reads = items.mapNotNull { item ->
            val f = item.facts.filter { it.key in Bills.KEYS }.associate { it.key to it.value }
            if (f[Bills.BILLER] == null) return@mapNotNull null
            val day = f[Bills.BILL_DATE]?.let { Offers.validTill(it, item.savedAt) } ?: saved(item) ?: return@mapNotNull null
            Read(item, f, day)
        }
        val (payments, bills) = reads.partition { it.f[Bills.PAID] == "yes" }
        fun key(r: Read) = "${r.f[Bills.BILLER]!!.lowercase()}|${r.f[Bills.ACCOUNT].orEmpty()}"
        return bills.groupBy(::key).map { (key, same) ->
            // The latest bill; duplicate reminders of it are merged.
            val latest = same.maxWith(compareBy<Read>({ it.f[Bills.DUE]?.let { d -> Offers.validTill(d, it.item.savedAt) } ?: LocalDate.MIN }, { it.item.savedAt }))
            val due = latest.f[Bills.DUE]?.let { Offers.validTill(it, latest.item.savedAt) }
            val amount = latest.f[Bills.AMOUNT] ?: same.firstNotNullOfOrNull { it.f[Bills.AMOUNT] }
            val biller = latest.f[Bills.BILLER]!!
            val account = latest.f[Bills.ACCOUNT]
            // Paid: a confirmation for the same biller (and account, when both name one) after the bill came.
            val paidBy = payments.filter { p ->
                p.f[Bills.BILLER].equals(biller, ignoreCase = true) && (account == null || p.f[Bills.ACCOUNT] == null || p.f[Bills.ACCOUNT] == account) &&
                    (saved(p.item) ?: p.day) >= (saved(latest.item) ?: latest.day)
            }.maxByOrNull { it.item.savedAt }?.item
            val left = due?.let { ChronoUnit.DAYS.between(today, it) }
            val status = when {
                paidBy != null -> Status.PAID
                due == null -> Status.NO_DATE
                due.isBefore(today.minusDays(OVERDUE_DAYS)) -> Status.PAST
                due.isBefore(today) -> Status.OVERDUE
                else -> Status.UPCOMING
            }
            Bill(key, biller, latest.f[Bills.CATEGORY], account, amount, due, status, left, latest.item, paidBy)
        }.sortedWith(compareBy<Bill>({ it.status.ordinal }, { it.due ?: LocalDate.MAX }))
    }

    const val OVERDUE_DAYS = 30L

    private fun saved(item: MemoryItem) = runCatching { LocalDate.parse(item.savedAt.take(10)) }.getOrNull()

    private val ASK = Regex("""\bbills?\b|\bdue\b|\bemi\b|premium|pay\s*by|outstanding|how much .* (?:pay|owe)""", RegexOption.IGNORE_CASE)
    private val THIS_WEEK = Regex("""this week|next 7 days|soon|upcoming""", RegexOption.IGNORE_CASE)
    private val OVERDUE = Regex("""overdue|missed|late""", RegexOption.IGNORE_CASE)
    private val PAID_Q = Regex("""\bpaid\b""", RegexOption.IGNORE_CASE)
    private val TYPES = listOf(
        "Credit card" to Regex("""credit\s*card|card\s*(?:bill|due)""", RegexOption.IGNORE_CASE),
        "Electricity" to Regex("""electricity|current\s*bill|power\s*bill|karent""", RegexOption.IGNORE_CASE),
        "Water" to Regex("""water""", RegexOption.IGNORE_CASE),
        "Gas" to Regex("""\bgas\b|lpg|cylinder""", RegexOption.IGNORE_CASE),
        "Broadband" to Regex("""broadband|internet|wi-?fi|fiber""", RegexOption.IGNORE_CASE),
        "Mobile" to Regex("""mobile|postpaid|phone\s*bill|recharge""", RegexOption.IGNORE_CASE),
        "DTH" to Regex("""\bdth\b|tv\s*bill""", RegexOption.IGNORE_CASE),
        "Loan EMI" to Regex("""\bemi\b|loan""", RegexOption.IGNORE_CASE),
        "Insurance" to Regex("""premium|insurance|policy""", RegexOption.IGNORE_CASE),
        "Rent" to Regex("""\brent\b|maintenance""", RegexOption.IGNORE_CASE),
    )

    fun asks(query: String) = ASK.containsMatchIn(query) && !OfferTracker.asks(query)

    /** The bill type a question names, if any. */
    fun typeIn(query: String): String? = TYPES.firstOrNull { it.second.containsMatchIn(query) }?.first

    /** Newest first for the type asked; null when no saved bill fits, so the normal search can try. */
    fun answer(query: String, bills: List<Bill>): Answer? {
        val type = typeIn(query)
        var list = if (type == null) bills else bills.filter { b -> b.category == type || TYPES.first { it.first == type }.second.containsMatchIn(b.biller) }
        if (list.isEmpty()) return null
        list = when {
            PAID_Q.containsMatchIn(query) -> list.filter { it.status == Status.PAID }
            OVERDUE.containsMatchIn(query) -> list.filter { it.status == Status.OVERDUE }
            THIS_WEEK.containsMatchIn(query) -> list.filter { it.status == Status.UPCOMING && (it.daysLeft ?: 99) <= 7 }
            else -> list
        }
        if (list.isEmpty()) return Answer.Mentions(emptyList(), "No ${type?.lowercase()?.let { "$it " } ?: ""}bills like that on this phone")
        val answers = list.map { b ->
            val value = b.due?.let { java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy").format(it) } ?: b.amount ?: b.biller
            Answer.Exact(value, b.summary, listOfNotNull(b.amount?.let { "Amount $it." }, if (b.status == Status.PAID) "A payment was confirmed." else null).joinToString(" ").ifBlank { "Saved ${b.item.savedOn}." }, b.item, direct = true)
        }
        return answers.singleOrNull() ?: Answer.Several(answers)
    }
}
