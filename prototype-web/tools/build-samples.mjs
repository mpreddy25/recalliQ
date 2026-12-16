// Renders tools/samples.html to images, then runs the same OCR engine the app uses
// over them. The seeded index is therefore real OCR output, not typed-in text.
// Needs `npm install` and a local Google Chrome.
import { chromium } from 'playwright-core';
import { createWorker } from 'tesseract.js';
import { writeFile } from 'node:fs/promises';
import { dirname } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { toOcrResult } from '../web/js/ocr/ocrResult.js';

const here = dirname(fileURLToPath(import.meta.url));
const out = `${here}/../web/samples`;
const SEEDS = [
  ['ac-bill', 'photo', '2026-04-14'], ['upi-receipt', 'screenshot', '2026-12-12'],
  ['flight-pnr', 'screenshot', '2026-12-08'], ['wifi-password', 'photo', '2026-12-05'],
  ['business-card', 'photo', '2026-11-28'],
];
const IMPORT_ONLY = 'electricity-bill'; // for the live import shot, not preloaded

const browser = await chromium.launch({ channel: 'chrome' });
const page = await browser.newPage({ deviceScaleFactor: 2, viewport: { width: 800, height: 900 } });
await page.goto(pathToFileURL(`${here}/samples.html`).href);
for (const id of [...SEEDS.map((s) => s[0]), IMPORT_ONLY]) {
  await page.locator(`#${id}`).screenshot({ path: `${out}/${id}.jpg`, type: 'jpeg', quality: 88 });
}
await browser.close();

const worker = await createWorker('eng', 1, { langPath: `${here}/../web/vendor/tesseract`, cacheMethod: 'none' });
const items = [];
for (const [id, source, savedAt] of SEEDS) {
  const { data } = await worker.recognize(`${out}/${id}.jpg`, {}, { text: true, blocks: true });
  items.push({ id, source, savedAt, image: `samples/${id}.jpg`, ocr: toOcrResult(data) });
  console.log(`--- ${id} (${Math.round(data.confidence)}%)\n${data.text}`);
}
const extra = await worker.recognize(`${out}/${IMPORT_ONLY}.jpg`);
console.log(`--- ${IMPORT_ONLY}\n${extra.data.text}`);
await worker.terminate();
await writeFile(`${out}/seed.json`, JSON.stringify(items));
