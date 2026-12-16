# ReCalliQ: Round 2 Architecture (Native Android)

> Status: **Approved Dec 16 with Round 2 scope cuts** (see §0). Sections 2–13 describe the full target; §0 says what Round 2 actually builds.
> Target: iQOO 16 (Snapdragon 8 Elite Extreme Gen 6, 16 GB RAM, UFS 4.1, OriginOS 7)
> Rounds: Prototype Dec 16–20, Top 15 Dec 22, Finale in Bengaluru Dec 26–27

---

## 0. Round 2 scope (approved Dec 16)

The architecture below is the target for the finale. For the 5-day prototype round (Dec 16–20) we keep the same ports and principles, and cut scope:

| # | Decision | Round 2 | Later (finale or after) |
|---|---|---|---|
| 1 | **Modules** | 3 Gradle modules: `:app` (UI, DI, manifest), `:core-domain` (pure Kotlin ports, use cases, rules), `:core-data` (Room/SQLCipher, ML Kit, connectors). Same interfaces as §2.4 | Split into feature/ml modules only if build times demand it |
| 2 | **Hardware target** | LiteRT-LM on **GPU with CPU fallback**, on our current Android phone | Qualcomm NPU backend enabled behind the same `AnswerEngine` once we have the iQOO 16 (Dec 26) |
| 3 | **Sources** | MediaStore screenshots and photos, PDFs (text layer, OCR fallback), SMS (UPI, bills, travel; **OTPs dropped**), CameraX scan, Share-to-ReCalliQ | Office/EML/VCF parsers, NotificationListener chats, Contacts, Calendar, Quick Settings tile, widget |
| 4 | **Screens** | 4 polished screens: **Ask**, **Answer** (source highlight), **Library**, **Privacy & Benchmark dashboard**, plus local warranty and bill reminders | Smart collections, vault, settings polish, onboarding flow |
| 5 | **Works out of the box** | APK bundles ML Kit OCR, the fact extractor, FTS5 and a small built-in embedder, so search and exact answers work on first launch. A one-tap **"Import model file"** picker adds the SLM (and EmbeddingGemma); without it, answers fall back to the fast path | Play Asset Delivery packs |
| 6 | **Vector math** | Plain Kotlin int8 cosine (thousands of chunks in under 15 ms). **No JNI/NDK** | NEON kernel only if profiling shows a bottleneck |

**Rubric wording.** The on-phone part of judging (60 points) is split into a working solution on the iQOO 16 (30), use of AI and the phone (20), and HackTracker performance and integrity (10). Efficiency still matters for all three, but we should not claim "HackTracker is 60%" in the README or pitch.

## 1. What ReCalliQ is, in one line

A private memory for your whole phone. It reads your screenshots, photos, SMS, chats, PDFs and documents **on the device**, and answers plain-language or voice questions ("When does my AC warranty end?", "How much did I spend at Lakshmi Kirana in November?") with the exact source, **with no internet at all**.

### Design goals, in priority order

1. **Offline and private by construction.** The release APK does not declare the `INTERNET` permission, so it cannot send data even if a bug tried to.
2. **Efficient.** Battery, heat, CPU/GPU, memory and frame rate are measured on the iQOO 16 (HackTracker), and a smooth working app drives the rest of the on-phone score. Every choice below is weighed against that.
3. **Correct answers with proof.** Every answer shows its source, and the app says "not found" rather than guessing.
4. **Replaceable engines.** OCR, embeddings, the language model and the store sit behind interfaces, so each one can be swapped without touching the UI.

---

## 2. Clean architecture

We follow Clean Architecture with the Android "Now in Android" modular layout: the **domain** layer is pure Kotlin and knows nothing about Android, ML Kit or SQLite. Dependencies point inwards only.

### 2.1 Layers

