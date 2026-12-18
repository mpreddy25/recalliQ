package app.recalliq.domain

import app.recalliq.domain.answer.OfferTracker
import app.recalliq.domain.extract.Offers
import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.search.ConceptHashEmbedder
import app.recalliq.domain.usecase.AskQuestionUseCase
import app.recalliq.domain.usecase.IngestItemUseCase
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Synthetic SMS only. */
class OffersTest {
    private val today = LocalDate.of(2026, 12, 18)
    private val active = "SMS from VM-SWIGGY\nFlat Rs.150 OFF, min order Rs 399! Use code TASTY150. Valid till 24/12/2026. T&C apply"
    private val again = "SMS from AD-SWIGGY\nReminder: Flat Rs.150 OFF with code TASTY150, valid till 24/12/2026. Order now"
    private val expired = "SMS from JM-MYNTRA\nEnd of season sale! Extra 20% off with coupon STYLE20. Offer ends on 10 Dec 2026."
    private val otp = "SMS from VM-SWIGGY\n482913 is your OTP to log in. Use code TASTY150 for 20% off."
    private val bill = "SMS from VM-HDFCBK\nRs 2,340 debited from your account for Swiggy order. Avl bal Rs 10,000"

    private suspend fun ingested(vararg sms: String) = seededRepository().also { (_, ingest) ->
        sms.forEachIndexed { n, text ->
            ingest(RawItem("sms-$n", SourceKind.SMS, "content://sms/$n", "text/plain", "2026-12-0${n + 1}T09:00"), OcrResult(text, emptyList()))
        }
    }

    @Test fun anActiveCouponIsReadWithMerchantCodeBenefitAndDate() {
        val f = Offers.facts(active, null).associate { it.key to it.value }
        assertEquals("Swiggy", f[Offers.MERCHANT])
        assertEquals("TASTY150", f[Offers.CODE])
        assertEquals("Flat ₹150 OFF", f[Offers.BENEFIT])
                assertEquals("2026-12-24", f[Offers.EXPIRY])
        assertEquals("₹399", f[Offers.MIN_ORDER])
    }

    @Test fun activeFirstDuplicatesMergedExpiredApartOtpAndPaymentsIgnored() = runTest {
        val (repo, ingest) = ingested(active, again, expired, bill)
        assertIs<IngestItemUseCase.Result.Skipped>(ingest(RawItem("otp", SourceKind.SMS, "content://sms/9", "text/plain", "2026-12-17T09:00"), OcrResult(otp, emptyList())))
        val offers = OfferTracker.all(repo.ofKind(ItemKind.OFFER, 100), today)
        assertEquals(2, offers.size, offers.map { it.summary }.toString())
        val swiggy = offers.first()
        assertTrue(swiggy.active)
        assertEquals("TASTY150", swiggy.code)
        assertEquals("expires in 6 days", swiggy.when_)
        val myntra = offers.last()
        assertEquals("Myntra", myntra.merchant)
        assertTrue(!myntra.active)
    }

    @Test fun questionsAnswerFromTheOffersList() = runTest {
        val (repo, _) = ingested(active, expired)
        val ask = AskQuestionUseCase(repo, ConceptHashEmbedder(), today = { today })
        val swiggy = assertIs<Answer.Exact>(ask("any swiggy coupons?").answer)
        assertEquals("TASTY150", swiggy.value)
        assertTrue("expires in 6 days" in swiggy.label)
        assertIs<Answer.Exact>(ask("offers expiring this week").answer)
        val old = assertIs<Answer.Exact>(ask("expired offers").answer)
        assertEquals("STYLE20", old.value)
        val none = assertIs<Answer.Mentions>(ask("any zomato offers").answer)
        assertNull(none.items.firstOrNull())
    }

    @Test fun datesWithoutAYearAndValidForNDays() {
        assertEquals(LocalDate.of(2027, 1, 5), Offers.validTill("--01-05", "2026-12-20T10:00"))
        assertEquals(LocalDate.of(2026, 12, 27), Offers.validTill("+7d", "2026-12-20T10:00"))
        assertEquals("+3d", Offers.facts("Zomato: 50% off upto Rs 100, code ZOMATO50. Valid for 3 days", null).first { it.key == Offers.EXPIRY }.value)
    }

    @Test fun aCardDiscountOnAPhoneIsAnElectronicsOfferWithTheBankAsPartner() {
        val sms = "SMS from AX-SBICRD\nGet Rs.5000 instant discount on iPhone 16 with your SBI Card. Offer valid till 31/12/2026. T&C"
        val f = Offers.facts(sms, null).associate { it.key to it.value }
        assertEquals("iPhone 16", f[Offers.PRODUCT])
        assertEquals("SBI Card", f[Offers.PARTNER])
        assertNull(f[Offers.MERCHANT])
        assertEquals("Electronics", f[Offers.CATEGORY])
        assertEquals("Eyewear", Offers.facts("SMS from VM-LNSKRT\nLenskart: Flat 50% off on eyeglasses. Use code LENS50", null)
            .first { it.key == Offers.CATEGORY }.value.substringAfter("& "))
        assertEquals("Loans & Credit", Offers.facts("SMS from VM-HDFCBK\nPre-approved personal loan at 10.5%, get cashback Rs 500 on disbursal", null)
            .first { it.key == Offers.CATEGORY }.value)
    }
}
