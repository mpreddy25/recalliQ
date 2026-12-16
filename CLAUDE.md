# CLAUDE.md — ReCalliQ (iQOO Builders Cup)

## 1. Project Identity & Hackathon Context
- **App Name:** ReCalliQ — Private On-Device Phone Memory
- **Team Name:** ReCalliQ (same as the app, so do not repeat it next to the app name)
- **Event:** iQOO Builders Cup – India Edition (Dec 2026)
- **Track:** Productivity ("manage time and information")
- **Core Value Prop:** 100% offline, private semantic search across a phone's local clutter (screenshots, camera photos, UPI receipts, PDFs, and notes). Users ask in plain language or by voice and get instant answers + source files—even in Airplane Mode.

## 2. Non-Negotiable Constraints (Hackathon Rubric)
- **Airplane Mode Test:** Core indexing, OCR, search, and Q&A MUST work 100% offline. Never default to cloud APIs (OpenAI, Gemini API, etc.) for core retrieval or privacy-sensitive data.
- **Target Hardware (Finale):** iQOO 16 (Snapdragon 8 Elite Extreme Gen 6, 16GB LPDDR5X RAM, UFS 4.1 storage, 50MP OIS camera, Android 17).
- **On-phone judging (60 points):** working solution on the iQOO 16 (30) + use of AI and the phone (20) + HackTracker performance and integrity (10). HackTracker is a background profiler measuring battery drain, heat, CPU/GPU load, memory, and frame rate. Do not describe HackTracker as 60% of the score.
  - Run indexing in short, battery-aware bursts (or WorkManager idle/charging jobs)—never continuous heavy polling.
  - Keep UI smooth (60/120+ fps) and unload heavy models from RAM when idle.

## 3. Target Architecture (Native Android)
- **Language / UI:** Kotlin + Jetpack Compose (Material 3, dark-first flagship aesthetic).
- **On-Device OCR:** Google ML Kit Text Recognition (bundled, offline) for screenshots/photos + Android `PdfRenderer` / PDFBox for PDFs.
- **Local Vector Store:** SQLite / Room with lightweight local vector similarity (or ObjectBox / sqlite-vec) stored encrypted on device.
- **On-Device AI / Embeddings & SLM:**
  - Embeddings: Lightweight quantized sentence embedding model (e.g., MiniLM / MediaPipe Text Embedder via LiteRT/ONNX).
  - Answer Extraction / SLM: Quantized 1B–3B local model (e.g., Gemma / Qwen via MediaPipe LLM Inference API or llama.cpp/ExecuTorch) for synthesizing natural-language answers from retrieved snippets.
- **Voice Input:** Android offline `SpeechRecognizer` (or Whisper.cpp tiny).

## 4. Current Phase & Immediate Priorities

### Phase 1: Round 1 Submission (Deadline: Tonight, Dec 15)
- **Goal:** Ship a clean GitHub repo (`README.md`, `docs/recalliQ_round1_deck.pdf`) + a sharp **60–90 second demo video**.
- **What to build right now:** Do NOT waste hours debugging NPU quantization tonight. Build a sleek, fast, working **Android (or mobile-first) interactive prototype** with realistic sample Indian data (UPI receipts, AC warranty bill, flight PNR screenshot, Wi-Fi password photo) that demonstrates:
  1. Turning on **Airplane Mode**.
  2. Capturing/importing a photo or screenshot -> instant local OCR extraction.
  3. Asking a natural-language/voice query -> instant answer + exact source card in <1s.
  4. A clean "On-Device Privacy & Performance" badge showing 0 KB network traffic.

### Phase 2: Round 2 Prototype (Dec 16–20)
- Replace any mocked/lightweight search with full on-device ML Kit OCR + real local vector embeddings + quantized SLM inference.
- Add background WorkManager indexing for new screenshots/downloads.
- Benchmark latency, RAM, and battery usage via ADB.

### Phase 3: Bengaluru Finale (Dec 26–27 on iQOO 16)
- Tune model quantization & NPU delegation for Snapdragon 8 Elite Gen 6.
- Optimize for HackTracker (minimal thermal throttling, low background drain).

### Repository layout (since Dec 16)
- `android/` Round 2 native app, 3 modules: `:app` (Compose UI, Hilt, manifest without INTERNET), `:core-domain` (pure Kotlin ports, use cases, rules), `:core-data` (Room/SQLCipher, ML Kit). Round 2 scope is in `docs/ARCHITECTURE.md` §0.
- `prototype-web/` Round 1 web prototype (frozen). `docs/` deck and video: do not modify.

## 5. Coding & Collaboration Rules for Claude
- Keep the domain (`:core-domain`) free of Android imports. Engines sit behind its ports and are chosen only in `app/.../di/AppModule.kt`, so lightweight engines can be swapped for NPU/SLM engines without touching the UI.
- Commit as `PRASANTH REDDY M <prasanthreddy.maddala@gmail.com>` (set in this repo's git config).
- Always prioritize working, testable code over boilerplate.
- Before adding any dependency, verify it supports **100% offline Android execution**.
