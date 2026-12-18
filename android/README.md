# ReCalliQ Android

Design and phased plan: [docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md).

## Modules

| Module | What it holds | Android? |
|---|---|---|
| `:core-domain` | Models, ports (interfaces), use cases, fact extractor, ranker, fast-path answerer, privacy filter | No, pure Kotlin |
| `:core-data` | Room on SQLCipher (FTS5 + int8 vectors), Keystore key, ML Kit OCR, image decoding, sample seeder | Yes |
| `:app` | Compose UI (Ask, Library, Item, Privacy & Performance), Hilt wiring, device tiers, LiteRT-LM answer engine, in-app model download, file indexing worker | Yes |

`:app` → `:core-data` → `:core-domain`. The domain never imports Android, ML Kit or Room.

## Build and run

1. Open `android/` in Android Studio (JDK 17+). Run `app` on a phone with Android 10 or newer.
2. On first launch five fictional sample items are indexed. Ask, for example, "When does my AC warranty expire?".
3. Tap **Add a photo or screenshot** to index your own image with on-device OCR.

```
./gradlew :core-domain:test        # JVM tests: recall questions, privacy and engine rules
./gradlew :app:assembleDebug
aapt dump permissions app/build/outputs/apk/debug/app-debug.apk   # INTERNET is for model downloads only
```

## On-device language model (optional)

The app picks a tier from the phone's RAM (Privacy tab shows it):

| Tier | RAM | Models offered |
|---|---|---|
| Lite | < 6 GB | none, fast path only |
| Standard | 6–8 GB | Qwen3 0.6B (~0.6 GB) |
| Plus | ≥ 8 GB | Gemma 4 E2B (~2.5 GB) or Qwen3 0.6B |

Tap **Download** next to a model in the **Privacy** tab. It uses Wi-Fi unless you allow mobile data, resumes if interrupted, and is verified before use. You can also import your own `.litertlm` file there.

The engine tries NPU → GPU → CPU, remembers a backend that fails, and unloads the model after 60 s idle.

`ModelOnDeviceTest` downloads the small model on a connected phone and checks an answer. Don't use `connectedAndroidTest`: it uninstalls the app and its data afterwards.

```
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w app.recalliq.test/androidx.test.runner.AndroidJUnitRunner
```

## Extra sources (Privacy → Sources)

Contacts, SMS and chat messages are each off until switched on, and are read on the phone only.
SMS (`READ_SMS`) and Notification access are fine for sideloaded and enterprise builds, but Google Play
allows `READ_SMS` only for default SMS apps and reviews notification-listener use, so a Play build
would need a declaration or would drop these two sources. Chats from before Notification access was
granted can be added with WhatsApp's *Export chat* → ReCalliQ. Cloud-only Google Photos are not
reachable offline; photos saved on the phone are indexed with the other files.
