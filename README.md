# de-cam

**Version 0.2.1.** An Android camera with two faces: a quick everyday camera, and a cinema camera with
manual control and monitoring. A scanner for codes, products and text runs behind both.

> **Early version.** It passes its tests on an emulator and has **not been proven on a real phone yet**.
> [Status](docs/STATUS.md) says what works, what is unproven and what is missing.

![Every Snap tab](docs/images/screens-snap.jpg)

More pictures: [Pro](docs/images/screens-pro.jpg), [settings](docs/images/screens-settings.jpg), and a
[panorama](docs/images/panorama.jpg) and [photo sphere](docs/images/sphere.jpg) taken in the emulator's room.

## What it does

- **Ten modes:** photo, video, scan, audio, both cameras at once, panorama, 360 photo sphere, long
  exposure up to 12 hours, time-lapse and slow motion.
- **Automatic mode:** reads the scene and sets brightness, colour and shutter. A switch makes writing in photos clearer.
- **Editor:** opens after each photo, with light, colour, curves, detail, crop, masks and spot removal. The original is
  always kept. Videos can be cut, and each piece can have its own look.
- **Gallery:** all your photos by day, with colours, labels and notes, search, and smaller copies as JPEG, WebP or PNG.
- **Saving:** in an album you name, with copies to a folder, a memory card or [Google Drive](docs/GOOGLE_DRIVE.md) if you want them.
- **360 and panorama:** an arrow shows where to turn, and photos are taken by themselves.
- **Focus:** automatic, on a face that it follows, on a point you tap or lock, or by hand.
- **Snap:** photo styles on a grid pad, crop shapes, brightness and a self-timer.
- **Pro:** shutter, ISO, focus and white balance by hand, LUTs, bracketing, and small live screens for
  peaking, clipping, sharpness, false colour, zoom and scopes.
- **Sound:** choice of microphone, gain, equaliser, cuts, hum filter and limiter, as WAV or M4A.
- **Space left:** how many photos or how much video still fits, after the space you keep free.

What a phone cannot do is greyed out, with the reason. The [user guide](docs/USER_GUIDE.md) explains every mode.

## Install

**[Download de-cam.apk](https://github.com/Yada912/de-cam/releases/latest/download/de-cam.apk)** on your phone and open it.
You need Android 8.0 or newer. Android may ask you to allow installs from your browser, and Play Protect may
warn you, because the app is not from the Play Store. Older versions are under [Releases](https://github.com/Yada912/de-cam/releases).

Downloads are signed with a [public test key](docs/DECISIONS.md), so only trust the ones on this page.

On a real phone, [this short test](docs/PHONE_TEST.md) is the most useful thing you can do for the project.

## Build

Open the folder in Android Studio, or use JDK 17 or newer with the Android SDK (platform 37, NDK
27.1.12297006, CMake 3.22.1). Set `ANDROID_HOME`, or write `sdk.dir=...` in `local.properties`. On
Windows use `gradlew.bat`.

```
./gradlew :core:test                          # logic, no phone needed
./gradlew :app:installDebug                   # onto a phone with USB debugging on
./gradlew :engine:connectedDebugAndroidTest   # GPU, camera and recording, on a phone or emulator
```

The live histogram needs OpenGL ES 3.1. The emulator offers it with
`-gpu host -feature GuestAngle,GLESDynamicVersion,Vulkan`. Without it that test is reported as skipped.

## Where things are

| Folder | What it holds |
| --- | --- |
| `core` | Plain Kotlin rules: exposure, focus, colour, stitching guides, sound, barcodes, settings |
| `engine` | Everything Android: Camera2, OpenGL ES, C++ stitching, encoders, ML Kit, product lookup |
| `app` | The skeleton UI |
| `docs` | [User guide](docs/USER_GUIDE.md), [architecture](docs/ARCHITECTURE.md), [decisions](docs/DECISIONS.md), [research](docs/RESEARCH.md), [status](docs/STATUS.md), [phone test](docs/PHONE_TEST.md), [Google Drive](docs/GOOGLE_DRIVE.md) |
| `graphify-out` | Knowledge graph of the code and these notes. Open `graph.html` |

Changes are listed in the [changelog](CHANGELOG.md).

## Privacy

Photos, video and sound stay on the phone, unless you choose otherwise. These things use the internet:

- **Google Drive** is off until you sign in under Settings, "Where photos are saved". From then on a copy of each new photo
  goes to your own Drive, and of videos and sound too if you switch that on. de-cam can only see files it put there. Google handles the
  sign-in, and de-cam never sees your password.
- The number of a product barcode goes to Open Food Facts to find its name. You can switch this off in Settings.
- Google's ML Kit, which reads codes and text on the phone, sends
  [device and usage data](https://developers.google.com/ml-kit/android-data-disclosure) to Google.

Sharing a photo, or saving it to a place such as a cloud folder, hands it to the app you pick. Labels and notes stay in de-cam.

## Improve it

People and AI agents are both welcome. Start with [CONTRIBUTING.md](CONTRIBUTING.md). Agents should
read [AGENTS.md](AGENTS.md), which holds the whole workflow.

## Licence

[PolyForm Noncommercial 1.0.0](LICENSE).

- **You may** use, study, change and share it for any noncommercial purpose. Pass on the licence and the
  "Required Notice" line in [NOTICE](NOTICE) with every copy.
- **You may not** use it commercially without separate written permission from the owner.

The source is open to everyone. Because of the commercial limit it is called "source available", and not
"open source" as the Open Source Initiative defines it. The [licence text](LICENSE) decides, not this summary.
