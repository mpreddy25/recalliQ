# CLAUDE.md: ReCalliQ

## What it is
ReCalliQ is a private, on-device memory app for Android phones. It does semantic search and Q&A over screenshots, photos, receipts, PDFs, SMS and notes. Users ask in plain language or by voice and get the answer plus the source file, even in Airplane Mode.

## Non-negotiables
- **Works fully in Airplane Mode; the user's data never leaves the phone.** OCR, indexing, search and answers must never need the network. The internet is used only for downloads the user starts: AI models now (`ModelDownloadWorker`), app updates later. Never add cloud APIs, analytics or network SDKs. Keep `network_security_config.xml` limited to the download host, and keep ML Kit's usage reporting removed in the manifest.
- **Any recent Android phone:** minSdk 29, tuned for Android 14–17. No brand- or chip-specific code paths outside the backend ladder. Features scale by `DeviceTier` (Lite < 6 GB, Standard 6–8 GB, Plus ≥ 8 GB).
- **Efficient:** heavy work in short WorkManager batches with battery/thermal constraints; the language model loads on demand and unloads when idle; UI stays smooth on mid-range phones.

## Architecture (details in docs/ARCHITECTURE.md)
- Kotlin + Jetpack Compose (Material 3), Hilt, Room on SQLCipher (FTS5 + int8 vectors).
- ML Kit Text Recognition (bundled) for OCR; PDF text layer with OCR fallback.
- Embeddings: built-in `ConceptHashEmbedder` now, EmbeddingGemma (imported) later.
- Language model: LiteRT-LM (`LiteRtLmAnswerEngine`), backend ladder NPU → GPU → CPU, Gemma 3 1B / Gemma 4 E2B by tier.
- Modules: `:app`, `:core-domain` (pure Kotlin, no Android imports), `:core-data`. Package `app.recalliq`.

## Current phase
Phase 2 of 6 (local LLM + device tiers). See the phased plan in docs/ARCHITECTURE.md §12.

## Rules for Claude
- Reuse existing ports and classes; do not duplicate code or re-research what ARCHITECTURE.md already settles.
- Keep engines behind domain interfaces so they can be swapped without touching the UI.
- Before adding a dependency, confirm it runs fully offline on Android.
- `prototype-web/` is frozen reference code.
