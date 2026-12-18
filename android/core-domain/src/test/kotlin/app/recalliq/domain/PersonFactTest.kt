package app.recalliq.domain

import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.MemoryItem
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.port.AnswerEngine
import app.recalliq.domain.port.LlmBackend
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.usecase.AskQuestionUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** All names and numbers here are made up. The ID numbers pass the Verhoeff check so they get masked like real ones. */
class PersonFactTest {

    private suspend fun repo(vararg docs: Pair<String, String>) = seededRepository().also { (_, ingest) ->
        docs.forEachIndexed { n, (id, text) ->
            ingest(RawItem(id, SourceKind.FILE, "file:///$id", "image/jpeg", "2026-12-1$n"), OcrResult(text, emptyList()))
        }
    }.first

    private val aadhaarCard = "भारत सरकार\nGovernment of India\nप्रदीप कुमार\nPradeep Kumar\nजन्म तिथि/DOB: 14/02/1991\nपुरुष/ MALE\n" +
        "2345 6789 0124\nआधार - आम आदमी का अधिकार"
    private val bankLetter = "State Bank\nDear Pradeep,\nYour Aadhaar 3456 7890 1238 has been linked to account 00112233.\n" +
        "For help call 9811122233.\nRegards, Branch Manager"
    private val brotherCard = "Brother - Ravi 9876501234"
    private val groupChat = "Family Trip group\n12/11/26, 9:02 pm - Suresh: 9812300001\n12/11/26, 9:03 pm - Anil: call 9812300002\n" +
        "12/11/26, 9:05 pm - Ravi: I will bring the tickets\n12/11/26, 9:06 pm - Kiran: 9812300003\nRavi said 9812300004 is the cab driver"

    @Test fun aadhaarQuestionGoesToTheCardNotALetterNamingThePerson() = runTest {
        val ask = AskQuestionUseCase(repo("card" to aadhaarCard, "letter" to bankLetter), embedder)
        for (q in listOf("what is Pradeep aadhar number?", "pradeep aadhaar", "Pradeep Kumar's Aadhaar card number")) {
            val a = assertIs<Answer.Best>(ask(q).answer, q)
            assertEquals("XXXX XXXX 0124", a.best.value, q)
            assertEquals("card", a.best.item.id, q)
        }
        val dob = assertIs<Answer.Best>(ask("Pradeep date of birth").answer)
        assertEquals("14/02/1991", dob.best.value)
    }

    @Test fun brothersNumberIsTheOneOnHisCardNotEveryNumberNearHisName() = runTest {
        val ask = AskQuestionUseCase(repo("brother" to brotherCard, "chat" to groupChat), embedder)
        for (q in listOf("what is my brother's phone number", "Ravi phone number", "ravi's mobile")) {
            val a = assertIs<Answer.Best>(ask(q).answer, q)
            assertEquals("9876501234", a.best.value, q)
            assertTrue(a.others.none { it.value.startsWith("98123") }, "$q -> ${a.others.map { it.value }}")
        }
        // Numbers in the chat are tied to their sender.
        assertEquals("9812300001", assertIs<Answer.Best>(ask("Suresh phone number").answer).best.value)
        // A name with no number of its own is a place to look, not an answer.
        assertIs<Answer.Mentions>(ask("Anil phone number").answer)
    }

    // Made-up cards: the son's names Pradeep as father, a neighbour's has him in the care-of address.
    private val sonsCard = "भारत सरकार\nGovernment of India\nRahul Kumar\nS/O: Pradeep Kumar\nDOB: 03/05/2015\nMALE\n" +
        "3456 7890 1238\nमेरा आधार, मेरी पहचान"
    private val careOfCard = "Unique Identification Authority of India\nAddress:\nC/O Pradeep Kumar, 12 Lake Road,\nMysuru, Karnataka 570001\n" +
        "Anita Rao\nYear of Birth: 1988\nFEMALE\n4567 8901 2346"
    private val sonsPan = "INCOME TAX DEPARTMENT\nGOVT. OF INDIA\nPermanent Account Number Card\nABCPE1234F\nनाम / Name\nRAHUL KUMAR\n" +
        "पिता का नाम / Father's Name\nPRADEEP KUMAR\nजन्म की तारीख / Date of Birth\n03/05/2015"

    @Test fun theHoldersOwnCardComesBeforeCardsNamingHimAsFather() = runTest {
        // Relatives' cards saved last, so they are the newest and the most tempting.
        val ask = AskQuestionUseCase(repo("own" to aadhaarCard, "son" to sonsCard, "careof" to careOfCard), embedder)
        for (q in listOf("what is Pradeep aadhar number?", "Pradeep Kumar aadhaar")) {
            val a = assertIs<Answer.Best>(ask(q).answer, q)
            assertEquals("own", a.best.item.id, q)
            assertEquals("XXXX XXXX 0124", a.best.value, q)
            assertTrue(a.others.all { "appears" in it.sentence }, "$q -> ${a.others.map { it.sentence }}")
        }
        // Rahul's own card answers for Rahul.
        assertEquals("son", assertIs<Answer.Best>(ask("Rahul aadhaar number").answer).best.item.id)
    }

    @Test fun withoutHisOwnCardAFathersNameIsNotAnAnswer() = runTest {
        val ask = AskQuestionUseCase(repo("son" to sonsCard, "careof" to careOfCard), embedder)
        assertIs<Answer.Mentions>(ask("Pradeep aadhar number").answer)
    }

    @Test fun panHolderIsTheNameNotTheFathersName() = runTest {
        val ask = AskQuestionUseCase(repo("pan" to sonsPan), embedder)
        assertEquals("pan", assertIs<Answer.Best>(ask("Rahul PAN number").answer).best.item.id)
        assertIs<Answer.Mentions>(ask("Pradeep PAN number").answer)
    }

    @Test fun aNameThatIsNowhereIsNotFound() = runTest {
        val ask = AskQuestionUseCase(repo("brother" to brotherCard), embedder)
        assertIs<Answer.NotFound>(ask("what is Rahul's phone number").answer)
    }

    @Test fun equallyGoodCandidatesAreSettledByALoadedModel() = runTest {
        val twoCards = arrayOf("ravi-old" to "Ravi Kumar 9876501111", "ravi-new" to "Ravi Kumar 9876502222")
        val plain = assertIs<Answer.Best>(AskQuestionUseCase(repo(*twoCards), embedder)("Ravi Kumar phone").answer)
        assertTrue(plain.ambiguous)
        val other = (listOf(plain.best) + plain.others).indexOfFirst { it.value == "9876501111" } + 1
        val model = object : AnswerEngine {
            override val isAvailable = true
            override val isLoaded = true
            override val backend = LlmBackend.CPU
            override fun answer(question: String, context: List<MemoryItem>): Flow<String> = flowOf("")
            override fun complete(prompt: String): Flow<String> = flowOf("$other")
            override suspend fun unload() = Unit
        }
        val picked = assertIs<Answer.Best>(AskQuestionUseCase(repo(*twoCards), embedder, slm = model)("Ravi Kumar phone").answer)
        assertEquals("9876501111", picked.best.value)
    }

    @Test fun idCardsAreClassifiedAndLettersAreNot() = runTest {
        val r = repo("card" to aadhaarCard, "letter" to bankLetter)
        assertEquals(ItemKind.ID, r.get("card")!!.kind)
        assertEquals("Pradeep Kumar", r.get("card")!!.fact("person"))
        assertTrue(r.get("letter")!!.kind != ItemKind.ID)
    }
}
