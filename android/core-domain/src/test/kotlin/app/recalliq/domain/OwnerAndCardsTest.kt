package app.recalliq.domain

import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.FamilyMember
import app.recalliq.domain.model.Profile
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.usecase.AskQuestionUseCase
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "My PAN", "my wife's PAN" and credit cards. All names and numbers are made up. */
class OwnerAndCardsTest {

    private fun pan(number: String, name: String, father: String) =
        "INCOME TAX DEPARTMENT\nGOVT. OF INDIA\nPermanent Account Number Card\n$number\nनाम / Name\n$name\n" +
            "पिता का नाम / Father's Name\n$father\nजन्म की तारीख / Date of Birth\n01/01/1985"

    private val ownPan = pan("ABCPE1234F", "PRADEEP KUMAR", "MOHAN KUMAR")
    private val wifePan = pan("FGHPK5678L", "LAKSHMI DEVI", "RAMESH RAO")
    // The offer letter is the newest item and the best text match for "pan".
    private val offerLetter = "Offer Letter\nDear Arjun Mehta,\nWe are pleased to offer you the role of Engineer.\nPAN: KLMPX9012Q\n" +
        "Please bring your PAN card and Aadhaar card on joining."

    private val profile = Profile("Pradeep Kumar", listOf(FamilyMember("Wife", "Lakshmi Devi")))

    private suspend fun repo(vararg docs: Pair<String, String>): MemoryRepository = seededRepository().also { (_, ingest) ->
        docs.forEachIndexed { n, (id, text) ->
            ingest(RawItem(id, SourceKind.FILE, "file:///$id", "image/jpeg", "2026-12-1${n}T10:00"), OcrResult(text, emptyList()))
        }
    }.first

    @Test fun myAndMyWifesPanComeFromTheirOwnCards() = runTest {
        val ask = AskQuestionUseCase(repo("own" to ownPan, "wife" to wifePan, "offer" to offerLetter), embedder, profile = { profile })
        for ((q, id) in listOf("my pan card" to "own", "what is my PAN number" to "own", "my wife's pan card" to "wife", "wife pan" to "wife")) {
            val result = ask(q)
            val a = assertIs<Answer.Best>(result.answer, q)
            assertEquals(id, a.best.item.id, q)
            assertTrue(a.others.none { it.item.id == "offer" }, q)
            assertNull(result.tip, q)
        }
    }

    @Test fun withoutAboutYouTheOfferLetterIsNeverTheAnswer() = runTest {
        val result = AskQuestionUseCase(repo("own" to ownPan, "wife" to wifePan, "offer" to offerLetter), embedder)("my pan card")
        val all = when (val a = result.answer) {
            is Answer.Several -> a.answers
            is Answer.Best -> listOf(a.best) + a.others
            // Two people's PAN cards and no name to go by: "Whose card?"
            is Answer.Choose -> a.choices.map { it.answer }
            else -> error("unexpected $a")
        }
        assertTrue(all.none { it.item.id == "offer" })
        assertNotNull(result.tip)
    }

    @Test fun aMissingCardIsSaidSoWithOtherPlaces() = runTest {
        val ask = AskQuestionUseCase(repo("own" to ownPan, "offer" to offerLetter), embedder, profile = { profile })
        val a = assertIs<Answer.Mentions>(ask("my wife's pan card").answer)
        assertEquals("Couldn't find Lakshmi Devi's PAN card", a.title)
        assertTrue(a.items.size <= 3)
    }

    private val cardPhoto = "HDFC BANK\nMillennia\n4539 1488 0343 0221\nVALID THRU 08/29\nPRADEEP KUMAR\nVISA\nCVV 123"
    private val statement = "HDFC Bank Credit Card Statement\nCard ending 0221\nTotal amount due Rs 12,340.00\nPayment due date 05/01/2027"

    @Test fun aCardAndItsStatementGiveOneCardWithLastFourAndExpiry() = runTest {
        val repository = repo("card" to cardPhoto, "statement" to statement)
        for (item in listOf(repository.get("card")!!, repository.get("statement")!!)) {
            val stored = item.text + item.title + item.facts.joinToString { it.value }
            assertFalse("4539" in stored.replace(" ", "") || "148803" in stored.replace(" ", ""), "full card number stored")
            assertFalse("123" in item.text.substringAfter("CVV", ""), "CVV stored")
        }
        val ask = AskQuestionUseCase(repository, embedder, profile = { profile })
        val a = assertIs<Answer.Exact>(ask("my credit card details").answer)
        assertEquals("•••• 0221", a.value)
        assertEquals("card", a.item.id)
        assertTrue("valid thru 08/29" in a.sentence && "Visa" in a.sentence && "the card photo and 1 statement" in a.sentence, a.sentence)
        assertEquals("08/29", assertIs<Answer.Exact>(ask("HDFC card expiry").answer).value)
    }

    @Test fun wordBoxesAndOldTextKeepOnlyTheLastFour() {
        val masked = app.recalliq.domain.privacy.PrivacyFilter.mask(cardPhoto)
        val words = "4539 1488 0343 0221 VISA".split(' ').map { app.recalliq.domain.model.WordBox(it, 0, 0, 1, 1) }
        assertEquals(listOf("XXXX", "XXXX", "XXXX", "0221", "VISA"), app.recalliq.domain.privacy.PrivacyFilter.maskWords(words, masked).map { it.text })
        assertEquals("Card XXXX XXXX XXXX 0221", app.recalliq.domain.privacy.PrivacyFilter.remask("Card XXXX XXXX 0343 0221"))
    }

    private val healthPolicy = "Star Health Insurance\nHealth Card\nMember ID: SH12345678\nInsured Name: Pradeep Kumar\nPAN: ABCPE1234F\nPolicy No: P/111/2024/0001"

    @Test fun thePanCardWinsOverAHealthPolicyQuotingThePanEvenAmongManyDocuments() = runTest {
        // Sixty long documents naming the owner come first in search; the short PAN card must still be read.
        val filler = (1..60).map { "note$it" to "Pradeep Kumar meeting notes $it\n" + "Pradeep Kumar discussed the project plan with the team.\n".repeat(20) }
        val ask = AskQuestionUseCase(repo(*(filler + listOf("health" to healthPolicy, "own" to ownPan)).toTypedArray()), embedder, profile = { profile })
        val a = assertIs<Answer.Best>(ask("my pan card").answer)
        assertEquals("own", a.best.item.id)
    }

    @Test fun withoutAPanCardThePolicyAnswersAndSaysSo() = runTest {
        val ask = AskQuestionUseCase(repo("health" to healthPolicy, "offer" to offerLetter), embedder, profile = { profile })
        val a = assertIs<Answer.Best>(ask("my pan card").answer)
        assertEquals("health", a.best.item.id)
        assertTrue("No PAN card of Pradeep Kumar was found" in a.best.sentence, a.best.sentence)
    }

    @Test fun aStatementQuotingTheCardNumberIsNotACardPhoto() = runTest {
        val longStatement = "ICICI Bank Credit Card Statement\nCard Number 4539 1488 0343 0221\nVISA\nTotal Amount Due 12,340.00\nMinimum Amount Due 620.00"
        val repository = repo("statement" to longStatement)
        assertEquals(app.recalliq.domain.model.ItemKind.BILL, repository.get("statement")?.kind)
        val a = assertIs<Answer.Exact>(AskQuestionUseCase(repository, embedder)("my credit card details").answer)
        assertEquals("•••• 0221", a.value)
        assertTrue("from 1 statement or message" in a.sentence, a.sentence)
    }
}
