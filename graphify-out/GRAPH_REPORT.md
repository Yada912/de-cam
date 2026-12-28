# Graph Report - de-cam  (2026-12-28)

## Corpus Check
- cluster-only mode — file stats not available

## Summary
- 1967 nodes · 5101 edges · 96 communities (58 shown, 38 thin omitted)
- Extraction: 97% EXTRACTED · 3% INFERRED · 0% AMBIGUOUS · INFERRED: 131 edges (avg confidence: 0.87)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `e3760f09`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- Pcm
- CameraEngine.kt
- AutoPilot
- CubeLut
- HudConfig
- Pill
- GpuPipelineTest.kt
- .drawCamera
- AudioCapture
- Controls.kt
- ModesTest
- VisionPipeline.kt
- Components.kt
- ZslRing
- PartnerCamera
- CameraModel
- MediaStoreOutput.kt
- Research
- Matrix3
- Quat
- EglCore
- CameraCaps
- CameraScreen.kt
- CameraModel.kt
- IntBounds
- Feature
- framestats.cpp
- DeCamSystem
- StorageEstimator
- AudioCapture.kt
- SoundConfig
- LongExposureLook
- Product.kt
- photo.cpp
- pano.cpp
- Callback
- AutoModeTest.kt
- FrameRect
- CaptureProcessingTest
- CaptureTest
- ModesTest.kt
- JpegTags
- RenderEngine
- inBands
- PhotoProcessor.kt
- README.md
- Dim
- MainActivity.kt
- Pano
- PanoramaCapture
- ScanAndProductTest.kt
- engine/FocusTest.kt
- MonitorKind
- CaptureBudget
- SourceAnswer
- VideoRecorder
- LevelMeter
- RenderEngine.kt
- Fit
- Bench
- Detection
- LookupResult
- .classify
- Decisions
- RELEASE_NOTES.md
- SoundControls
- RecorderTest
- User guide
- de-cam
- Kept
- CaptureProcessingTest.kt
- Projection
- NativeFrameStats
- Link
- Status
- FocusControl
- GlProgram
- VisionThrottle
- PhotoStyle
- D1 Camera2 directly, not CameraX
- Spectrum
- Contributing
- ScopeRenderer
- SoundTest
- ExposureLimit
- DualConfig

## God Nodes (most connected - your core abstractions)
1. `DeCamSystem` - 91 edges
2. `CameraModel` - 79 edges
3. `CameraEngine` - 67 edges
4. `RenderEngine` - 50 edges
5. `Dim` - 42 edges
6. `CameraCaps` - 41 edges
7. `FrameRect` - 40 edges
8. `Feature` - 35 edges
9. `HudConfig` - 33 edges
10. `ControlApplier` - 32 edges

## Surprising Connections (you probably didn't know these)
- `D23 The automatic mode corrects the phone, it does not replace it` --references--> `AutoPilot`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/auto/AutoPilot.kt
- `D5 Shutter angles that respect mains light` --references--> `ExposureMath`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/exposure/Exposure.kt
- `Threads` --references--> `CameraEngine`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/CameraEngine.kt
- `D1 Camera2 directly, not CameraX` --references--> `CameraEngine`  [INFERRED]
  docs/DECISIONS.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/CameraEngine.kt
- `Rules that must hold` --references--> `VisionPipeline`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/vision/VisionPipeline.kt

## Import Cycles
- None detected.

## Communities (96 total, 38 thin omitted)

### Community 1 - "CameraEngine.kt"
Cohesion: 0.05
Nodes (15): CameraEngine, CaptureCallback, StateCallback, CaptureCallback, StateCallback, CameraState, CaptureException, Closed (+7 more)

### Community 2 - "AutoPilot"
Cohesion: 0.10
Nodes (16): AutoPilot, AutoState, Scene, BACKLIGHT, CLOSE_UP, MOTION, NIGHT, PORTRAIT (+8 more)

### Community 3 - "CubeLut"
Cohesion: 0.10
Nodes (4): CubeLut, CubeParseException, FlatCurve, ColorTest

### Community 4 - "HudConfig"
Cohesion: 0.05
Nodes (28): A change is done when, Commands, Good next tasks, Guide for AI agents, Know the project, Releasing, when the owner asks for it, Rules, Things that cost time before (+20 more)

