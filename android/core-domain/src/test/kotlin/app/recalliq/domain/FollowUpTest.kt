package app.recalliq.domain

import app.recalliq.domain.answer.FollowUp
import app.recalliq.domain.model.Answer
import app.recalliq.domain.model.FamilyMember
import app.recalliq.domain.model.Profile
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.usecase.AskQuestionUseCase
import kotlinx.coroutines.test.runTest
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Synthetic names and numbers only. */
class FollowUpTest {
    private val today = LocalDate.of(2026, 12, 18)
    private val home = "SMS from VM-TGSPDC\nElectricity bill for USC No 110045214521 is Rs.1,240. Due date 22-12-2026."
    private val farm = "SMS from VM-TGSPDC\nElectricity bill for USC No 220077818830 is Rs.640. Due date 26-12-2026."
    private val brother = "Anil Kumar\nMobile: 98480 12345"

    private suspend fun repo(vararg docs: Pair<String, String>) = seededRepository().also { (_, ingest) ->
        docs.forEachIndexed { n, (id, text) ->
            val source = if (id.startsWith("contact")) SourceKind.CONTACT else SourceKind.SMS
            ingest(RawItem(id, source, "content://x/$n", "text/plain", "2026-12-1${n}T09:00"), OcrResult(text, emptyList()))
        }
    }.first

    @Test fun twoElectricityConnectionsAskWhichThenTheTwicePickedOneIsTheDefault() = runTest {
        var me = Profile("Ravi Kumar")
        val ask = AskQuestionUseCase(repo("a" to home, "b" to farm), embedder, profile = { me }, today = { today })
        val q = "when is my electricity bill due?"
        val first = ask(q)
        val choose = assertIs<Answer.Choose>(first.answer)
        assertEquals(2, choose.choices.size)
        assertTrue(choose.question.startsWith("Which electricity connection"), choose.question)
        assertTrue(choose.choices.any { "••4521" in it.label } && choose.choices.any { "••8830" in it.label })
        val picked = choose.choices.first { "••8830" in it.label }
        repeat(FollowUp.DEFAULT_AFTER) { me = FollowUp.picked(me, first.topic!!, picked.label) }
        val again = assertIs<Answer.Choose>(ask(q).answer)
        assertEquals("26 Dec 2026", again.choices[again.preselected!!].answer.value)
    }

    @Test fun anUnknownWordIsAskedAboutAndAnsweredOnceTaught() = runTest {
        var me = Profile("Ravi Kumar", listOf(FamilyMember("Wife", "Sita Devi")))
        val ask = AskQuestionUseCase(repo("contact-1" to brother), embedder, profile = { me })
        val who = assertIs<Answer.WhoIs>(ask("what is my chinnanna phone number?").answer)
        assertEquals("chinnanna", who.term)
        me = me.copy(aliases = mapOf("chinnanna" to "Anil Kumar"))
        val a = ask("what is my chinnanna phone number?").answer
        val value = when (a) { is Answer.Exact -> a.value; is Answer.Best -> a.best.value; else -> error("got $a") }
        assertEquals("98480 12345", value)
        // A relation instead of a name works through the family list.
        me = Profile("Ravi Kumar", listOf(FamilyMember("Brother", "Anil Kumar")), aliases = mapOf("chinnanna" to "relation:brother"))
        val b = ask("naa chinnanna number").answer
        assertTrue(b is Answer.Exact || b is Answer.Best, "got $b")
    }

    @Test fun aMixedTeluguQuestionIsAnsweredLikeTheEnglishOne() = runTest {
        val ask = AskQuestionUseCase(repo("a" to home), embedder, profile = { Profile("Ravi Kumar") }, today = { today })
        val r = ask("naa current bill eppudu kattali")
        assertEquals("22 Dec 2026", (r.answer as? Answer.Exact)?.value ?: (r.answer as? Answer.Best)?.best?.value, "got ${r.answer}")
        assertTrue(r.understood!!.contains("electricity bill"))
        val who = ask("naa chinnanna phone nambar enti").answer
        assertIs<Answer.WhoIs>(who)
    }
}
