# Architecture

```
image -> OcrEngine -> extractor -> Embedder -> VectorStore
question -> Embedder -> VectorStore.search -> AnswerEngine -> answer + source image
```

`web/js/core/pipeline.js` runs both flows and only knows the contracts in `web/js/core/contracts.js`. `web/js/engines.js` is the one place that chooses engines.

| Layer | Round 1 (working now) | Round 2 target |
|---|---|---|
| `ocr/` | Tesseract, bundled, in a Web Worker | ML Kit Text Recognition (bundled model), `PdfRenderer` for PDFs |
| `index/` embedder | Hashed word and concept vectors, 256 dimensions | Quantized MiniLM or MediaPipe Text Embedder |
| `index/` store | IndexedDB with a cosine scan and term coverage | Encrypted SQLite with vector search, or ObjectBox |
| `ai/` | Pattern-based facts, picked by question type | Quantized 1B to 3B SLM over the retrieved text |
| `voice/` | Browser on-device speech, or offline keyboard dictation | Android on-device `SpeechRecognizer` |

## Round 2 in Kotlin

The same seams, as interfaces for the native app:

```kotlin
interface OcrEngine { suspend fun recognize(image: Bitmap): OcrResult }
interface Embedder { val dims: Int; suspend fun embed(text: String): FloatArray }
interface VectorStore {
    suspend fun put(item: MemoryItem)
    suspend fun search(vector: FloatArray, query: String, limit: Int = 5): List<Hit>
}
interface AnswerEngine { suspend fun answer(query: String, hits: List<Hit>): Answer }
```

Two things worth carrying over:

- **Keep the extractor next to the SLM.** It is instant, and it gives exact values for PNRs, amounts and dates. Use the SLM for questions it cannot answer.
- **Keep the "not found" threshold.** `ranker.js` weighs rare question words heavily, so a question about something that was never saved does not get a wrong answer.

`tests/recall.test.mjs` holds the question set. Reuse it to check the new engines.

## How "0 KB Cloud Traffic" is measured

The page's Content Security Policy blocks every origin except the app's own. `privacy/trafficMeter.js` also counts any request to another origin that the browser reports, and the bar turns red if there is one. The app's own files come from the server you opened it from and are not counted.