```mermaid
flowchart TB
  subgraph UI["Presentation layer: Jetpack Compose + ViewModels (MVI)"]
    F1[feature:ask]
    F2[feature:library]
    F3[feature:item]
    F4[feature:sources]
    F5[feature:privacy]
    F6[feature:onboarding]
  end

  subgraph DOMAIN["Domain layer: pure Kotlin, no Android"]
    UC1[AskQuestionUseCase]
    UC2[IngestItemUseCase]
    UC3[SearchMemoriesUseCase]
    UC4[ScheduleRemindersUseCase]
    UC5[ForgetSourceUseCase]
    PORTS["Ports (interfaces):<br/>OcrEngine, DocumentParser, Embedder,<br/>MemoryRepository, VectorIndex,<br/>AnswerEngine, SourceConnector, SpeechInput"]
  end

  subgraph DATA["Data layer: repositories and adapters"]
    R1[MemoryRepositoryImpl]
    R2[HybridSearchIndex]
    C1[Source connectors]
  end

  subgraph INFRA["Infrastructure: frameworks and models"]
    DB[("Room on SQLCipher<br/>FTS5 + vector BLOBs")]
    OCR[ML Kit Text Recognition v2]
    PDF[PdfRenderer / PdfBox-Android]
    EMB[EmbeddingGemma on LiteRT]
    LLM[Gemma on LiteRT-LM<br/>NPU, then GPU, then CPU]
    ASR[Android on-device SpeechRecognizer]
    WM[WorkManager]
    KS[Android Keystore]
  end

  UI --> DOMAIN
  DATA --> DOMAIN
  DATA --> INFRA
```

The arrows are compile-time dependencies. The domain defines the ports; the data and infrastructure layers implement them. Hilt wires the implementations in `:app`.

### 2.2 Gradle modules

> **Round 2:** collapsed to `:app`, `:core-domain`, `:core-data` (see §0). The graph below is the finale target.

```mermaid
flowchart LR
  app[":app<br/>DI, navigation, manifest"]

  subgraph feature
    ask[":feature:ask"]
    library[":feature:library"]
    item[":feature:item"]
    sources[":feature:sources"]
    privacy[":feature:privacy"]
    onboarding[":feature:onboarding"]
  end

  subgraph core
    domain[":core:domain"]
    model[":core:model"]
    data[":core:data"]
    database[":core:database"]
    designsystem[":core:designsystem"]
    common[":core:common"]
  end

  subgraph ml
    ocr[":ml:ocr"]
    docs[":ml:documents"]
    embed[":ml:embedding"]
    llm[":ml:llm"]
    speech[":ml:speech"]
  end

  subgraph ingest
    connectors[":ingest:connectors"]
    work[":ingest:work"]
  end

  app --> feature
  app --> work
  feature --> domain
  feature --> designsystem
  domain --> model
  data --> domain
  data --> database
  data --> ocr
  data --> docs
  data --> embed
  data --> llm
  connectors --> domain
  work --> data
  work --> connectors
  feature --> speech
```

Rules the build enforces:

- `:core:domain` and `:core:model` are plain Kotlin/JVM modules. They cannot import `android.*`.
- A `feature` module never depends on another `feature` module, and never on `:ml:*` or `:core:database` directly. It only sees use cases.
- Each `:ml:*` module exposes one interface implementation and hides its SDK, so swapping Gemma for Qwen, or ML Kit for PaddleOCR, touches one module.

### 2.3 Design principles we apply

| Principle | Where it shows up |
|---|---|
| Single responsibility | One connector per source, one parser per file type, one use case per user intent |
| Open/closed | Adding WhatsApp exports or a new file type means adding a `SourceConnector` or `DocumentParser`, with no edits to existing ones |
| Dependency inversion | Domain owns `Embedder`, `AnswerEngine`, etc. The ML modules implement them |
| Unidirectional data flow | Compose screens render an immutable `UiState`; user actions go to the ViewModel as intents |
| Fail closed on privacy | Unknown or sensitive content (OTPs, card numbers) is skipped or masked by default |
| Measure, then optimise | Macrobenchmark and Perfetto traces in CI before tuning |

### 2.4 Core domain contracts

```kotlin
// :core:domain
interface SourceConnector {                 // SMS, MediaStore, SAF folder, notifications, share sheet
    val kind: SourceKind
    fun changesSince(cursor: SyncCursor): Flow<RawItem>
}
interface DocumentParser {                  // PDF, DOCX, XLSX, PPTX, TXT, EML, VCF, chat export
    fun supports(mime: String): Boolean
    suspend fun parse(item: RawItem): ParsedDocument   // text blocks + page/box positions
}
interface OcrEngine { suspend fun recognize(image: ImageRef): OcrResult }
interface Embedder { val dims: Int; suspend fun embed(texts: List<String>, task: EmbedTask): List<FloatArray> }
interface VectorIndex {
    suspend fun upsert(chunks: List<IndexedChunk>)
    suspend fun search(query: Query, limit: Int = 8): List<Hit>   // hybrid: BM25 + vector
    suspend fun deleteBySource(sourceId: SourceId)
}
interface AnswerEngine { fun answer(question: String, hits: List<Hit>): Flow<AnswerToken> }
interface FactExtractor { fun extract(text: String): List<Fact> } // PNR, amount, date, UPI id, warranty
```

