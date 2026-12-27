# Graph Report - de-cam  (2026-12-27)

## Corpus Check
- cluster-only mode — file stats not available

## Summary
- 1813 nodes · 4649 edges · 80 communities (52 shown, 28 thin omitted)
- Extraction: 97% EXTRACTED · 3% INFERRED · 0% AMBIGUOUS · INFERRED: 118 edges (avg confidence: 0.87)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `bff5c1c5`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- Spectrum
- CameraEngine.kt
- IntBounds
- CubeLut
- CaptureTest.kt
- SettingsScreen.kt
- GpuPipelineTest.kt
- RenderEngine
- AudioCapture.kt
- CameraControls
- ModesTest.kt
- MediaCodec
- Components.kt
- assertequals
- PartnerCamera
- CameraModel
- MediaStoreOutput.kt
- Research
- ModePanels.kt
- Quat
- EglCore
- Dim
- CameraScreen.kt
- Tab
- Controls.kt
- Feature
- framestats.cpp
- DeCamSystem
- ProControls.kt
- ThermalLevel
- SoundConfig
- LongExposure
- ScanAndProductTest.kt
- photo.cpp
- pano.cpp
- Callback
- VideoRecorder
- FrameRect
- CaptureProcessingTest
- Lens
- CameraModel.kt
- JpegTags
- Mat
- PhotoEdit
- README.md
- asserttrue
- Theme.kt
- Pano
- PanoramaCapture
- SoundTest.kt
- FrameGeometry
- SoundPanel.kt
- MonitorKind
- CaptureBudget
- Pcm
- SoundRecorder
- Test
- VideoRecorder.kt
- Fit
- FlashControl
- FrameTap
- StorageEstimator
- Decisions
- RELEASE_NOTES.md
- User guide
- de-cam
- DualConfig
- CaptureProcessingTest.kt
- RecordingClock
- Status

## God Nodes (most connected - your core abstractions)
1. `CameraModel` - 81 edges
2. `DeCamSystem` - 80 edges
3. `CameraEngine` - 63 edges
4. `RenderEngine` - 47 edges
5. `Dim` - 42 edges
6. `CameraCaps` - 41 edges
7. `FrameRect` - 40 edges
8. `Feature` - 35 edges
9. `VideoRecorder` - 32 edges
10. `HudConfig` - 31 edges

## Surprising Connections (you probably didn't know these)
- `D5 Shutter angles that respect mains light` --references--> `ExposureMath`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/exposure/Exposure.kt
- `Threads` --references--> `CameraEngine`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/CameraEngine.kt
- `D1 Camera2 directly, not CameraX` --references--> `CameraEngine`  [INFERRED]
  docs/DECISIONS.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/CameraEngine.kt
- `D3 Photo buffer in four levels` --references--> `FrameSelector`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/zsl/ZslRing.kt
- `Architecture` --references--> `PartnerCamera`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/PartnerCamera.kt

## Import Cycles
- None detected.

## Communities (80 total, 28 thin omitted)

### Community 1 - "CameraEngine.kt"
Cohesion: 0.06
Nodes (13): CameraEngine, CaptureCallback, StateCallback, CaptureCallback, StateCallback, CameraState, CaptureException, Closed (+5 more)

### Community 2 - "IntBounds"
Cohesion: 0.15
Nodes (8): ControlPanel(), Angle, ExposureMath, IntBounds, LongBounds, Shutter, Speed, ExposureTest

### Community 3 - "CubeLut"
Cohesion: 0.07
Nodes (9): CubeLut, CubeParseException, FlatCurve, Matrix3, RgbGains, SensorColorCalibration, WhiteBalance, WhiteBalanceAnchor (+1 more)

### Community 4 - "CaptureTest.kt"
Cohesion: 0.07
Nodes (22): HudConfigRepository, LongExposureLook, NIGHT, SMOOTH, TRAILS, LongExposures, BehaviorConfig, CaptureConfig (+14 more)