### Community 5 - "Pill"
Cohesion: 0.14
Nodes (21): Pill(), Fine(), LongPanel(), ModePanel(), Note(), Options(), PanoramaProgress(), StylePanel() (+13 more)

### Community 6 - "GpuPipelineTest.kt"
Cohesion: 0.17
Nodes (3): GpuPipelineTest, Ean13, RenderSettings

### Community 7 - ".drawCamera"
Cohesion: 0.26
Nodes (3): Input, ShaderKey, Shaders

### Community 8 - "AudioCapture"
Cohesion: 0.14
Nodes (4): Architecture, Rules that must hold, Threads, AudioCapture

### Community 9 - "Controls.kt"
Cohesion: 0.12
Nodes (6): Auto, CameraControls, ControlApplier, Kelvin, Preset, WhiteBalanceControl

### Community 12 - "Components.kt"
Cohesion: 0.08
Nodes (4): Cell(), HudIcon(), panel(), Ruler()

### Community 13 - "ZslRing"
Cohesion: 0.17
Nodes (6): FrameQuality, FrameSelector, Slot, ZslRing, Frame, ZslRingTest

### Community 14 - "PartnerCamera"
Cohesion: 0.18
Nodes (3): PartnerCamera, StateCallback, StateCallback

### Community 17 - "Research"
Cohesion: 0.12
Nodes (17): D10 Open Food Facts through one request, D16 Sound is processed in one chain, before the split, D17 Two cameras are drawn into one video, D19 The phone finds the faces, the app only follows, D2 One camera stream, fanned out on the GPU, D6 Media3 muxer, D8 Separate budgets for barcodes and text, R10 Two cameras at once (+9 more)

### Community 18 - "Matrix3"
Cohesion: 0.18
Nodes (5): Matrix3, RgbGains, SensorColorCalibration, WhiteBalance, WhiteBalanceAnchor

### Community 19 - "Quat"
Cohesion: 0.13
Nodes (5): Quat, step(), View, FrameTap, MotionTracker

### Community 21 - "CameraCaps"
Cohesion: 0.05
Nodes (40): CameraCaps, DeviceReport, EncoderCaps, Facing, BACK, EXTERNAL, FRONT, GpuCaps (+32 more)

### Community 22 - "CameraScreen.kt"
Cohesion: 0.09
Nodes (5): CameraScreen(), drawFace(), FocusLock(), SmallScreens(), Viewfinder()

### Community 23 - "CameraModel.kt"
Cohesion: 0.08
Nodes (16): Tab, AUDIO, DUAL, LAPSE, LONG, PANO, PHOTO, SCAN (+8 more)

### Community 24 - "IntBounds"
Cohesion: 0.15
Nodes (9): ControlPanel(), Angle, ExposureMath, IntBounds, LongBounds, SensorExposure, Shutter, Speed (+1 more)

### Community 25 - "Feature"
Cohesion: 0.09
Nodes (21): Feature, DUAL_CAMERA, FACE_FOCUS, FLASH, FLAT_PROFILE, HEVC_10BIT, LEVEL, LIVE_SCOPES (+13 more)

