# ReCalliQ: private, offline memory for your phone

ReCalliQ reads your screenshots, photos, receipts, PDFs and messages **on the device** and answers plain-language questions ("When does my AC warranty end?", "What was my flight PNR?") with the exact source. Everything works in Airplane Mode and your data never leaves the phone. The internet is used only to download AI models, when you ask for it.

- **Phones:** Android 10+ (API 29), tuned for Android 14–17. Features scale with RAM: every phone gets OCR, search and exact answers; 6 GB+ phones add an on-device language model.
- **Design and plan:** [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)

## Repository

| Path | What it is |
|---|---|
| `android/` | Native app: `:app` (Compose UI), `:core-domain` (pure Kotlin rules), `:core-data` (encrypted store, OCR). See [android/README.md](android/README.md) |
| `prototype-web/` | Earlier browser prototype, kept for reference. `npm test` runs the same recall questions as the Android tests |
| `docs/` | Architecture and phased plan |

## Quick start

Open `android/` in Android Studio and run `app` on a phone. Five fictional sample items are indexed on first launch; turn on Airplane Mode and ask a question.

## Third-party

The OCR engine and language data bundled in `prototype-web/web/vendor/` are Apache 2.0.
