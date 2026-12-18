package app.recalliq.domain

import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.ItemKind
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.usecase.AskQuestionUseCase
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Every card type: Pradeep's own document must beat a newer one where Pradeep is only the
 * father, proposer or nominee. All names and numbers are made up.
 */
class DocumentHolderTest {

    private class Case(val question: String, val own: String, val relation: String, val value: String, val title: String)

    private val cases = listOf(
        Case(
            "Pradeep voter id",
            "ELECTION COMMISSION OF INDIA\nELECTOR PHOTO IDENTITY CARD\nABC1234567\nElector's Name: Pradeep Kumar\nFather's Name: Mohan Kumar\nSex: Male",
            "ELECTION COMMISSION OF INDIA\nELECTOR PHOTO IDENTITY CARD\nXYZ7654321\nElector's Name: Rahul Kumar\nFather's Name: Pradeep Kumar\nSex: Male",
            "ABC1234567", "Voter ID card",
        ),
        Case(
            "what is Pradeep ration card number",
            "FOOD AND CIVIL SUPPLIES DEPARTMENT\nRation Card No: KA1234567890\nHead of Family: Pradeep Kumar\n1. Pradeep Kumar Self 50\n2. Lakshmi Devi Wife 45",
            "FOOD AND CIVIL SUPPLIES DEPARTMENT\nRation Card No: KA9999000011\nHead of Family: Suresh Rao\nFather's Name: Pradeep Kumar\n1. Suresh Rao Self 30",
            "KA1234567890", "Ration card",
        ),
        Case(
            "Pradeep driving licence number",
            "UNION OF INDIA\nDRIVING LICENCE\nKA01 20150012345\nName: Pradeep Kumar\nS/D/W of: Mohan Kumar\nDOB: 01/01/1970\nValid Till: 01/01/2030",
            "UNION OF INDIA\nDRIVING LICENCE\nKA02 20200054321\nName: Rahul Kumar\nS/D/W of: Pradeep Kumar\nDOB: 03/05/2002\nValid Till: 03/05/2040",
            "KA01 20150012345", "Driving licence",
        ),
        Case(
            "Pradeep passport number",
            "REPUBLIC OF INDIA\nPASSPORT\nPassport No.: K1234567\nSurname: KUMAR\nGiven Name(s): PRADEEP\nDate of Birth: 01/01/1970\nDate of Expiry: 01/01/2031\nName of Father: Mohan Kumar",
            "REPUBLIC OF INDIA\nPASSPORT\nPassport No.: M7654321\nSurname: KUMAR\nGiven Name(s): RAHUL\nDate of Birth: 03/05/2002\nDate of Expiry: 03/05/2033\nName of Father: Pradeep Kumar",
            "K1234567", "Passport",
        ),
        Case(
            "Pradeep health card number",
            "Star Health Insurance\nHealth Card\nMember ID: SH12345678\nInsured Name: Pradeep Kumar\nPolicy No: P/111/2024/0001\nValid Till: 31/03/2026",
            "Star Health Insurance\nHealth Card\nMember ID: SH87654321\nInsured Name: Rahul Kumar\nProposer: Pradeep Kumar\nPolicy No: P/111/2024/0002",
            "SH12345678", "Health card",
        ),
        Case(
            "Pradeep LIC policy number",
            "LIFE INSURANCE CORPORATION OF INDIA\nPolicy No: 123456789\nName of Life Assured: Pradeep Kumar\nNominee: Lakshmi Devi\nSum Assured: Rs 5,00,000",
            "LIFE INSURANCE CORPORATION OF INDIA\nPolicy No: 987654321\nName of Life Assured: Lakshmi Devi\nNominee: Pradeep Kumar\nSum Assured: Rs 2,00,000",
            "123456789", "Life insurance",
        ),
        Case(
            "Pradeep vehicle insurance policy number",
            "Motor Insurance Policy\nPolicy No: MOT/2023/556677\nInsured Name: Pradeep Kumar\nRegistration No: KA05MN1234\nValid Till: 10/10/2024",
            "Motor Insurance Policy\nPolicy No: MOT/2023/889900\nInsured Name: Rahul Kumar\nNominee: Pradeep Kumar\nRegistration No: KA05XY9876",
            "MOT/2023/556677", "Vehicle insurance",
        ),
        Case(
            "Pradeep birth certificate",
            "BIRTH CERTIFICATE\nRegistration No: B/1970/00042\nName of Child: Pradeep Kumar\nName of Father: Mohan Kumar\nDate of Birth: 01/01/1970",
            "BIRTH CERTIFICATE\nRegistration No: B/2015/00123\nName of Child: Rahul Kumar\nName of Father: Pradeep Kumar\nName of Mother: Lakshmi Devi\nDate of Birth: 03/05/2015",
            "B/1970/00042", "Birth certificate",
        ),
    )