---

## 3. How data flows

### 3.1 Ingestion (background, battery aware)

```mermaid
flowchart LR
  subgraph Sources
    S1[Screenshots and photos<br/>MediaStore]
    S2[SMS inbox<br/>Telephony provider]
    S3[Chat notifications<br/>NotificationListener]
    S4[Chosen folders<br/>SAF: Downloads, Documents,<br/>WhatsApp Media]
    S5[Share to ReCalliQ<br/>any app]
    S6[In-app camera scan<br/>CameraX]
  end

  Sources --> Q[Ingestion queue<br/>content hash dedup]
  Q --> R{Type?}
  R -->|image| OCR[ML Kit OCR<br/>+ image labels]
  R -->|PDF| P[PDF text layer<br/>OCR fallback per page]
  R -->|DOCX XLSX PPTX TXT| D[Lightweight XML/text parsers]
  R -->|SMS / chat| T[Message normaliser<br/>thread, sender, time]
  OCR --> PR[Privacy filter<br/>drop OTPs, mask Aadhaar/PAN/cards]
  P --> PR
  D --> PR
  T --> PR
  PR --> FX[Fact extractor<br/>amounts, dates, PNR, UPI, expiry]
  PR --> CH[Chunker ~256 tokens]
  CH --> EM[EmbeddingGemma<br/>batched on NPU/GPU]
  EM --> DB[(Encrypted store<br/>FTS5 + vectors)]
  FX --> DB
  FX --> REM[Reminders<br/>warranty, bill due, travel]
```

- **Initial scan:** user-started, shown as a progress card, run as a short foreground job so Android does not kill it. It processes newest items first, so the app is useful within a minute.
- **Incremental:** a `ContentObserver` on MediaStore and the SMS provider enqueues new items. WorkManager drains the queue with constraints `batteryNotLow`, and heavy OCR/embedding batches prefer `requiresCharging` or `deviceIdle`.
- **Thermal guard:** `PowerManager.getThermalHeadroom()` and the thermal status listener pause the queue when the phone is warm.
- **Idempotent:** each item has a content hash and a source cursor, so a killed job resumes without duplicates.

### 3.2 Asking a question

```mermaid
sequenceDiagram
  actor U as User
  participant UI as Ask screen
  participant UC as AskQuestionUseCase
  participant IX as HybridSearchIndex
  participant FX as FactExtractor
  participant LM as Gemma (LiteRT-LM)

  U->>UI: "When does my AC warranty expire?" (typed or voice)
  UI->>UC: ask(question)
  UC->>IX: search(query) BM25 + vector, fused with RRF
  IX-->>UC: top hits with scores and source boxes
  alt confidence below threshold
    UC-->>UI: "Not found in your phone" + closest items
  else a stored fact answers it (PNR, amount, date)
    UC->>FX: match question type to stored facts
    FX-->>UC: exact value (under 100 ms)
    UC-->>UI: answer + highlighted source
  else needs reasoning or a summary
    UC->>LM: prompt with top 3–5 snippets only
    LM-->>UI: streamed answer with citations [1][2]
  end
```

The fast path (facts and search) answers most questions in under 200 ms without loading the language model at all. The model is loaded only for questions that need it, and unloaded after 60 s idle. That is the single biggest lever for the HackTracker score.

---

## 4. Tech stack and why

