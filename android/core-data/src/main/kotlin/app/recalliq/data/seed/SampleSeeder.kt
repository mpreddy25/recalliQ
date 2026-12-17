package app.recalliq.data.seed

import android.content.Context
import app.recalliq.domain.model.SourceKind
import app.recalliq.domain.model.WordBox
import app.recalliq.domain.port.MemoryRepository
import app.recalliq.domain.port.OcrResult
import app.recalliq.domain.port.RawItem
import app.recalliq.domain.usecase.IngestItemUseCase
import org.json.JSONArray

/**
 * Loads the fictional sample items (AC bill, UPI receipt, flight PNR, cafe Wi-Fi, business card)
 * on first launch, so a new user can ask questions immediately.
 */
class SampleSeeder(
    private val context: Context,
    private val repository: MemoryRepository,
    private val ingest: IngestItemUseCase,
) {
    suspend fun seedIfEmpty() {
        if (repository.count() > 0) return
        val seed = JSONArray(context.assets.open("samples/seed.json").bufferedReader().use { it.readText() })
        for (i in 0 until seed.length()) {
            val o = seed.getJSONObject(i)
            val ocr = o.getJSONObject("ocr")
            val words = ocr.getJSONArray("words").let { a ->
                List(a.length()) { a.getJSONObject(it).let { w -> WordBox(w.getString("text"), w.getInt("x"), w.getInt("y"), w.getInt("w"), w.getInt("h")) } }
            }
            val raw = RawItem(
                id = o.getString("id"),
                source = SourceKind.SAMPLE,
                uri = "asset://samples/${o.getString("id")}.jpg",
                mimeType = "image/jpeg",
                savedAt = o.getString("savedAt"),
            )
            ingest(raw, OcrResult(ocr.getString("text"), words))
        }
    }
}
