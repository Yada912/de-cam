# Status

Everything here was run on an emulator (Android API 37, Intel GPU). **No real phone has run this code.**

## Proven on the emulator

- All 121 unit tests in `core`, all 68 device tests in `engine`, and both in `app`.
- GPU: picture upright, LUT within 2 of 255 of the CPU version, false colour, zebra, peaking, histogram and parade.
- Recording: AAC and PCM sound, playable after a kill, whole take kept on a slow encoder, right way up, finished when the app goes to the background.
- Scanning: barcode and text through the whole GPU path. A live lookup found a real Indonesian product.
- The optimised release build starts, shows the camera, takes photos, records and scans without a crash.
- Panorama and photo sphere, taken live while the emulated phone was turned at 30 degrees a second. The sphere took 125 photos, and
  175 at 25 degrees a second. It closes without doubled objects. Fine patterns can still be soft where two photos meet.
- Automatic mode: the saved look equals the viewfinder, and the meter reads the untouched picture. Clear text: contrast of
  faint writing went from 70 to 157 of 255, with no letter read worse and the rest of the picture unchanged.
- Long exposure (10 s live), light trails, time-lapse, half-speed video and bracketing, each saved to a file.
- Styles: a saved photo differs from the viewfinder by at most 1 of 255.
- Both cameras in one video, and swapping them while recording.
- Sound alone as WAV and M4A. Changing the microphone setting and the filters during a take does not interrupt it.
- The Pro screens for peaking, clipping, sharpness and histogram. Photos and time left in every mode.
- Focus: the focus area follows a face and lets go when it leaves, a tap holds for a set time, and a lock holds focus and brightness.
  A test played the face detector, because the emulator has no face to show. Following cost less than the measuring noise.
- Photo editor: an edit that changes nothing saves the same pixels, tiles leave no seams, every dial changes the picture,
  the original file stays byte for byte, and a saved copy opens with its edit. Used by hand from the shutter to the saved copy.
- Raw editing on a DNG that a test wrote with Android's own `DngCreator`: it shows detail where the JPEG is flat white.
- Video editor: every kept frame is there at its own time with its own look. Used by hand to cut, change one piece, remove
  another and save.
- All of it together in the optimised 0.2 build: a photo that opened in the editor, a 360 of 126 photos that was made brighter and
  saved as a 360 again, and a video of 37 seconds recorded, made brighter and saved.

- Gallery, used by hand: 75 photos and a video listed by day, search, colours, labels and notes for one and for several, zoom, playback,
  export to the gallery and through Android's save window, the trash, and "Edit" with the way back to the edited copy.
- Saving: a new album name, and a copy in a chosen folder that equals the photo byte for byte.
- Drive uploads against a stand-in server in a test: they go on after a break, happen once, and keep the list when the sign-in is lost.
  In the app, Google's window to choose an account opens, and closing it is handled.

## Not proven

| What | Why |
| --- | --- |
| The editor's top buttons on Android 10 and 11 | The fault was found in Android's source code, and a test imitates it. No such phone or emulator was at hand |
| Signing in to Google Drive and a real upload | The owner has to [register the app](GOOGLE_DRIVE.md) first |
| Gallery on Android 8 to 13 | The emulator runs a newer one |
| A gallery with thousands of photos, and copies to a memory card | Only 76 photos and a folder on the phone were tried |
| Manual shutter, ISO, focus, Kelvin | The emulator camera the app uses accepts none of them |
| Automatic mode in real light: white balance, faces, flash, freezing movement | The emulator has one lit room, no faces, no real flash and no manual exposure |
| Speed of joining a sphere | Measured on the emulator only |
| Flat profile on a sensor | No custom tone curve on the emulator |
| Editing a raw photo from a real sensor | Same reason as DNG below. Only a file made by a test was opened |
| Editor speed and memory with 12 to 108 megapixels | The emulator's photos are 1.2 megapixels |
| Saving long, 4K or HDR video from the editor | Only short SDR clips were tried |
| Exact colours of a saved video | The emulator's decoder brings a small shift of its own (R31) |
| DNG | The emulator's RAW lacks data that a DNG must have. The app reports this |
| Photo buffer levels 1 to 3 | The emulator only does the ordinary capture |
| Real faces, and how fast the lens moves to them | The phone finds the faces, so this depends on the phone |
| Lens switching | One back lens on the emulator |
| Front camera video held sideways | Reasoned, not seen |
| Wired, USB and Bluetooth microphones | The emulator has one built-in microphone and a silent room |
| Both cameras on a phone | Many cheaper phones refuse. The app then says so and records with one |
| Exposures of minutes and hours | Only seconds were tried |
| Real gaps between long exposure frames | The emulator gathers light 8% of the time. A phone should do far better |
| Slow motion in the app | Greyed out, because the emulator camera has no 1080p. The engine test covers half speed |
| Heat, battery, dropped frames, sound sync over long takes | Needs a phone and time |
| Start under one second | 0.6 to 2.7 s on the emulator, which says little about a phone |

## Not built

- In the gallery: making videos smaller, HEIC export, taking labels to another phone, albums other than folders
- Other clouds than Google Drive. "Export", "Save to" reaches those whose app is on the phone
- In the editor: AI selection of people or sky, HDR output, compressed raw files, editing many photos at once
- Following something that is not a face
- 10-bit video, 120 fps, live photos, portrait blur
- Night burst merging, phone maker extensions, scan history
- Two microphones at once, listening on headphones, recording with the screen off
- A landscape layout. The UI is portrait, but photos and videos are saved the way the phone is held
- A few settings that only the JSON editor reaches

## Known limits

- Before Android 10 the gallery lists only de-cam's own photos.
- The app is about 71 MB because it carries ML Kit for three processor types. A bundle or split APKs would cut that.
- Settings `topDensity`, `bottomDensity`, `historyMode`, `sansFont` and `monoFont` are read and checked but change nothing yet.
