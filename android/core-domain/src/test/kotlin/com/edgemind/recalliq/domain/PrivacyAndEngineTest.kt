package com.edgemind.recalliq.domain

import com.edgemind.recalliq.domain.model.Answer
import com.edgemind.recalliq.domain.model.AnswerEngineKind
import com.edgemind.recalliq.domain.model.MemoryItem
import com.edgemind.recalliq.domain.model.SourceKind
import com.edgemind.recalliq.domain.port.AnswerEngine
import com.edgemind.recalliq.domain.port.LlmBackend
import com.edgemind.recalliq.domain.port.OcrResult
import com.edgemind.recalliq.domain.port.RawItem
import com.edgemind.recalliq.domain.privacy.PrivacyFilter
import com.edgemind.recalliq.domain.search.VectorMath
import com.edgemind.recalliq.domain.usecase.AskQuestionUseCase
import com.edgemind.recalliq.domain.usecase.IngestItemUseCase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PrivacyAndEngineTest {

    @Test fun otpSmsIsNeverIndexed() = runTest {
        val (repo, ingest) = seededRepository()
        val before = repo.count()
        val sms = "482913 is your OTP for login to SBI YONO. Do not share it with anyone."
        val result = ingest(RawItem("sms-1", SourceKind.SMS, "content://sms/1", "text/plain", "2026-12-16", sms), OcrResult(sms, emptyList()))
        assertIs<IngestItemUseCase.Result.Skipped>(result)
        assertEquals(before, repo.count())
    }

    @Test fun upiSmsIsIndexedAndAmountsAreNotMistakenForOtps() {
        assertFalse(PrivacyFilter.isOtp("Rs.1,840.00 debited from A/c XX1234 to Lakshmi Kirana. UPI Ref 634600018402"))
    }

    @Test fun cardAndPanAreMaskedButUpiReferenceIsKept() {
        val text = "Card 4111 1111 1111 1111 PAN ABCPE1234F UPI Ref No 634600018402"
        val masked = PrivacyFilter.mask(text)
        assertTrue("XXXX XXXX XXXX 1111" in masked, masked)
        assertTrue("XXXXX1234F" in masked, masked)
        assertTrue("634600018402" in masked, masked)
    }

    @Test fun int8VectorsKeepCosine() {
        val a = embedder.embedNow("AC warranty bill from Sri Balaji Electronics")
        val b = embedder.embedNow("air conditioner guarantee")
        val exact = VectorMath.dot(a, b)
        val quantised = VectorMath.dot(VectorMath.fromInt8(VectorMath.toInt8(a)), VectorMath.fromInt8(VectorMath.toInt8(b)))
        assertTrue(abs(exact - quantised) < 0.02f, "$exact vs $quantised")
    }

    private class FakeSlm(override val isAvailable: Boolean) : AnswerEngine {
        var calls = 0
        override val backend = LlmBackend.GPU
        override fun answer(question: String, context: List<MemoryItem>): Flow<String> {
            calls++
            return flowOf("Your cafe ", "Wi-Fi details are in [1].")
        }
        override suspend fun unload() = Unit
    }

    @Test fun directFactQuestionsNeverWakeTheModel() = runTest {
        val (repo, _) = seededRepository()
        val slm = FakeSlm(isAvailable = true)
        val result = AskQuestionUseCase(repo, embedder, slm = slm)("What's my flight PNR?")
        assertEquals(AnswerEngineKind.FAST_PATH, result.engine)
        assertEquals(0, slm.calls)
    }

    @Test fun openQuestionsUseTheModelWhenImported() = runTest {
        val (repo, _) = seededRepository()
        val slm = FakeSlm(isAvailable = true)
        val result = AskQuestionUseCase(repo, embedder, slm = slm)("tell me about the cafe")
        assertIs<Answer.Generated>(result.answer)
        assertEquals(AnswerEngineKind.SLM_GPU, result.engine)
    }

    @Test fun withoutAModelTheFastPathStillAnswers() = runTest {
        val (repo, _) = seededRepository()
        val result = AskQuestionUseCase(repo, embedder, slm = FakeSlm(isAvailable = false))("tell me about the cafe")
        assertIs<Answer.Exact>(result.answer)
        assertEquals(AnswerEngineKind.FAST_PATH, result.engine)
    }
}
