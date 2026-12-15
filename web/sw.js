// Keeps a full copy of the app on the device so it opens with no network.
// Network first, so edits show up on reload; cached copy whenever that fails.
const CACHE = 'recalliq-v1';
const FILES = [
  './', 'app.css', 'icon.svg', 'manifest.webmanifest',
  'js/engines.js', 'js/core/pipeline.js', 'js/ocr/tesseractOcr.js', 'js/ocr/ocrResult.js',
  'js/index/text.js', 'js/index/hashEmbedder.js', 'js/index/ranker.js', 'js/index/idbVectorStore.js',
  'js/ai/extractor.js', 'js/ai/fieldAnswerer.js', 'js/voice/localVoice.js', 'js/privacy/trafficMeter.js',
  'js/ui/app.js', 'js/ui/highlight.js',
  'vendor/tesseract/tesseract.esm.min.js', 'vendor/tesseract/worker.min.js',
  'vendor/tesseract/tesseract-core-simd-lstm.wasm.js', 'vendor/tesseract/eng.traineddata.gz',
  'samples/seed.json', 'samples/ac-bill.jpg', 'samples/upi-receipt.jpg', 'samples/flight-pnr.jpg',
  'samples/wifi-password.jpg', 'samples/business-card.jpg',
];

self.addEventListener('install', (e) => {
  self.skipWaiting();
  e.waitUntil(caches.open(CACHE).then((c) => c.addAll(FILES)));
});
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()));
self.addEventListener('fetch', (e) => {
  if (e.request.method !== 'GET' || new URL(e.request.url).origin !== location.origin) return;
  e.respondWith((async () => {
    const cache = await caches.open(CACHE);
    try {
      const fresh = await fetch(e.request);
      if (fresh.ok) e.waitUntil(cache.put(e.request, fresh.clone()));
      return fresh;
    } catch {
      return (await cache.match(e.request, { ignoreSearch: true })) || Response.error();
    }
  })());
});
