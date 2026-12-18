package app.recalliq.domain

import app.recalliq.domain.privacy.PrivacyFilter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Synthetic numbers only. */
class RevealTest {
    private val raw = "INCOME TAX DEPARTMENT\nRAHUL KUMAR\nPermanent Account Number\nABCPE1234F\nAadhaar 2345 6789 0124\nCard 4539 1488 0343 0221"

    @Test fun maskedValuesAreReadAgainFromTheOriginalText() {
        val masked = PrivacyFilter.mask(raw)
        assertFalse("ABCPE1234F" in masked)
        assertEquals("ABCPE1234F", PrivacyFilter.unmask(raw, "XXXXX1234F"))
        val aadhaar = Regex("""XXXX XXXX \d{4}""").find(masked)?.value
        if (aadhaar != null) assertEquals(PrivacyFilter.unmask(raw, aadhaar)?.takeLast(4), aadhaar.takeLast(4))
    }

    @Test fun cardNumbersAreNeverRevealed() {
        assertFalse(PrivacyFilter.isRevealable("XXXX XXXX XXXX 0221"))
        assertTrue(PrivacyFilter.isRevealable("XXXXX1234F"))
        assertNull(PrivacyFilter.unmask(raw, "XXXX XXXX XXXX 0221"))
    }

    @Test fun aDifferentNumberIsNotRevealed() = assertNull(PrivacyFilter.unmask(raw, "XXXXX9999Z"))
}
