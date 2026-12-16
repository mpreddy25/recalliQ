/**
 * The seams between layers. Everything crossing them is async and JSON-friendly
 * (images travel as Blobs), so an engine can be replaced by a native bridge or a
 * Kotlin port without touching ui/. engines.js is the only place that picks one.
 *
 * @typedef {{text: string, x: number, y: number, w: number, h: number}} Word  image pixels
 * @typedef {{text: string, confidence: number, words: Word[]}} OcrResult
 *
 * @typedef {Object} MemoryItem
 * @property {string} id
 * @property {'photo'|'screenshot'} source
 * @property {string} savedAt           ISO date
 * @property {string} kind              receipt, bill, travel, wifi, contact or note
 * @property {string} title
 * @property {OcrResult} ocr
 * @property {Field[]} fields           facts pulled out of the text at index time
 * @property {string} [image]           bundled sample URL
 * @property {Blob}   [blob]            imported image
 * @property {Float32Array} [vector]
 *
 * @typedef {{key: string, label: string, value: string}} Field
 * @typedef {{item: MemoryItem, score: number, coverage: number}} Hit
 * @typedef {{found: boolean, value?: string, label?: string, sentence: string, item?: MemoryItem}} Answer
 *
 * @typedef {Object} OcrEngine          Phase 2: ML Kit Text Recognition
 * @property {string} name
 * @property {() => Promise<void>} init
 * @property {(image: Blob) => Promise<OcrResult>} recognize
 *
 * @typedef {Object} Embedder           Phase 2: quantized MiniLM / MediaPipe Text Embedder
 * @property {string} name
 * @property {number} dims
 * @property {(text: string) => Promise<Float32Array>} embed
 *
 * @typedef {Object} VectorStore        Phase 2: encrypted SQLite + sqlite-vec, or ObjectBox
 * @property {string} name
 * @property {() => Promise<void>} open
 * @property {(item: MemoryItem) => Promise<void>} put
 * @property {() => Promise<MemoryItem[]>} all
 * @property {(vector: Float32Array, query: string, limit?: number) => Promise<Hit[]>} search
 * @property {() => Promise<void>} clear
 *
 * @typedef {Object} AnswerEngine       Phase 2: quantized 1B-3B SLM over the retrieved text
 * @property {string} name
 * @property {(query: string, hits: Hit[]) => Promise<Answer>} answer
 */
export {};
