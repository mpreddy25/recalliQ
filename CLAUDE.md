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
- **HackTracker Efficiency (60% of Final Score):** At the finale, a background profiler measures battery drain, heat, CPU/GPU load, memory, and frame rate.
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

## 5. Coding & Collaboration Rules for Claude
- Keep code modular with clean separation between `ui/`, `ocr/`, `index/`, and `ai/` layers so we can swap lightweight Phase 1 engines for full NPU/SLM engines in Phase 2 without rewriting the UI.
- Always prioritize working, testable code over boilerplate.
- Before adding any dependency, verify it supports **100% offline Android execution**.