| Area | Choice | Why this one | Considered instead |
|---|---|---|---|
| Language | **Kotlin 2.x**, coroutines, Flow | Official Android language, structured concurrency for background work | Java (verbose), Flutter (extra layer between us and NPU/ML SDKs) |
| UI | **Jetpack Compose + Material 3**, dark first | Modern, fast to build, Baseline Profiles keep 120 fps scrolling | XML views |
| Architecture | **MVI ViewModels + Clean Architecture modules** | Testable domain, engines swappable per module | Single module MVVM (fast now, painful at finale) |
| DI | **Hilt** | Standard, compile-time checked, works with WorkManager | Koin (runtime errors), manual DI |
| Navigation | **Navigation Compose (type-safe routes)** | Official, deep links for widget and share target | Voyager |
| Database | **Room on SQLCipher** | Encrypted at rest, Room gives migrations and Flow queries | Plain SQLite (not encrypted), Realm (deprecated) |
| Keyword search | **SQLite FTS5** (BM25) | Exact names, PNRs and numbers match perfectly, tiny cost | Vector-only search (misses exact tokens) |
| Vector search | **Int8 vectors in Room BLOBs + brute-force cosine in plain Kotlin** (no JNI in Round 2) | Simplest, inside the same encrypted DB, 50k chunks × 256 dims scans in ~10–20 ms | ObjectBox 4 HNSW (fast at 1M+, but a second store to encrypt); sqlite-vec (extension loading into SQLCipher on Android is a build risk) |
| Background work | **WorkManager** + `ContentObserver` | Battery and charging constraints, survives reboots | Always-on service (kills battery, fails HackTracker) |
| Encryption keys | **Android Keystore** (StrongBox when present) + **BiometricPrompt** | Key never leaves secure hardware | Key in SharedPreferences |
| Camera | **CameraX** | Lifecycle aware, works on the 50 MP sensor | Camera2 directly |
| Images | **Coil 3** with downsampled thumbnails | Low memory, Compose native | Glide |
| ML runtime | **LiteRT (TensorFlow Lite) + LiteRT-LM** | Google's on-device runtime with Qualcomm NPU, GPU and CPU backends; ships Gemma and EmbeddingGemma | ONNX Runtime + QNN EP, ExecuTorch, llama.cpp (all viable, see §5.4) |
| Profiling | **Macrobenchmark, Perfetto, Android Studio Power Profiler, `dumpsys batterystats`** | Same signals HackTracker measures | — |
| Tests | JUnit5, Turbine, Robolectric, Compose UI tests, a **recall test set** reused from Round 1 | Domain is pure Kotlin so most tests run on the JVM in seconds | — |

---

## 5. Models: what we run and why

All models run on the device. None are downloaded by the app at runtime (see §7.1 on how they get onto the phone).

### 5.1 Summary

| Job | Model | Size on disk | Runs on | Why |
|---|---|---|---|---|
| Text from images | **ML Kit Text Recognition v2**, bundled, Latin + Devanagari | ~4–10 MB per script | CPU/GPU, managed by ML Kit | Fully offline when bundled, fast on receipts and screenshots, returns line boxes we use to highlight the answer |
| Text from PDFs | **PDF text layer** (PdfRenderer text APIs on newer Android, PdfBox-Android fallback), OCR per page only when a page has no text | 0 | CPU | Most PDFs already have text, so skip OCR and save battery |
| What is in a photo | **ML Kit Image Labeling** (bundled) | ~6 MB | CPU | Lets "photo of my car's number plate" or "dog at the beach" match photos with little or no text |
| Meaning of text (embeddings) | **EmbeddingGemma (~300M), int8, Matryoshka truncated to 256 dims** | < 200 MB | NPU or GPU via LiteRT | Best-in-class small multilingual embedder (100+ languages, so Hindi and Hinglish queries work), 2K token context, built for phones |
| Answers in natural language | **Gemma 3 1B (int4) on the Hexagon NPU** for speed and battery, with **Gemma 4 E2B on the GPU** for harder questions | 0.66 GB / 2.6 GB | NPU / GPU / CPU fallback | See §5.3 |
| Voice in | **Android on-device `SpeechRecognizer`** (`createOnDeviceSpeechRecognizer`) | system | system | No extra model, English and Hindi packs available offline; whisper.cpp tiny as fallback |
| Voice out (optional) | Android `TextToSpeech` with offline voices | system | system | Reads the answer aloud while driving or cooking |
| Exact facts | **Our own rule-based extractor** (from Round 1) | 0 | CPU | Instant and exact for PNRs, amounts, UPI ids, dates, IFSC, expiry dates. A language model is slower and can mistype a digit |

### 5.2 Embeddings: EmbeddingGemma

