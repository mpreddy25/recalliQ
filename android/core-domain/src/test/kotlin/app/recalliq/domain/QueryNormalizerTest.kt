package app.recalliq.domain

import app.recalliq.domain.text.QueryNormalizer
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
}
