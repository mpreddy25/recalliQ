package app.recalliq.domain

import app.recalliq.domain.extract.RuleBasedFactExtractor
import org.junit.Test
import kotlin.test.assertTrue

class ExtractSpeedTest {
    /** A long note with no card words skips the card rules entirely. */
    @Test fun documentsThatAreNotCardsAreReadQuickly() {
        val long = (1..300).joinToString("\n") { "Line $it of a long made-up note about lunch with Ravi at the cafe" }
        val extractor = RuleBasedFactExtractor()
        extractor.extract(long)
        val start = System.nanoTime()
        repeat(10) { extractor.extract(long) }
        val perDoc = (System.nanoTime() - start) / 10 / 1_000_000
        assertTrue(perDoc < 300, "took $perDoc ms per document")
    }
}