### Community 26 - "framestats.cpp"
Cohesion: 0.35
Nodes (4): Java_io_github_yada912_decam_engine_vision_NativeFrameStats_compact(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_sharpness(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_yuvToNv21(), sharpness()

### Community 27 - "DeCamSystem"
Cohesion: 0.06
Nodes (24): LensOption, Bitrates, LoadPolicy, RecordingGuard, StopReason, BACKGROUNDED, LOW_BATTERY, LOW_STORAGE (+16 more)

### Community 28 - "StorageEstimator"
Cohesion: 0.22
Nodes (5): angle(), formatLabel(), ProTopBar(), roomLeft(), StorageEstimator

### Community 30 - "SoundConfig"
Cohesion: 0.27
Nodes (3): Biquad, SoundChain, SoundConfig

### Community 31 - "LongExposureLook"
Cohesion: 0.13
Nodes (9): LongExposureLook, NIGHT, SMOOTH, TRAILS, LongExposurePlan, LongExposures, LongExposure, LongExposureState (+1 more)

### Community 32 - "Product.kt"
Cohesion: 0.12
Nodes (4): CachedProduct, Product, ProductCache, SqliteProductCache

### Community 33 - "photo.cpp"
Cohesion: 0.09
Nodes (14): boxMean(), clearBlock(), FN(), gainFor(), lookUp(), lumaOf(), smooth(), Stack (+6 more)

### Community 34 - "pano.cpp"
Cohesion: 0.16
Nodes (16): Grey, h, v, w, halved(), likeness(), Mat, m (+8 more)

### Community 44 - "FrameRect"
Cohesion: 0.10
Nodes (6): FaceFollower, DualLayout, FrameGeometry, FrameRect, FocusTest, MediaAndConfigTest

### Community 45 - "CaptureProcessingTest"
Cohesion: 0.14
Nodes (3): CaptureProcessingTest, NativePano, NativePhoto

### Community 46 - "CaptureTest"
Cohesion: 0.24
Nodes (3): Lens, PanoramaGuide, CaptureTest

### Community 47 - "ModesTest.kt"
Cohesion: 0.14
Nodes (7): VideoCodec, H264, HEVC, AudioMode, AAC, NONE, PCM

### Community 49 - "RenderEngine"
Cohesion: 0.18
Nodes (5): Analysis, Encoder, RenderEngine, RenderStats, Target

### Community 50 - "inBands"
Cohesion: 0.15
Nodes (8): Frame, data, f, h, stride, w, shrink(), inBands()

### Community 53 - "Dim"
Cohesion: 0.25
Nodes (3): Dim, CameraTest, VideoSpec

### Community 55 - "Pano"
Cohesion: 0.09
Nodes (19): blend(), FN(), Pano, bitmap, canvas, cosines, drift, felt (+11 more)

### Community 56 - "PanoramaCapture"
Cohesion: 0.15
Nodes (12): GuideStep, PanoramaHint, DONE, HOLD_LEVEL, READY, SLOWER, TURN, SphereCrop (+4 more)

### Community 57 - "ScanAndProductTest.kt"
Cohesion: 0.25
Nodes (5): ProductRepository, ProductSource, RateLimiter, MemoryCache, ScanAndProductTest

### Community 60 - "MonitorKind"
Cohesion: 0.16
Nodes (12): MonitorKind, CLIPPING, FALSE_COLOR, FOCUS_MAP, HISTOGRAM, PARADE, PEAKING, VECTORSCOPE (+4 more)

### Community 62 - "SourceAnswer"
Cohesion: 0.18
Nodes (6): Failed, Hit, Miss, OpenFactsParser, SourceAnswer, OpenFactsSource

### Community 63 - "VideoRecorder"
Cohesion: 0.05
Nodes (10): RecordingClock, Aac, SoundRecorder, Take, Wav, Writer, RecordingProgress, Sample (+2 more)

### Community 65 - "RenderEngine.kt"
Cohesion: 0.13
Nodes (6): MeterReader, PictureView, CLIPPING, FALSE_COLOR, FOCUS_MAP, NORMAL

### Community 66 - "Fit"
Cohesion: 0.33
Nodes (6): Fit, bias, error, gain, used, w

### Community 68 - "Detection"
Cohesion: 0.24
Nodes (9): Detection, DetectionKind, OTHER_CODE, PRODUCT_BARCODE, QR, TEXT, NormRect, ScanStabilizer (+1 more)

### Community 69 - "LookupResult"
Cohesion: 0.29
Nodes (5): Found, LookupResult, Unavailable, Unknown, ProductCard

### Community 70 - ".classify"
Cohesion: 0.35
Nodes (6): Gtin, GtinResult, Invalid, Product, Publication, StoreInternal

### Community 71 - "Decisions"
Cohesion: 0.11
Nodes (20): D11 Pro is a denser Snap, D12 PolyForm Noncommercial 1.0.0, D13 Long exposures are added up from many frames, D14 One stitcher for sweeps and spheres, D15 The lens is measured, not believed, D18 Time left starts from the set bitrate, D20 A focus area is taken back with a full-size one of no weight, D21 Downloads are signed with a public test key (+12 more)

### Community 73 - "SoundControls"
Cohesion: 0.35
Nodes (8): Equalizer(), hertz(), label(), SoundControls(), SoundMeters(), SoundPanel(), SoundScreen(), Steps()

### Community 75 - "User guide"
Cohesion: 0.22
Nodes (9): Automatic mode, Focus, Install, Make it yours, Modes, Pro monitoring, Sound, The basics (+1 more)

### Community 76 - "de-cam"
Cohesion: 0.25
Nodes (8): Build, de-cam, Improve it, Install, Licence, Privacy, What it does, Where things are

### Community 77 - "Kept"
Cohesion: 0.22
Nodes (9): Kept, focal, gain, h, quality, r, sensor, small (+1 more)

### Community 78 - "CaptureProcessingTest.kt"
Cohesion: 0.10
Nodes (7): Limiter, Orientation, PanoramaKind, SPHERE, SWEEP, Shot, Target

### Community 81 - "Link"
Cohesion: 0.25
Nodes (8): Link, a, b, felt, light, shown, turn, weight

### Community 82 - "Status"
Cohesion: 0.20
Nodes (8): 0.1 (27 December 2026), Changelog, Not released yet, Known limits, Not built, Not proven, Proven on the emulator, Status

### Community 83 - "FocusControl"
Cohesion: 0.18
Nodes (10): Continuous, FlashControl, AUTO, OFF, ON, TORCH, FocusControl, Held (+2 more)

### Community 87 - "D1 Camera2 directly, not CameraX"
Cohesion: 0.40
Nodes (5): D1 Camera2 directly, not CameraX, D3 Photo buffer in four levels, D4 Flat profile in the camera's own tone curve, R1 The likely test phone, R3 CameraX

### Community 90 - "Contributing"
Cohesion: 0.50
Nodes (4): Changing the code, Contributing, Licence of your work, The most useful help: a real phone

### Community 94 - "ExposureLimit"
Cohesion: 0.33
Nodes (6): ExposureLimit, FRAME_DURATION, SENSOR_MAX_EXPOSURE, SENSOR_MAX_ISO, SENSOR_MIN_EXPOSURE, SENSOR_MIN_ISO

## Knowledge Gaps
- **224 isolated node(s):** `Closed`, `Opening`, `Angle`, `Continuous`, `Held` (+219 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 470 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **38 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `DeCamSystem` connect `DeCamSystem` to `CameraEngine.kt`, `AutoPilot`, `CubeLut`, `HudConfig`, `AudioCapture`, `ModesTest`, `VisionPipeline.kt`, `CameraModel`, `MediaStoreOutput.kt`, `Quat`, `CameraCaps`, `CameraModel.kt`, `Feature`, `LongExposureLook`, `Product.kt`, `DeCamSystem.kt`, `AutoModeTest.kt`, `FrameRect`, `RenderEngine`, `Dim`, `PanoramaCapture`, `ScanAndProductTest.kt`, `engine/FocusTest.kt`, `CaptureBudget`, `SourceAnswer`, `VideoRecorder`, `LevelMeter`, `Detection`, `LookupResult`?**
  _High betweenness centrality (0.105) - this node is a cross-community bridge._
- **Why does `RenderEngine` connect `RenderEngine` to `CameraEngine.kt`, `RenderEngine.kt`, `Bench`, `DeCamSystem.kt`, `CubeLut`, `GpuPipelineTest.kt`, `.drawCamera`, `AudioCapture`, `ScopeRenderer`, `AutoModeTest.kt`, `Quat`, `EglCore`, `CameraCaps`, `GlProgram`, `PanoramaCapture`, `DeCamSystem`, `MonitorKind`, `LongExposureLook`?**
  _High betweenness centrality (0.081) - this node is a cross-community bridge._
- **Why does `CameraEngine` connect `CameraEngine.kt` to `DeCamSystem.kt`, `AudioCapture`, `Controls.kt`, `FrameRect`, `ZslRing`, `PartnerCamera`, `RenderEngine`, `Matrix3`, `CameraCaps`, `D1 Camera2 directly, not CameraX`, `IntBounds`, `DeCamSystem`?**
  _High betweenness centrality (0.072) - this node is a cross-community bridge._
- **Are the 5 inferred relationships involving `DeCamSystem` (e.g. with `Know the project` and `Architecture`) actually correct?**
  _`DeCamSystem` has 5 INFERRED edges - model-reasoned connections that need verification._
- **Are the 3 inferred relationships involving `CameraEngine` (e.g. with `Threads` and `D1 Camera2 directly, not CameraX`) actually correct?**
  _`CameraEngine` has 3 INFERRED edges - model-reasoned connections that need verification._
- **What connects `Closed`, `Opening`, `Angle` to the rest of the system?**
  _224 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `CameraEngine.kt` be split into smaller, more focused modules?**
  _Cohesion score 0.05389876880984952 - nodes in this community are weakly interconnected._