### Community 5 - "SettingsScreen.kt"
Cohesion: 0.12
Nodes (10): Pill(), Audit(), Choice(), JsonEditor(), Many(), name(), Range(), Section() (+2 more)

### Community 6 - "GpuPipelineTest.kt"
Cohesion: 0.05
Nodes (20): Detection, DetectionKind, OTHER_CODE, PRODUCT_BARCODE, QR, TEXT, NormRect, ScanStabilizer (+12 more)

### Community 7 - "RenderEngine"
Cohesion: 0.06
Nodes (11): Ean13, GlException, GlProgram, Analysis, Encoder, Input, RenderEngine, Target (+3 more)

### Community 8 - "AudioCapture.kt"
Cohesion: 0.08
Nodes (6): Architecture, Rules that must hold, Threads, AudioCapture, AudioInput, bluetooth()

### Community 9 - "CameraControls"
Cohesion: 0.23
Nodes (10): CameraControls, Continuous, Exact, ExposureControl, FocusControl, Held, Manual, Point (+2 more)

### Community 10 - "ModesTest.kt"
Cohesion: 0.06
Nodes (10): CameraTest, FocusTest, ModesTest, RecorderTest, Track, AudioMode, AAC, NONE (+2 more)

### Community 12 - "Components.kt"
Cohesion: 0.08
Nodes (4): Cell(), HudIcon(), panel(), Ruler()

### Community 13 - "assertequals"
Cohesion: 0.15
Nodes (6): FrameQuality, FrameSelector, Slot, ZslRing, Frame, ZslRingTest

### Community 14 - "PartnerCamera"
Cohesion: 0.18
Nodes (3): PartnerCamera, StateCallback, StateCallback

### Community 17 - "Research"
Cohesion: 0.11
Nodes (19): D10 Open Food Facts through one request, D14 One stitcher for sweeps and spheres, D16 Sound is processed in one chain, before the split, D17 Two cameras are drawn into one video, D19 The phone finds the faces, the app only follows, D2 One camera stream, fanned out on the GPU, D6 Media3 muxer, D8 Separate budgets for barcodes and text (+11 more)

### Community 18 - "ModePanels.kt"
Cohesion: 0.11
Nodes (7): Fine(), LongPanel(), ModePanel(), Note(), Options(), PanoramaProgress(), StylePanel()

### Community 19 - "Quat"
Cohesion: 0.14
Nodes (7): GuideStep, Orientation, PanoramaGuide, Quat, Target, View, MotionTracker

### Community 21 - "Dim"
Cohesion: 0.05
Nodes (43): CameraCaps, DeviceReport, Dim, EncoderCaps, Facing, BACK, EXTERNAL, FRONT (+35 more)

### Community 22 - "CameraScreen.kt"
Cohesion: 0.09
Nodes (13): Aids(), BottomBar(), CameraScreen(), drawCrop(), drawFace(), drawGuides(), FocusLock(), open() (+5 more)

### Community 23 - "Tab"
Cohesion: 0.12
Nodes (16): Tab, AUDIO, DUAL, LAPSE, LONG, PANO, PHOTO, SCAN (+8 more)

### Community 24 - "Controls.kt"
Cohesion: 0.11
Nodes (6): SensorExposure, Auto, ControlApplier, Kelvin, Preset, WhiteBalanceControl

### Community 25 - "Feature"
Cohesion: 0.09
Nodes (21): Feature, DUAL_CAMERA, FACE_FOCUS, FLASH, FLAT_PROFILE, HEVC_10BIT, LEVEL, LIVE_SCOPES (+13 more)