- **Why not MiniLM?** all-MiniLM-L6 is tiny (22M) but English only and weaker on retrieval. Our users write and search in English, Hindi and Hinglish.
- **Why truncate to 256 dims?** EmbeddingGemma is trained with Matryoshka learning, so 256 dims keeps most of the quality at a third of the storage and search cost. Stored as int8, 50,000 chunks take about 13 MB.
- **Upgrade path:** EmbeddingGemma 2 is now in LiteRT-LM. It is larger, so we will benchmark it on the iQOO 16 and only switch if the recall gain is worth the battery.
- **Hybrid search** (BM25 + vectors, fused with Reciprocal Rank Fusion) is what makes this robust: vectors catch meaning ("cooling machine bill" finds "AC invoice"), BM25 catches exact tokens ("PNR X7K2LM").

### 5.3 The language model (SLM) and the Snapdragon NPU

| Option | Size | Speed (public numbers) | Strengths | Risks |
|---|---|---|---|---|
| **Gemma 3 1B int4, LiteRT-LM on Qualcomm NPU** | 658 MB | Google publishes NPU builds per Snapdragon SoC | Lowest power per token, frees GPU so the UI stays smooth, best for HackTracker | Published NPU builds list SM8750/8650/8550 today. The iQOO 16's newer chip needs its own ahead-of-time compiled build via the QAIRT SDK. Must verify on day 1 |
| **Gemma 4 E2B, LiteRT-LM on GPU** | 2.58 GB | ~52 tok/s decode, 0.3 s to first token on a Galaxy S26 Ultra GPU | Much better reasoning and multilingual answers, also multimodal | 2.6 GB RAM while loaded, higher power. Load only on demand |
| Qwen 3 1.7B / Llama 3.2 1B via Qualcomm Genie (AI Hub) | ~1–1.2 GB | Qualcomm's own NPU runtime | Strong NPU support from Qualcomm | Different runtime, more integration work |
| llama.cpp (GGUF Q4) | ~0.8–1.5 GB | CPU only on Android in practice | Easy, any model | CPU heavy, more heat: bad for HackTracker |

**Decision:** one `AnswerEngine` interface, with a runtime **backend ladder: NPU → GPU → CPU**. In Round 2 the NPU rung is an empty slot: we build and test on GPU/CPU on our own phone, and enable the NPU build when we have the iQOO 16.

1. Default: Gemma 3 1B int4 on the NPU, compiled for the iQOO 16's SoC.
2. If the NPU build is not ready by the finale, Gemma 4 E2B (or Gemma 3 1B) on the GPU.
3. CPU only as a last resort.

Prompts are small on purpose: the question plus the top 3–5 snippets (under 1,000 tokens), with an instruction to answer only from those snippets and cite them. This keeps time to first token low and stops the model from inventing answers.

### 5.4 Tradeoffs we accept

- **Bigger model vs battery:** we would rather answer 80% of questions with the instant fact path and search, and wake the SLM for the rest, than run a 4B model on every query.
- **OCR languages:** ML Kit v2 covers Latin and Devanagari scripts. Telugu, Tamil and Kannada text in images is not covered. PaddleOCR (PP-OCR mobile) would add them at ~10–20 MB and more CPU. We list it as a stretch goal, not a Round 2 promise.
- **Brute-force vector search:** perfect recall and no index to rebuild. It stays under 20 ms up to roughly 100k chunks. Beyond that we switch the `VectorIndex` to ObjectBox HNSW without touching anything else.

---

## 6. What we index: beyond screenshots

> **Round 2 builds:** screenshots and photos, PDFs, SMS (no OTPs), CameraX scan and Share-to-ReCalliQ. The other rows are the finale and post-hackathon roadmap.

