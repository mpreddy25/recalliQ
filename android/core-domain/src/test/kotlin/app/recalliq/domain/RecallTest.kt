package app.recalliq.domain

import app.recalliq.domain.extract.RuleBasedFactExtractor
import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.usecase.AskQuestionUseCase
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** The same question set as prototype-web/tests/recall.test.mjs, so the web prototype and the app agree. */
class RecallTest {

    private val cases = listOf(
        Triple("When does my AC warranty expire?", "ac-bill", "13-Apr-2027"),
        Triple("Show me my AC warranty bill", "ac-bill", "13-Apr-2027"),
        Triple("how much did the air conditioner cost", "ac-bill", "₹42,990"),
        Triple("compressor warranty", "ac-bill", "10 years"),
        Triple("How much did I pay Lakshmi Kirana?", "upi-receipt", "₹1,840"),
        Triple("how much did I spend on groceries", "upi-receipt", "₹1,840"),
        Triple("What's my flight PNR?", "flight-pnr", "SB4KRT"),
        Triple("What flight PNR did I save?", "flight-pnr", "SB4KRT"),
        Triple("when is my flight to Bengaluru", "flight-pnr", "6:45 AM"),
        Triple("what is my seat number", "flight-pnr", "14C"),
        Triple("What was the Wi-Fi password at the cafe?", "wifi-password", "kaapi@2026"),
        Triple("wifi password", "wifi-password", "kaapi@2026"),
        Triple("What is Priya's phone number?", "business-card", "+91 98765 43210"),
        Triple("email of Priya Nair", "business-card", "priya@nilgiri.example"),
        Triple("who works at Nilgiri Robotics", "business-card", "Priya Nair"),
        Triple("lakshmi kirna payment", "upi-receipt", "₹1,840"),
    )

    @Test fun answersEveryRoundOneQuestion() = runTest {
        val (repo, _) = seededRepository()
        val ask = AskQuestionUseCase(repo, embedder)
        val failures = cases.mapNotNull { (q, id, value) ->
            val a = ask(q).answer.let { if (it is Answer.Best) it.best else it }
            if (a is Answer.Exact && a.item.id == id && a.value == value) null else "$q -> $a"
        }
        assertEquals(emptyList(), failures)
    }

    @Test fun saysNotFoundInsteadOfGuessing() = runTest {
        val (repo, _) = seededRepository()
        val ask = AskQuestionUseCase(repo, embedder)
        for (q in listOf("passport number", "When is my electricity bill due?", "how much did I pay for petrol", "Rahul address")) {
            assertIs<Answer.NotFound>(ask(q).answer, q)
        }
    }

    @Test fun newlyIndexedBillBecomesAnswerable() = runTest {
        val (repo, ingest) = seededRepository()
        val bill = "DECCAN POWER\nElectricity Bill\nConsumer No 1042 77391\nBill Month November 2026\nUnits Consumed 286\n" +
            "Bill Date 05-Dec-2026\nAmount Due Rs. 2,316\nDue Date 22-Dec-2026\nPay on time to avoid late fee"
        ingest(RawItem("new", SourceKind.PHOTO, "content://new", "image/jpeg", "2026-12-15"), OcrResult(bill, emptyList()))
        val ask = AskQuestionUseCase(repo, embedder)
        assertEquals("22-Dec-2026", (ask("When is my electricity bill due?").answer as Answer.Exact).value)
        assertEquals("₹2,316", (ask("how much is the electricity bill").answer as Answer.Exact).value)
        assertEquals("ac-bill", (ask("when does my AC warranty expire").answer as Answer.Exact).item.id)
    }

    @Test fun severalMatchesAreListedNewestFirst() = runTest {
        val (repo, ingest) = seededRepository()
        suspend fun ticket(id: String, savedAt: String, pnr: String) = ingest(
            RawItem(id, SourceKind.PDF, "content://$id", "application/pdf", savedAt),
            OcrResult("SkyBharat\nPNR\n$pnr\nPune to Delhi\nFlight SB 310\nDate 2 Nov 2026\nDeparture 9:10 AM\nSeat 3A", emptyList()),
        )
        ticket("old", "2026-10-30", "QW7RTY")
        ticket("new", "2026-12-14T09:30:00", "ZX9CVB")
        val ask = AskQuestionUseCase(repo, embedder)
        val answers = assertIs<Answer.Several>(ask("What's my flight PNR?").answer).answers
        assertEquals(listOf("ZX9CVB" to "new", "SB4KRT" to "flight-pnr", "QW7RTY" to "old"), answers.map { it.value to it.item.id })
        // A question that names one trip still gets a single answer.
        assertEquals("SB4KRT", assertIs<Answer.Exact>(ask("PNR for Hyderabad to Bengaluru").answer).value)
    }

    @Test fun amountInWordsCorrectsMisreadRupeeSign() {
        assertEquals(120500L, RuleBasedFactExtractor.amountInWords("Rupees One Lakh Twenty Thousand Five Hundred Only"))
        val facts = RuleBasedFactExtractor()
            .extract("Paid to\nRavi\n71,840\nRupees One Thousand Eight Hundred Forty Only\nUPI Ref No 634600018402").facts
        assertEquals("₹1,840", facts.first { it.key == "amount" }.value)
        assertEquals("1,20,500", RuleBasedFactExtractor.indianGrouping(120500))
    }
}
