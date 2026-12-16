import { extract } from '../ai/extractor.js';

/** Index and ask. Knows the contracts, not the engines behind them. */
export class MemoryPipeline {
  constructor({ ocr, embedder, store, answerer }) {
    Object.assign(this, { ocr, embedder, store, answerer });
  }

  /** Adds an item whose text is already known. */
  async index(base) {
    const item = { ...base, ...extract(base.ocr.text) };
    item.vector = await this.embedder.embed(`${item.title} ${item.kind} ${item.ocr.text}`);
    await this.store.put(item);
    return item;
  }

  /** Reads an image and indexes it. Returns null when there is no readable text. */
  async importImage(blob, source) {
    const started = performance.now();
    const ocr = await this.ocr.recognize(blob);
    const ocrMs = performance.now() - started;
    if (!/[A-Za-z0-9]{3}/.test(ocr.text)) return { item: null, ocrMs };
    const id = `import-${Date.now()}`;
    return { item: await this.index({ id, source, blob, ocr, savedAt: new Date().toISOString() }), ocrMs };
  }

  async ask(query) {
    const started = performance.now();
    const hits = await this.store.search(await this.embedder.embed(query), query);
    const answer = await this.answerer.answer(query, hits);
    return { answer, hits, ms: performance.now() - started };
  }
}