| Source | How we read it | Permission | Notes |
|---|---|---|---|
| Screenshots and camera photos | MediaStore query + `ContentObserver` for new ones | `READ_MEDIA_IMAGES` (Android 14+ also supports partial access via `READ_MEDIA_VISUAL_USER_SELECTED`) | Screenshots first, then camera photos with text |
| PDFs, Word, Excel, PowerPoint, text, CSV, email files, contact cards | **Storage Access Framework**: the user picks folders once (Downloads, Documents, WhatsApp Media, Telegram), we keep a persistable read grant | none beyond the folder grant | Works on every Android version and passes Play review |
| "Search all storage" mode (demo build) | Walk shared storage | `MANAGE_EXTERNAL_STORAGE` (All files access) | Restricted on the Play Store, fine for a sideloaded hackathon build. Off by default |
| SMS (bank, UPI, bills, travel, delivery) | `Telephony.Sms` content provider + `SMS_RECEIVED` for new ones | `READ_SMS`, `RECEIVE_SMS` | **OTPs are never indexed.** Play only allows these for default SMS apps, so a Play release would use a "share SMS" or default-handler flow instead |
| Chats (WhatsApp, Telegram, Signal, RCS) | `NotificationListenerService` captures incoming message text; WhatsApp "Export chat" `.txt` via share sheet; media and documents via the SAF folder | Notification access (user toggles it in Settings) | No app exposes a chat API, so this is the honest, policy-safe route |
| Anything, from any app | **"Share to ReCalliQ"** target for text, links, images, PDFs | none | Also the fastest demo path |
| Paper documents | In-app scan with CameraX + OCR | `CAMERA` | Uses the 50 MP sensor for faded thermal receipts |
| Contacts (optional) | Resolve "Priya" to a phone number and to her messages | `READ_CONTACTS` | Only to link names; contacts are not uploaded anywhere (nothing is) |
| Calendar (optional) | Add warranty and bill reminders | `WRITE_CALENDAR` or our own notifications | Our own notifications need no extra permission besides `POST_NOTIFICATIONS` |

Every source is a separate `SourceConnector`, can be switched off on its own, and "Forget this source" deletes all its chunks, vectors and thumbnails.

---

## 7. Permissions and privacy

### 7.1 No internet permission

The release manifest **does not request `android.permission.INTERNET`**. Android then blocks every socket the app could open. This is stronger proof than a traffic meter, and judges can check it themselves with `aapt dump permissions`.

How models get onto the phone without internet (the app works without them, see §0 item 5):

- Hackathon build: a one-tap **Import model file** picker (Storage Access Framework) copies the `.litertlm` file into app storage. `adb push` works too. Until a model is imported, the app answers from the fast path.
- A real store release: Play Asset Delivery install-time packs. The Play Store downloads them, not our app, so the app still has no internet permission.

### 7.2 Full permission list

| Permission | Why | When we ask |
|---|---|---|
| `READ_MEDIA_IMAGES` / `READ_MEDIA_VISUAL_USER_SELECTED` | Screenshots and photos | Onboarding step "Photos and screenshots" |
| `READ_SMS`, `RECEIVE_SMS` | Bills, UPI and travel SMS | Only if the user turns on SMS |
| Notification listener access | Chat messages | Only if the user turns on chats |
| SAF folder grants | Documents | When the user adds a folder |
| `CAMERA` | Scanning paper | First time they tap Scan |
| `RECORD_AUDIO` | Voice questions | First tap on the mic |
| `POST_NOTIFICATIONS` | Warranty and due-date reminders, indexing progress | After the first reminder is found |
| `FOREGROUND_SERVICE_DATA_SYNC` | First full scan only | When the user starts the scan |
| `USE_BIOMETRIC` | App lock and the sensitive vault | Settings |
| `MANAGE_EXTERNAL_STORAGE` | Optional "scan everything" in the demo build | Advanced settings only |

Each request explains, in one sentence, what we read and that it never leaves the phone.

### 7.3 Privacy controls

- **Encrypted at rest:** SQLCipher database and encrypted thumbnails, key in Android Keystore (StrongBox when present).
- **Sensitive data:** OTPs are dropped. Aadhaar, PAN, card and account numbers are detected and masked in the UI, and shown only after biometric unlock.
- **No backups to cloud:** `allowBackup=false` and data extraction rules exclude everything.
- **`FLAG_SECURE`** on screens that show sensitive items, so they do not appear in screenshots or Recents.
- **No analytics or crash SDKs.** Logs stay on the device and are redacted.
- **User control:** per-source on/off, forget a source, forget one item, delete everything, export an encrypted backup to a local file.
- **Privacy dashboard:** live bytes sent (from `TrafficStats` for our UID, always 0), which models are loaded in RAM right now, and battery used by indexing today.

---

## 8. UI: screens and features

> **Round 2 builds four:** Ask, Answer, Library, Privacy & Benchmark dashboard, plus reminders. The rest are the finale target.

Dark-first Material 3, one-hand use, 120 fps target.

