package app.recalliq.domain

import app.recalliq.domain.text.QueryNormalizer
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.QueryTranslator
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.usecase.AskQuestionUseCase
import app.recalliq.domain.text.Transliterate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class QueryNormalizerTest {
    private fun en(q: String) = QueryNormalizer.normalize(q).english

    @Test fun mixedTeluguHindiAndScriptBecomeTheEnglishTheParserKnows() {
        assertTrue("my pan card number" in en("naa pan card number enti"), en("naa pan card number enti"))
        en("current bill eppudu kattali").let { assertTrue(it.startsWith("when") && "electricity bill" in it && "due" in it, it) }
        assertTrue("my aadhaar number" in en("mera aadhar number kya hai"), en("mera aadhar number kya hai"))
        assertTrue("my wife phone number" in en("naa bharya phone number"), en("naa bharya phone number"))
        val telugu = QueryNormalizer.normalize("నా పాన్ కార్డ్ నంబర్")
        assertEquals("my pan card number", telugu.english)
        assertFalse(telugu.needsTranslation)
    }

    @Test fun unknownWordsAndNamesStay() {
        assertTrue("chinnanna" in en("naa chinnanna phone number"))
        assertEquals("ravi", Transliterate.toLatin("రవి"))
        assertEquals("pradeep", Transliterate.toLatin("प्रदीप"))
        assertTrue(QueryNormalizer.normalize("నా స్నేహితుని వివాహ ఆహ్వానం ఎక్కడ").needsTranslation)
        assertEquals("", en("my pan card"))
    }

    private class FakeTranslator(var hasPack: Boolean) : QueryTranslator {
        var calls = 0
        override suspend fun toEnglish(text: String): QueryTranslator.Result {
            calls++
            return if (hasPack) QueryTranslator.Result.English("Where is my friend's wedding invitation?") else QueryTranslator.Result.NeedsPack("te")
        }
    }

    @Test fun onlyUncoveredNativeSentencesAreTranslatedAndAMissingPackIsOffered() = kotlinx.coroutines.test.runTest {
        val (repo, ingest) = seededRepository()
        ingest(RawItem("w", SourceKind.PHOTO, "content://w", "image/jpeg", "2026-12-01T09:00"), OcrResult("Wedding invitation\nRavi weds Sita, 12 Jan 2027", emptyList()))
        val fake = FakeTranslator(hasPack = false)
        val ask = AskQuestionUseCase(repo, embedder, translator = fake)
        val q = "నా స్నేహితుని వివాహ ఆహ్వానం ఎక్కడ"
        assertEquals("te", ask(q).needsLanguagePack)
        fake.hasPack = true
        val r = ask(q)
        assertEquals(null, r.needsLanguagePack)
        assertTrue(r.understood!!.contains("wedding", ignoreCase = true), r.understood)
        // Covered by the word table: no translator needed.
        val before = fake.calls
        ask("నా పాన్ కార్డ్ నంబర్")
        ask("naa pan card number enti")
        assertEquals(before, fake.calls)
    }
}
