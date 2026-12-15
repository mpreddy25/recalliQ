import Tesseract from '../../vendor/tesseract/tesseract.esm.min.js';
import { toOcrResult } from './ocrResult.js';

const VENDOR = new URL('../../vendor/tesseract/', import.meta.url).href;
const MAX_SIDE = 1600;

/** Tesseract in a Web Worker. Engine and language data are bundled with the app. */
export class TesseractOcr {
  name = 'Tesseract (bundled)';
  #worker;

  /** Loads everything up front so nothing has to be fetched once the phone is offline. */
  async init() {
    this.#worker ??= Tesseract.createWorker('eng', 1, {
      workerPath: `${VENDOR}worker.min.js`,
      corePath: `${VENDOR}tesseract-core-simd-lstm.wasm.js`,
      langPath: VENDOR.slice(0, -1),
      workerBlobURL: false,
      cacheMethod: 'none',
    });
    await this.#worker;
  }

  async recognize(image) {
    await this.init();
    const worker = await this.#worker;
    const { data } = await worker.recognize(image, {}, { text: true, blocks: true });
    return toOcrResult(data);
  }
}

/** Camera photos are far larger than OCR needs. Also bakes in EXIF rotation. */
export async function shrink(file) {
  const bitmap = await createImageBitmap(file);
  const scale = Math.min(1, MAX_SIDE / Math.max(bitmap.width, bitmap.height));
  const canvas = document.createElement('canvas');
  canvas.width = Math.round(bitmap.width * scale);
  canvas.height = Math.round(bitmap.height * scale);
  canvas.getContext('2d').drawImage(bitmap, 0, 0, canvas.width, canvas.height);
  bitmap.close();
  return new Promise((ok) => canvas.toBlob(ok, 'image/jpeg', 0.9));
}
