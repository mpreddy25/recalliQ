// The one place engines are chosen. Phase 2 swaps these lines.
import { TesseractOcr } from './ocr/tesseractOcr.js';
import { HashEmbedder } from './index/hashEmbedder.js';
import { IdbVectorStore } from './index/idbVectorStore.js';
import { FieldAnswerer } from './ai/fieldAnswerer.js';

export const createEngines = () => ({
  ocr: new TesseractOcr(),
  embedder: new HashEmbedder(),
  store: new IdbVectorStore(),
  answerer: new FieldAnswerer(),
});
