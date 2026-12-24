# de-cam

An Android camera with two faces: a quick everyday camera, and a cinema camera with manual control
and monitoring. A scanner for codes, products and text runs in the background of both.

First pass: the camera, GPU, recording and scanning engine, with a skeleton UI. It runs on the
emulator and has **not been tried on a real phone yet**. See [docs/STATUS.md](docs/STATUS.md).

![Snap, Pro while recording, Pro, Scan](docs/images/screens.png)

## Build

Open the folder in Android Studio, or with JDK 17 or newer and the Android SDK (platform 37, NDK 27.1):

```
./gradlew :core:test                          # logic, no phone needed
./gradlew :app:installDebug                   # the app
./gradlew :engine:connectedDebugAndroidTest   # GPU, camera and recording, on a phone or emulator
```

The live histogram needs OpenGL ES 3.1. The emulator offers it with
`-gpu host -feature GuestAngle,GLESDynamicVersion,Vulkan`. Without it that test is reported as skipped.

## Where things are

| Folder | What it holds |
| --- | --- |
| `core` | Plain Kotlin rules: exposure, colour, LUTs, buffer choice, barcodes, storage, settings |
| `engine` | Everything Android: Camera2, OpenGL ES, encoders, ML Kit, product lookup |
| `app` | The skeleton UI, in the card-scanner style |
| `docs` | [Architecture](docs/ARCHITECTURE.md), [decisions](docs/DECISIONS.md), [research](docs/RESEARCH.md), [status](docs/STATUS.md), [phone test](docs/PHONE_TEST.md) |
| `graphify-out` | Knowledge graph of the code and these notes. Open `graph.html` |

## Licence

[PolyForm Noncommercial 1.0.0](LICENSE). The source is open to read, change and share, but not for
commercial use. Because of that limit it is "source available" and not "open source" as the Open
Source Initiative defines it. See [NOTICE](NOTICE) for the parts under other terms.