| # | Screen | What it does |
|---|---|---|
| 1 | **Onboarding** | Privacy promise, "turn on Airplane Mode and try it" tip, pick sources one by one, start first scan with a live progress card |
| 2 | **Ask (home)** | Big search bar with mic, suggested questions from your own data ("Bill due in 3 days"), recent memories, "0 KB sent" badge |
| 3 | **Answer** | Answer card first, then source cards with the matching line highlighted on the image, PDF page or SMS. "Open original", copy, share, set reminder. Shows "Not found" when unsure |
| 4 | **Library** | Everything indexed, as a timeline. Filter chips: Screenshots, Receipts, Bills, SMS, Chats, PDFs, Docs, Photos; date and amount filters |
| 5 | **Smart collections** | Auto-built folders: Bills and due dates, Warranties, Travel, IDs, Wi-Fi and passwords, Spending |
| 6 | **Item detail** | Original with OCR boxes, extracted fields (merchant, amount, date, expiry), related items, delete |
| 7 | **Sources and indexing** | Per-source toggles and counts, pause/resume, "only while charging", last run |
| 8 | **Privacy and performance** | Network bytes, model memory, battery and time per query, tokens per second, NPU/GPU/CPU in use |
| 9 | **Vault** | Sensitive items behind biometrics |
| 10 | **Settings** | App lock, languages, model choice (fast/smart), delete all, export |

Entry points outside the app: **home screen widget** ("Ask ReCalliQ"), **Quick Settings tile**, **share target**, and an **App Shortcut** for voice ask.

---

## 9. Performance plan for HackTracker

| Signal | What we do |
|---|---|
| Battery | Batch work under WorkManager constraints; heavy OCR/embedding preferably while charging; no polling; SLM loaded on demand only |
| Heat | Thermal headroom check pauses indexing; NPU preferred over GPU/CPU for embeddings and the SLM |
| CPU/GPU | Downscale images to ~1280 px long edge before OCR; skip OCR for PDFs with a text layer; dedupe by hash; embed in batches |
| Memory | Unload the SLM after 60 s idle; memory-map model files; thumbnails via Coil with size limits; `onTrimMemory` releases caches |
| Frame rate | Baseline Profiles, stable Compose state, lazy lists with keys, all ML off the main thread |
| Proof | A benchmark screen and an `adb` script that print: query latency p50/p95, mJ per query, indexing items/min, peak RAM, frame jank %. We show these numbers to judges |

---

## 10. Extra features that earn points

> **In Round 2:** 1 (reminders), 2 (provably offline), 7 (explainable answers) and 8 (benchmark mode). 3 (spend insights) if time allows, since SMS is in scope.

Ranked by (judge impact) ÷ (effort in Round 2).

1. **"Memory that reminds you."** Warranty expiry, bill due dates, flight check-in and insurance renewals found in receipts, SMS and PDFs become local reminders. Turns search into a proactive assistant. *High impact, low effort (the fact extractor already finds dates).*
2. **Provably offline.** No `INTERNET` permission, plus the live 0-byte meter. A one-line demo moment judges remember.
3. **Spend insights from UPI and bank SMS.** "How much did I spend on food in November?" answered from SMS and receipts, with a small monthly chart. Very relatable for Indian users.
4. **Hindi and Hinglish.** Ask "mera AC warranty kab khatam hoga?" and get the answer. EmbeddingGemma is multilingual and ML Kit reads Devanagari.
5. **Sensitive vault and auto-masking.** Aadhaar, PAN and card numbers detected and hidden behind biometrics.
6. **Storage cleanup.** Find duplicate and near-duplicate screenshots (perceptual hash) and old OTP screenshots, and free space. A measurable win.
7. **Explainable answers.** Every answer shows why it matched (highlighted line, the fact used, confidence), and says "not found" instead of guessing.
8. **Benchmark mode for judges.** On-screen tokens/s, ms per query, NPU in use, battery per query. Shows we took the efficiency rubric seriously.
9. **Ask from anywhere.** Widget, Quick Settings tile, share target, voice shortcut.
10. **Accessibility.** TalkBack labels, large text, voice answers via offline TTS.

Stretch (finale): Telugu/Tamil OCR via PaddleOCR, Gemma 4 multimodal "ask about this photo", encrypted phone-to-phone transfer over local Wi-Fi Direct.

---

## 11. Repository layout and the Round 1 prototype

The pitch deck, demo videos and `docs/` are untouched. Layout after the Day 1 cleanup:

