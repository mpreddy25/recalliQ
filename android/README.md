# ReCalliQ Android

Design and phased plan: [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md).

## Modules

| Module | What it holds | Android? |
|---|---|---|
| `:core-domain` | Models, ports (interfaces), use cases, fact extractor, ranker, fast-path answerer, privacy filter | No, pure Kotlin |
| `:core-data` | Room on SQLCipher (FTS5 + int8 vectors), Keystore key, ML Kit OCR, image decoding, sample seeder | Yes |
| `:app` | Compose UI (Ask, Library, Item, Privacy & Performance), Hilt wiring, device tiers, LiteRT-LM answer engine, manifest with no `INTERNET` | Yes |

`:app` → `:core-data` → `:core-domain`. The domain never imports Android, ML Kit or Room.

## Build and run

1. Open `android/` in Android Studio (JDK 17+). Run `app` on a phone with Android 10 or newer.
2. On first launch five fictional sample items are indexed. Ask, for example, "When does my AC warranty expire?".
3. Tap **Add a photo or screenshot** to index your own image with on-device OCR.

```
./gradlew :core-domain:test        # JVM tests: recall questions, privacy and engine rules
./gradlew :app:assembleDebug
aapt dump permissions app/build/outputs/apk/debug/app-debug.apk   # no android.permission.INTERNET
```

## On-device language model (optional)

The app picks a tier from the phone's RAM (Privacy tab shows it):

| Tier | RAM | Model to import |
|---|---|---|
| Lite | < 6 GB | none, fast path only |
| Standard | 6–8 GB | Gemma 3 1B int4 `.litertlm` (~0.7 GB) |
| Plus | ≥ 8 GB | Gemma 4 E2B `.litertlm` (~2.6 GB), or the 1B model |

Download a `.litertlm` file on your computer (Hugging Face `litert-community`), copy it to the phone, then **Privacy → Import model file**. Or:

```
adb push gemma3-1b-it-int4.litertlm /sdcard/Download/
```

The engine tries NPU → GPU → CPU, remembers a backend that fails, and unloads the model after 60 s idle.
