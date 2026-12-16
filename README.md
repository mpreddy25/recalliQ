# ReCalliQ — Private On-Device Phone Memory

**Track:** Productivity | **Event:** iQOO Builders Cup (India Edition)

ReCalliQ turns your phone's chaotic screenshots, UPI receipts, PDFs, and document photos into an instant, **100% offline** searchable memory, with zero cloud uploads.

## Pitch Deck & Demo

- **Round 1 Pitch Deck:** [View PDF](./docs/recalliQ_round1_deck.pdf)
- **Demo Video:** [Watch Demo](./docs/recalliQ_demo.mp4)

## The Problem

Every smartphone is a graveyard of 5,000+ screenshots, payment receipts, warranty bills, and PDFs. Cloud AI assistants can't solve this because users refuse to upload private financial and ID documents to external servers, and cloud search fails without internet.

## Round 2: Native Android App

The native app is in [`android/`](./android). Open that folder in Android Studio and run `app`. It works on first launch with no setup and no internet: five fictional sample items are indexed, and you can add your own photos. See [android/README.md](./android/README.md).

## Try the Round 1 Prototype

You need [Node.js](https://nodejs.org). There is nothing to install.

```
cd prototype-web
npm start
```

Open http://localhost:5173 in Chrome, wait for "Ready", turn on Airplane Mode, and ask:

- When does my AC warranty expire?
- What's my flight PNR?
- What was the Wi-Fi password at the cafe?
- How much did I pay Lakshmi Kirana?
- What is Priya's phone number?

Then tap **+**, add [this electricity bill](./prototype-web/web/samples/electricity-bill.jpg), and ask when it is due.

To use a phone on the same Wi-Fi, run `npm run phone` and open the address it prints. All sample data is fictional.

## What Works Today, and What Is Next

| | Round 1 prototype (web) | Round 2 and finale (native Android) |
|---|---|---|
| Reading text | Real OCR on the device, photos and screenshots | ML Kit, plus PDFs |
| Search | Local index, typo tolerant | Learned embeddings in an encrypted vector store |
| Answers | Exact facts with the source highlighted | Quantized 1B–3B SLM |
| Voice | On-device browser speech or offline keyboard dictation | On-device Android speech |
| Capture | Add a photo or screenshot | Automatic, in battery-aware bursts |

The layers are separate so each engine can be replaced on its own. See [Architecture](./docs/ARCHITECTURE.md).

## Designed for the iQOO 16

- **Snapdragon 8 Elite Extreme Gen 6 NPU + 16GB RAM:** to run quantized OCR, embeddings, and SLM inference on the device.
- **50MP camera:** sharp capture of faded thermal receipts and fine print.
- **Battery and thermal aware:** burst-only indexing to keep load, heat, and battery drain low.

## Development

| Folder | What it is |
|---|---|
| `android/` | Round 2 native app: `:app`, `:core-domain`, `:core-data` |
| `prototype-web/` | Round 1 web prototype. `npm test` there runs the recall tests; its OCR engine and language data (Apache 2.0) are in `web/vendor/` |
| `docs/` | Pitch deck, demo video, [architecture](./docs/ARCHITECTURE.md) |
| `video/` | Scripts that build the demo video |

`cd android && ./gradlew :core-domain:test` runs the same recall questions against the Kotlin engine.