    /** The holder's document is saved [ownYear] and the relation document in 2026. */
    private suspend fun ask(case: Case, ownYear: Int = 2026): AskQuestionUseCase {
        val (repo, ingest) = seededRepository()
        ingest(RawItem("own", SourceKind.FILE, "file:///own", "image/jpeg", "$ownYear-01-10T10:00"), OcrResult(case.own, emptyList()))
        ingest(RawItem("relation", SourceKind.FILE, "file:///relation", "image/jpeg", "2026-12-10T10:00"), OcrResult(case.relation, emptyList()))
        assertEquals(ItemKind.ID, repo.get("own")?.kind, case.title)
        assertEquals(case.title, repo.get("own")?.title)
        return AskQuestionUseCase(repo, embedder)
    }

    @Test fun theHoldersOwnDocumentWinsForEveryType() = runTest {
        for (case in cases) {
            val a = assertIs<Answer.Best>(ask(case)(case.question).answer, case.title)
            assertEquals("own", a.best.item.id, case.title)
            assertEquals(case.value, a.best.value, case.title)
            // The relation document is only listed below, saying what Pradeep is on it.
            assertTrue(a.others.filter { it.item.id == "relation" }.all { "Pradeep Kumar" in it.sentence && " on this " in it.sentence }, case.title)
        }
    }

    @Test fun aFiveYearOldDocumentStillBeatsANewerOneNamingHimAsARelative() = runTest {
        for (case in cases) {
            val a = assertIs<Answer.Best>(ask(case, ownYear = 2021)(case.question).answer, case.title)
            assertEquals("own", a.best.item.id, case.title)
        }
    }

    @Test fun relationOnlyDocumentsAreNotAnAnswer() = runTest {
        for (case in cases) {
            val (repo, ingest) = seededRepository()
            ingest(RawItem("relation", SourceKind.FILE, "file:///relation", "image/jpeg", "2026-12-10"), OcrResult(case.relation, emptyList()))
            assertIs<Answer.Mentions>(AskQuestionUseCase(repo, embedder)(case.question).answer, case.title)
        }
    }

    @Test fun nomineesAreNamedAsSuch() = runTest {
        val life = cases.first { it.title == "Life insurance" }
        val a = assertIs<Answer.Best>(ask(life)(life.question).answer)
        assertTrue(a.others.any { "is the nominee on this policy" in it.sentence }, a.others.map { it.sentence }.toString())
    }

    @Test fun familyMembersOnARationCardFindTheCard() = runTest {
        val ration = cases.first { it.title == "Ration card" }
        val a = assertIs<Answer.Best>(ask(ration)("Lakshmi ration card").answer)
        assertEquals("KA1234567890", a.best.value)
    }

    @Test fun expiryIsReadFromTheAskedDocument() = runTest {
        val passport = cases.first { it.title == "Passport" }
        assertEquals("01/01/2031", assertIs<Answer.Best>(ask(passport)("when does Pradeep passport expire").answer).best.value)
    }
}
