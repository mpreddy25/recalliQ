# Demo video

Builds `docs/recalliQ_demo.mp4` from code. The app screens are captures of the real prototype with the network off. The quick-settings panel is drawn.

Needs `npm install`, Google Chrome, and ffmpeg on the PATH (or its location in `FFMPEG`).

1. Narration: record `docs/voiceover.txt` in ElevenLabs (the `<break>` tags need the Multilingual v2 model), then run `node video/split.mjs narration.mp3`. For a quick stand-in, `powershell -ExecutionPolicy Bypass -File video/voice.ps1` uses a Windows voice.
2. `npm start` in one window, then `node video/capture.mjs` in another.
3. `node video/mix.mjs` times the film to the voice and adds generated music and sounds.
4. `node video/render.mjs` renders the video.
