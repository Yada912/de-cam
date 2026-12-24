# Status

Everything here was run on an emulator (Android API 37, Intel GPU). **No real phone has run this code.**

## Proven on the emulator

- All unit tests in `core`, and 18 device tests in `engine`.
- GPU: picture upright, LUT within 2 of 255 of the CPU version, false colour, zebra, peaking, histogram and parade.
- Recording: AAC and PCM sound, playable after a kill, whole take kept on a slow encoder, right way up, finished when the app goes to the background.
- Scanning: barcode and text through the whole GPU path. A live lookup found a real Indonesian product.
- The optimised release build starts, shows the camera, takes photos, records and scans without a crash.

## Not proven

| What | Why |
| --- | --- |
| Manual shutter, ISO, focus, Kelvin | The emulator camera the app uses accepts none of them |
| Flat profile on a sensor | No custom tone curve on the emulator |
| DNG | The emulator's RAW lacks data that a DNG must have. The app reports this |
| Photo buffer levels 1 to 3 | The emulator only does the ordinary capture |
| Lens switching | One back lens on the emulator |
| Front camera video held sideways | Reasoned, not seen |
| Heat, battery, dropped frames, sound sync over long takes | Needs a phone and time |
| Start under one second | 0.6 to 2.7 s on the emulator, which says little about a phone |

## Not built

- 10-bit video, 120 fps, live photos, 16:9 photos, photographic styles in saved photos (the GPU has them for video only)
- Night and burst merging, phone maker extensions, picking a microphone, scan history
- A landscape layout. The UI is portrait, but photos and videos are saved the way the phone is held
- Most of the visual settings editor. The JSON editor covers every value

## Known limits

- The app is about 66 MB because it carries ML Kit for three processor types. A bundle or split APKs would cut that.
- Settings `topDensity`, `bottomDensity`, `historyMode`, `sansFont` and `monoFont` are read and checked but change nothing yet.
