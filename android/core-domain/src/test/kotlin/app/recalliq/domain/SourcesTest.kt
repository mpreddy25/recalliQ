package app.recalliq.domain

import app.recalliq.domain.answer.PeopleInQuestion
import app.recalliq.domain.model.FamilyMember
import app.recalliq.domain.model.Profile
import app.recalliq.domain.text.ChatExport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Synthetic chats and names only. */
class SourcesTest {
    @Test fun aWhatsAppExportIsSplitByDayAndPlaceholdersAreDropped() {
        val export = """
            12/03/26, 9:41 pm - Ravi: Meet at the station
            12/03/26, 9:42 pm - Anil: <Media omitted>
            12/03/26, 9:43 pm - Anil: ok, platform 4
            and bring the tickets
            [13/03/2026, 08:05:10] Ravi: Reached
        """.trimIndent()
        val days = ChatExport.parse(export, "Ravi")
        assertEquals(listOf("2026-03-12", "2026-03-13"), days.map { it.date })
        assertTrue("platform 4 and bring the tickets" in days[0].text)
        assertFalse("Media omitted" in days[0].text)
    }

    @Test fun mixedTeluguQuestionsUseTheFamilyNames() {
        val profile = Profile("Ravi Kumar", listOf(FamilyMember("Brother", "Anil Kumar"), FamilyMember("Wife", "Sita Devi")))
        assertTrue("Anil Kumar" in PeopleInQuestion.rewrite("naa tammudu phone number", profile).query)
        assertTrue("Sita Devi" in PeopleInQuestion.rewrite("నా భార్య PAN card", profile).query)
        assertTrue("Anil Kumar" in PeopleInQuestion.rewrite("అన్నయ్య number", profile).query)
    }
}