### Community 26 - "framestats.cpp"
Cohesion: 0.21
Nodes (4): Java_io_github_yada912_decam_engine_vision_NativeFrameStats_compact(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_sharpness(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_yuvToNv21(), sharpness()

### Community 27 - "DeCamSystem"
Cohesion: 0.14
Nodes (3): DeCamSystem, ProductCard, RecordingState

### Community 28 - "ProControls.kt"
Cohesion: 0.11
Nodes (8): angle(), formatLabel(), LutPanel(), ProDeck(), ProTopBar(), roomLeft(), ScreensPanel(), timerLabel()

### Community 29 - "ThermalLevel"
Cohesion: 0.12
Nodes (16): Bitrates, LoadPolicy, RecordingGuard, StopReason, BACKGROUNDED, LOW_BATTERY, LOW_STORAGE, OVERHEATING (+8 more)

### Community 30 - "SoundConfig"
Cohesion: 0.30
Nodes (3): Biquad, SoundChain, SoundConfig

### Community 31 - "LongExposure"
Cohesion: 0.21
Nodes (4): LongExposurePlan, LongExposure, LongExposureState, NativeStack

### Community 32 - "ScanAndProductTest.kt"
Cohesion: 0.05
Nodes (25): CachedProduct, Failed, Found, Hit, LookupResult, Miss, OpenFactsParser, Product (+17 more)

### Community 33 - "photo.cpp"
Cohesion: 0.10
Nodes (10): FN(), gainFor(), lookUp(), Stack, brightest, frames, height, maxima (+2 more)

### Community 34 - "pano.cpp"
Cohesion: 0.15
Nodes (12): FN(), Grey, h, v, w, halved(), likeness(), refine() (+4 more)

### Community 43 - "VideoRecorder"
Cohesion: 0.17
Nodes (3): Take, RecordingProgress, VideoRecorder

### Community 44 - "FrameRect"
Cohesion: 0.29
Nodes (3): FaceFollower, FrameRect, FocusTest

### Community 45 - "CaptureProcessingTest"
Cohesion: 0.13
Nodes (4): CaptureProcessingTest, Bench, NativePano, NativePhoto

### Community 47 - "CameraModel.kt"
Cohesion: 0.18
Nodes (3): VideoCodec, H264, HEVC

### Community 48 - "JpegTags"
Cohesion: 0.25
Nodes (3): JpegTags, SphereCrop, ExifRotation

### Community 50 - "Mat"
Cohesion: 0.18
Nodes (12): blend(), Frame, data, f, h, stride, w, Mat (+4 more)

### Community 52 - "README.md"
Cohesion: 0.16
Nodes (5): Changing the code, Contributing, Licence of your work, The most useful help: a real phone, First test on a phone

### Community 53 - "asserttrue"
Cohesion: 0.22
Nodes (6): ExposureLimit, FRAME_DURATION, SENSOR_MAX_EXPOSURE, SENSOR_MAX_ISO, SENSOR_MIN_EXPOSURE, SENSOR_MIN_ISO

### Community 54 - "Theme.kt"
Cohesion: 0.06
Nodes (13): A change is done when, Commands, Good next tasks, Guide for AI agents, Know the project, Releasing, when the owner asks for it, Rules, Things that cost time before (+5 more)

### Community 55 - "Pano"
Cohesion: 0.14
Nodes (12): Pano, canvas, drift, felt, focalScale, frames, fullWidth, height (+4 more)

### Community 56 - "PanoramaCapture"
Cohesion: 0.22
Nodes (7): PanoramaKind, SPHERE, SWEEP, FinishedPanorama, Held, PanoramaCapture, PanoramaState

### Community 57 - "SoundTest.kt"
Cohesion: 0.18
Nodes (3): ChannelLevel, LevelMeter, Limiter

### Community 59 - "SoundPanel.kt"
Cohesion: 0.13
Nodes (8): Equalizer(), hertz(), label(), SoundControls(), SoundMeters(), SoundPanel(), SoundScreen(), Steps()

### Community 60 - "MonitorKind"
Cohesion: 0.16
Nodes (12): MonitorKind, CLIPPING, FALSE_COLOR, FOCUS_MAP, HISTOGRAM, PARADE, PEAKING, VECTORSCOPE (+4 more)

### Community 63 - "SoundRecorder"
Cohesion: 0.21
Nodes (4): Aac, SoundRecorder, Wav, Writer

### Community 66 - "Fit"
Cohesion: 0.33
Nodes (6): Fit, bias, error, gain, used, w

### Community 67 - "FlashControl"
Cohesion: 0.40
Nodes (5): FlashControl, AUTO, OFF, ON, TORCH

### Community 71 - "Decisions"
Cohesion: 0.14
Nodes (16): D11 Pro is a denser Snap, D12 PolyForm Noncommercial 1.0.0, D13 Long exposures are added up from many frames, D15 The lens is measured, not believed, D18 Time left starts from the set bitrate, D1 Camera2 directly, not CameraX, D20 A focus area is taken back with a full-size one of no weight, D21 Downloads are signed with a public test key (+8 more)

### Community 75 - "User guide"
Cohesion: 0.25
Nodes (8): Focus, Install, Make it yours, Modes, Pro monitoring, Sound, The basics, User guide

### Community 76 - "de-cam"
Cohesion: 0.25
Nodes (8): Build, de-cam, Improve it, Install, Licence, Privacy, What it does, Where things are

### Community 78 - "CaptureProcessingTest.kt"
Cohesion: 0.11
Nodes (8): PanoramaCanvas, PanoramaHint, DONE, HOLD_LEVEL, HOLD_STILL, READY, SLOWER, TURN

### Community 82 - "Status"
Cohesion: 0.22
Nodes (7): 0.1 (27 December 2026), Changelog, Known limits, Not built, Not proven, Proven on the emulator, Status

## Knowledge Gaps
- **189 isolated node(s):** `Closed`, `Opening`, `Angle`, `Kelvin`, `Preset` (+184 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 435 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **28 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `DeCamSystem` connect `DeCamSystem` to `CameraEngine.kt`, `CubeLut`, `GpuPipelineTest.kt`, `RenderEngine`, `AudioCapture.kt`, `CameraControls`, `ModesTest.kt`, `CameraModel`, `MediaStoreOutput.kt`, `Quat`, `Dim`, `Feature`, `LongExposure`, `ScanAndProductTest.kt`, `DeCamSystem.kt`, `VideoRecorder`, `CameraModel.kt`, `PhotoEdit`, `Theme.kt`, `PanoramaCapture`, `SoundTest.kt`, `FrameGeometry`, `CaptureBudget`?**
  _High betweenness centrality (0.111) - this node is a cross-community bridge._
- **Why does `RenderEngine` connect `RenderEngine` to `CameraEngine.kt`, `VideoRecorder.kt`, `DeCamSystem.kt`, `CubeLut`, `FrameTap`, `GpuPipelineTest.kt`, `AudioCapture.kt`, `CaptureProcessingTest`, `EglCore`, `Dim`, `PanoramaCapture`, `DeCamSystem`, `LongExposure`?**
  _High betweenness centrality (0.108) - this node is a cross-community bridge._
- **Why does `CameraEngine` connect `CameraEngine.kt` to `CubeLut`, `DeCamSystem.kt`, `Decisions`, `AudioCapture.kt`, `CameraControls`, `RenderEngine`, `FrameRect`, `assertequals`, `PartnerCamera`, `Dim`, `Controls.kt`, `DeCamSystem`?**
  _High betweenness centrality (0.062) - this node is a cross-community bridge._
- **Are the 3 inferred relationships involving `DeCamSystem` (e.g. with `Know the project` and `Architecture`) actually correct?**
  _`DeCamSystem` has 3 INFERRED edges - model-reasoned connections that need verification._
- **Are the 3 inferred relationships involving `CameraEngine` (e.g. with `Threads` and `D1 Camera2 directly, not CameraX`) actually correct?**
  _`CameraEngine` has 3 INFERRED edges - model-reasoned connections that need verification._
- **What connects `Closed`, `Opening`, `Angle` to the rest of the system?**
  _189 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `CameraEngine.kt` be split into smaller, more focused modules?**
  _Cohesion score 0.056962025316455694 - nodes in this community are weakly interconnected._