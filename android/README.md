# ReCalliQ Android (Round 2)

Native Android app for the iQOO Builders Cup prototype round. Design: [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md).

## Modules

| Module | What it holds | Android? |
|---|---|---|
| `:core-domain` | Models, ports (interfaces), use cases, fact extractor, ranker, fast-path answerer, privacy filter | No, pure Kotlin |
| `:core-data` | Room on SQLCipher (FTS5 + int8 vectors), Keystore key, ML Kit OCR, image decoding, sample seeder | Yes |
| `:app` | Compose UI (Ask, Answer, Library, Privacy & Benchmark), Hilt wiring, manifest with no `INTERNET` | Yes |

`:app` → `:core-data` → `:core-domain`. The domain never imports Android, ML Kit or Room.

## Build and run

1. Open the `android/` folder in Android Studio (JDK 17 or newer). Accept any version upgrade it suggests.
2. Run the `app` configuration on a phone with Android 10 or newer.
3. On first launch five fictional sample items are indexed. Turn on Airplane Mode and ask, for example, "When does my AC warranty expire?".
4. Tap **Add a photo or screenshot** to index your own image with on-device OCR.

Command line:

```
./gradlew :core-domain:test        # JVM tests: the Round 1 recall questions, privacy and engine rules
./gradlew :app:assembleDebug
aapt dump permissions app/build/outputs/apk/debug/app-debug.apk   # no android.permission.INTERNET
```

## Day 1 status (Dec 16)

Done: modules, domain ports and use cases, ported extractor/ranker/answerer with passing tests, encrypted store with FTS5, ML Kit OCR adapter, photo import, four screens, offline manifest.

Next: MediaStore and SMS connectors with WorkManager (Dec 17), PDFs and CameraX scan (Dec 17–18), model import and LiteRT-LM answers, voice, reminders (Dec 19).