```
recalliQ/
  android/                 # Round 2 native app (Gradle)
    app/                   #   :app          Compose UI, Hilt, manifest (no INTERNET)
    core-domain/           #   :core-domain  pure Kotlin: model, ports, use cases, fact extractor, ranker
    core-data/             #   :core-data    Room + SQLCipher, ML Kit OCR, connectors
  prototype-web/           # Round 1 web prototype, moved here unchanged (web/, tools/, tests/)
  docs/                    # deck, demo video, this document
  video/                   # demo video build scripts
  README.md
```

The Round 1 engine seams map one to one onto the Kotlin code:

| Round 1 (web) | Round 2 (Kotlin) |
|---|---|
| `ocr/tesseractOcr.js` | `OcrEngine` → `MlKitOcrEngine` |
| `index/hashEmbedder.js` | `Embedder` → `ConceptHashEmbedder` now, EmbeddingGemma once imported |
| `index/idbVectorStore.js` + `ranker.js` | `MemoryRepository` (Room/SQLCipher) + `HybridRanker` |
| `ai/extractor.js` | `RuleBasedFactExtractor` (ported, same tests) |
| `ai/fieldAnswerer.js` | `FastPathAnswerer` |
| `voice/localVoice.js` | Android on-device `SpeechRecognizer` |
| `privacy/trafficMeter.js` | No `INTERNET` permission + `TrafficStats` meter |
| `tests/recall.test.mjs` | `RecallTest` on the JVM, same questions |

## 12. Round 2 plan (Dec 16–20)

| Day | Goal |
|---|---|
| Dec 16 | Repo cleanup. 3-module skeleton, domain ports, ported fact extractor, ranker and fast-path answerer with the Round 1 recall tests passing. Room/SQLCipher schema, ML Kit OCR adapter, 4 screen shells, manifest with no `INTERNET` |
| Dec 17 | Ingestion: MediaStore screenshots/photos with WorkManager + thermal guard, PDF text layer + OCR fallback, SMS connector (OTP filter), Share-to-ReCalliQ |
| Dec 18 | FTS5 + vector hybrid search wired end to end, Answer screen with source box highlight, Library filters, CameraX scan |
| Dec 19 | Model import picker, LiteRT-LM GPU/CPU answers with citations, EmbeddingGemma, voice input, warranty and bill reminders |
| Dec 20 | Privacy & Benchmark dashboard numbers, Baseline Profile, efficiency report, Round 2 demo video and README |

## 13. Risks

| Risk | Mitigation |
|---|---|
| No published NPU build for the iQOO 16's SoC, and no iQOO 16 before Dec 26 | Round 2 runs on GPU/CPU; the NPU rung is a slot in the backend ladder, enabled at the finale |
| Gemma 4 E2B is 2.6 GB of RAM | Load on demand, unload after idle, default to the 1B model |
| SMS / all-files permissions are Play-restricted | Sideloaded hackathon build; SAF and share-sheet paths are Play-safe |
| OEM battery killers (OriginOS) stopping WorkManager | Short jobs, foreground service only for the first scan, guide to "allow background" in onboarding |
| A judge installs the APK without a model file | Fast path + FTS5 + built-in embedder work on first launch; model import is optional |

## Sources

- [LiteRT-LM on Qualcomm NPU (supported models and SoCs)](https://developers.google.com/edge/litert/next/litert_lm_npu)
- [Gemma 4 on LiteRT-LM (sizes and phone benchmarks)](https://developers.google.com/edge/litert-lm/models/gemma-4)
- [EmbeddingGemma announcement](https://developers.googleblog.com/en/introducing-embeddinggemma/)
- [LiteRT-LM embedding models (EmbeddingGemma 2)](https://developers.google.com/edge/litert-lm/embedding_models)
- [Unlocking peak performance on Qualcomm NPU with LiteRT](https://developers.googleblog.com/unlocking-peak-performance-on-qualcomm-npu-with-litert/)
- [ML Kit Text Recognition v2 languages](https://developers.google.com/ml-kit/vision/text-recognition/v2/languages)
- [ObjectBox on-device vector search](https://docs.objectbox.io/on-device-vector-search)
- [iQOO 16 announcement (Snapdragon 8 Elite Extreme Gen 6)](https://cxotoday.com/media-coverage/iqoo-16-announced-at-imc-2026-with-snapdragon-8-elite-extreme-gen-6/)
