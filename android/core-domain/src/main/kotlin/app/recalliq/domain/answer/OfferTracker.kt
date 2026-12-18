package app.recalliq.domain.answer

import app.recalliq.domain.extract.Offers
import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.MemoryItem
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Every saved offer, one per merchant and code, as active (soonest expiry first) or expired. */
object OfferTracker {
    data class Offer(
        val key: String,
        /** Brand, else product, else bank: what the row is called. */
        val merchant: String,
        val product: String?,
        val partner: String?,
        val category: String,
        val code: String?,
        val benefit: String?,
        val minOrder: String?,
        val validTill: LocalDate?,
        val item: MemoryItem,
        val active: Boolean,
        val daysLeft: Long?,
    ) {
        /** "expires in 3 days", "expires today", "expired 2 days ago". */
        val when_: String get() = when {
            validTill == null -> if (active) "no end date" else "old, no end date"
            daysLeft == null -> ""
            daysLeft > 1 -> "expires in $daysLeft days"
            daysLeft == 1L -> "expires tomorrow"
            daysLeft == 0L -> "expires today"
            else -> "expired ${-daysLeft} day${if (daysLeft == -1L) "" else "s"} ago"
        }
        /** "Amazon · iPhone 16", "iPhone", "HDFC Bank". */
        val title: String get() = listOfNotNull(merchant, product?.takeIf { it != merchant }).joinToString(" · ")
        /** "₹5,000 instant discount · with SBI Card · min ₹399". */
        val deal: String get() = listOfNotNull(benefit, partner?.let { "with $it" }, minOrder?.let { "min $it" }).joinToString(" · ")
        val summary: String get() = listOfNotNull(title, deal.ifBlank { null }, when_.ifBlank { null }).joinToString(" · ")
    }

    /** With no end date printed, an offer counts as active for this many days after it was saved. */
    const val UNDATED_DAYS = 30L

    fun all(items: List<MemoryItem>, today: LocalDate, dismissed: Set<String> = emptySet()): List<Offer> {
        val offers = items.mapNotNull { item ->
            val f = item.facts.associate { it.key to it.value }
            val merchant = f[Offers.MERCHANT] ?: f[Offers.PRODUCT] ?: f[Offers.PARTNER] ?: return@mapNotNull null
            if (f[Offers.CODE] == null && f[Offers.BENEFIT] == null) return@mapNotNull null
            val till = f[Offers.EXPIRY]?.let { Offers.validTill(it, item.savedAt) }
            val saved = runCatching { LocalDate.parse(item.savedAt.take(10)) }.getOrNull()
            val left = till?.let { ChronoUnit.DAYS.between(today, it) }
            val active = if (till != null) !till.isBefore(today) else saved?.let { !it.plusDays(UNDATED_DAYS).isBefore(today) } ?: false
            val key = "${merchant.lowercase()}|${f[Offers.PRODUCT].orEmpty().lowercase()}|${(f[Offers.CODE] ?: f[Offers.BENEFIT]).orEmpty().lowercase()}"
            Offer(key, merchant, f[Offers.PRODUCT]?.takeIf { it != merchant }, f[Offers.PARTNER], f[Offers.CATEGORY] ?: Offers.categoryOf(merchant), f[Offers.CODE], f[Offers.BENEFIT], f[Offers.MIN_ORDER], till, item, active, left)
        }
        // The same coupon sent twice: keep the copy that runs longest, then the newest.
        return offers.groupBy { it.key }.values
            .map { same -> same.maxWith(compareBy<Offer>({ it.validTill ?: LocalDate.MIN }, { it.item.savedAt })) }
            .filter { it.key !in dismissed }
            .sortedWith(compareBy<Offer>({ !it.active }, { if (it.active) it.validTill ?: LocalDate.MAX else LocalDate.MAX }).thenByDescending { it.validTill ?: LocalDate.MIN })
    }

    private val ASK = Regex("""coupons?|offers?|promo|discounts?|cashback|vouchers?|deals?|code for""", RegexOption.IGNORE_CASE)
    private val EXPIRED = Regex("""expired|old offers|past""", RegexOption.IGNORE_CASE)
    private val THIS_WEEK = Regex("""this week|expiring soon|ending soon|about to expire|expiring|next 7 days""", RegexOption.IGNORE_CASE)
    private val TODAY_ = Regex("""today|tonight""", RegexOption.IGNORE_CASE)

    fun asks(query: String) = ASK.containsMatchIn(query)

    fun answer(query: String, offers: List<Offer>): Answer {
        val named = offers.flatMap { listOfNotNull(it.merchant, it.product, it.partner) }.distinct().filter { m -> Regex("""(?i)(?<![a-z])${Regex.escape(m.split(' ').first())}""").containsMatchIn(query) }
        // A known brand asked for with nothing saved from it: say so, rather than show other brands.
        val asked = Offers.merchantIn(query)
        var list = when {
            named.isNotEmpty() -> offers.filter { o -> listOfNotNull(o.merchant, o.product, o.partner).any { it in named } }
            asked != null -> emptyList()
            else -> offers
        }
        val wantExpired = EXPIRED.containsMatchIn(query)
        list = list.filter { it.active != wantExpired }
        if (TODAY_.containsMatchIn(query)) list = list.filter { it.daysLeft == 0L }
        else if (THIS_WEEK.containsMatchIn(query)) list = list.filter { it.daysLeft != null && it.daysLeft in 0..7 }
        val what = ((named.ifEmpty { listOfNotNull(asked) }).joinToString(" or ").ifBlank { null }?.let { "$it " } ?: "") + if (wantExpired) "expired offers" else "active offers"
        if (list.isEmpty()) return Answer.Mentions(emptyList(), "No $what saved on this phone")
        val answers = list.take(MAX).map { o ->
            Answer.Exact(o.code ?: o.benefit ?: o.merchant, o.summary, "Saved ${o.item.savedOn}.", o.item, direct = true)
        }
        return answers.singleOrNull() ?: Answer.Several(answers)
    }

    private const val MAX = 20
}
