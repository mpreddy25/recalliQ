# Demo video: shot list

Target length: about 80 seconds. The narration is in [voiceover.txt](voiceover.txt), ready to paste into ElevenLabs.

## Set up

**On an Android phone (best for the video)**

1. Put the phone and this PC on the same Wi-Fi. Run `npm run phone` here and allow Node through the Windows firewall if asked.
2. Open the `On phone` address in Chrome on the phone.
3. Wait for "Ready. You can turn on Airplane Mode now."
4. Turn on Airplane Mode, and check that Wi-Fi went off too. Do not reload or close the tab: over plain Wi-Fi the app lives in the open tab only.

**On this PC (backup)**

1. Run `npm start` and open http://localhost:5173 in Chrome. It shows a phone-sized screen.
2. Wait for "Ready", then turn on Airplane Mode in Windows. Reloading works offline here.

**Voice**

- On Android, the app's mic button opens the keyboard. Tap the keyboard's own mic to speak. Download its offline English voice pack beforehand, and test it in Airplane Mode before recording.
- In Chrome on a PC, the mic button uses Chrome's on-device speech if it is available. The first tap may download a speech pack, so do that before going offline.
- If voice misbehaves, type. Answers appear as soon as you pause.

**Prop for shot 7:** print `web/samples/electricity-bill.jpg`, or show it full screen on the PC and photograph it with the phone. On the PC backup, choose the file instead.

**Between takes:** tap the green bar, then "Reset to the 5 sample items".

## Shots

| # | Time | On screen | Narration starts |
|---|---|---|---|
| 1 | 0:00 | Thumb scrolling a crowded phone gallery. Use a clean gallery with nothing private in it | "Your AC bill..." |
| 2 | 0:09 | ReCalliQ home screen with the 5 saved items | "Cloud AI could find them..." |
| 3 | 0:15 | Pull down quick settings, turn on Airplane Mode, return to the app. Hold on the orange "No network" line | "Meet ReCalliQ..." |
| 4 | 0:25 | Ask "When does my AC warranty expire?" by voice. Hold on the highlighted date, then tap the bill | "Now just ask..." |
| 5 | 0:36 | Ask "What's my flight PNR?" | "What's my flight PNR?" |
| 6 | 0:41 | Ask "How much did I pay Lakshmi Kirana?" | "How much did I pay..." |
| 7 | 0:47 | Ask "When is my electricity bill due?" and get "Not found". Tap +, take the photo, let it read, then ask again | "This electricity bill..." |
| 8 | 1:04 | Tap the green bar. Hold on "Cloud traffic 0 KB" and "Network Off" | "Cloud traffic?" |
| 9 | 1:08 | Title card: ReCalliQ, Built for iQOO 16 | "This is our working prototype..." |

The times are estimates. Generate the voiceover first, then cut the footage to it.

## Recording tips

- Record shots 3 to 8 in one take if you can. An unbroken take is the strongest proof of the Airplane Mode claim.
- Keep the status bar visible so the airplane icon shows.
- Turn on Do Not Disturb, and set brightness to full.

## What not to claim

This build does not use the NPU, a language model or encryption yet. The narration avoids saying so; keep it that way in captions and the video description.
