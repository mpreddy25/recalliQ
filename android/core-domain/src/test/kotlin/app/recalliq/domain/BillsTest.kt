package app.recalliq.domain

import app.recalliq.domain.answer.BillTracker
import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.usecase.AskQuestionUseCase
import app.recalliq.domain.usecase.IngestItemUseCase
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Synthetic SMS only. */
class BillsTest {
    private val today = LocalDate.of(2026, 12, 18)
    private val power = "SMS from VM-TGSPDC\nDear Consumer, your electricity bill for USC No 110045214521 is Rs.1,240.00. Due date 22-12-2026. Pay at tgsouthernpower.org"
    private val reminder = "SMS from AD-TGSPDC\nReminder: Bill of Rs 1240 for USC 110045214521 is due on 22/12/2026."
    private val card = "SMS from VM-HDFCBK\nHDFC Bank Credit Card ending 4417: Total amount due Rs 18,430, minimum due Rs 920. Payment due by 05-Jan-2027."
    private val cardPaid = "SMS from VM-HDFCBK\nThank you for your payment of Rs 18,430 towards HDFC Bank Credit Card ending 4417. "
    private val otp = "SMS from VM-TGSPDC\n739201 is the OTP for your bill payment of Rs 1240. Do not share."

    private suspend fun repo(vararg sms: String) = seededRepository().also { (_, ingest) ->
        sms.forEachIndexed { n, text ->
            ingest(RawItem("sms-$n", SourceKind.SMS, "content://sms/$n", "text/plain", "2026-12-1${n}T09:00"), OcrResult(text, emptyList()))
        }
    }

    @Test fun aBillAndItsDuplicateReminderAreOneUpcomingBill() = runTest {
        val (r, _) = repo(power, reminder)
        val bills = BillTracker.all(r.ofKind(ItemKind.BILL, 100) + r.ofKind(ItemKind.RECEIPT, 100), today)
        assertEquals(1, bills.size, bills.map { it.summary }.toString())
        val b = bills.single()
        assertEquals("TGSPDCL", b.biller)
        assertEquals("••4521", b.account)
        assertEquals(BillTracker.Status.UPCOMING, b.status)
        assertEquals("due in 4 days", b.when_)
    }

    @Test fun aPaymentConfirmationMarksTheCardBillPaidAndOtpsAreIgnored() = runTest {
        val (r, ingest) = repo(card, cardPaid)
        assertIs<IngestItemUseCase.Result.Skipped>(ingest(RawItem("otp", SourceKind.SMS, "content://sms/9", "text/plain", "2026-12-17T09:00"), OcrResult(otp, emptyList())))
        val bills = BillTracker.all(r.ofKind(ItemKind.BILL, 100) + r.ofKind(ItemKind.RECEIPT, 100), today)
        val b = bills.single()
        assertEquals("Credit card", b.category)
        assertEquals("••4417", b.account)
        assertEquals(LocalDate.of(2027, 1, 5), b.due)
        assertEquals(BillTracker.Status.PAID, b.status)
    }

    @Test fun electricityDueIsAnsweredFromTheBill() = runTest {
        val (r, _) = repo(power, card)
        val a = assertIs<Answer.Exact>(AskQuestionUseCase(r, embedder, today = { today })("when is my electricity bill due?").answer)
        assertEquals("22 Dec 2026", a.value)
        assertTrue("TGSPDCL" in a.label)
    }
}
