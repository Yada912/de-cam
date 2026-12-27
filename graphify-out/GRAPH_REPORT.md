# Graph Report - de-cam  (2026-12-27)

## Corpus Check
- cluster-only mode — file stats not available

## Summary
- 1807 nodes · 4643 edges · 85 communities (57 shown, 28 thin omitted)
- Extraction: 97% EXTRACTED · 3% INFERRED · 0% AMBIGUOUS · INFERRED: 117 edges (avg confidence: 0.87)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `31cff6c6`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- Spectrum
- CameraEngine.kt
- CameraCaps
- CubeLut
- CaptureTest.kt
- VisionPipeline.kt
- RenderEngine
- AudioCapture.kt
- GpuPipelineTest.kt
- ModesTest.kt
- VideoRecorder
- Components.kt
- ZslRing
- PartnerCamera
- CameraModel
- MediaStoreOutput.kt
- Research
- Pill
- Panorama.kt
- EglCore
- Dim
- CameraScreen.kt
- CameraModel.kt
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
- DeCamSystem.kt
- Callback
- .blocking
- FrameRect
- CaptureProcessingTest
- Lens
- RecorderTest.kt
- JpegTags
- ScopeRenderer
- FN
- PhotoEdit
- README.md
- TestSupport.kt
- MainActivity.kt
- Pano
- PanoramaCapture
- SoundTest.kt
- ModesTest
- SoundControls
- MonitorKind
- CaptureBudget
- LensOption
- SoundRecorder
- NativeFrameStats
- StreamRole
- VideoSpec
- MotionTracker.kt
- ZslMode
- Decisions
- CapabilityTest
- FN
- LongExposureLook
- User guide
- de-cam
- DualConfig
- PanoramaHint
- Contributing
- AudioMode
- RecordingClock
- Status
- PictureView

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
- `Architecture` --references--> `VideoRecorder`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/record/VideoRecorder.kt
- `Threads` --references--> `VideoRecorder`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/record/VideoRecorder.kt

## Import Cycles
- None detected.

## Communities (85 total, 28 thin omitted)

### Community 0 - "Spectrum"
Cohesion: 0.16
Nodes (4): Pcm, Spectrum, SpectrumFrame, SoundTest

### Community 1 - "CameraEngine.kt"
Cohesion: 0.06
Nodes (11): CameraEngine, CaptureCallback, StateCallback, CaptureCallback, StateCallback, CaptureException, Faces, Failed (+3 more)

### Community 2 - "CameraCaps"
Cohesion: 0.36
Nodes (3): CameraCaps, FeatureResolver, FeatureState

### Community 3 - "CubeLut"
Cohesion: 0.06
Nodes (9): CubeLut, CubeParseException, FlatCurve, Matrix3, RgbGains, SensorColorCalibration, WhiteBalance, WhiteBalanceAnchor (+1 more)

### Community 4 - "CaptureTest.kt"
Cohesion: 0.05
Nodes (29): A change is done when, Commands, Good next tasks, Guide for AI agents, Know the project, Rules, Things that cost time before, Work in this loop (+21 more)

### Community 6 - "VisionPipeline.kt"
Cohesion: 0.08
Nodes (12): Detection, DetectionKind, OTHER_CODE, PRODUCT_BARCODE, QR, TEXT, NormRect, ScanStabilizer (+4 more)

### Community 7 - "RenderEngine"
Cohesion: 0.21
Nodes (4): Input, RenderEngine, ShaderKey, Shaders

### Community 8 - "AudioCapture.kt"
Cohesion: 0.08
Nodes (6): Architecture, Rules that must hold, Threads, AudioCapture, AudioInput, bluetooth()

### Community 10 - "ModesTest.kt"
Cohesion: 0.11
Nodes (3): CameraState, Closed, Opening

### Community 11 - "VideoRecorder"
Cohesion: 0.15
Nodes (5): Take, RecordingProgress, Sample, VideoRecorder, Callback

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
Cohesion: 0.11
Nodes (17): D10 Open Food Facts through one request, D14 One stitcher for sweeps and spheres, D16 Sound is processed in one chain, before the split, D17 Two cameras are drawn into one video, D19 The phone finds the faces, the app only follows, D2 One camera stream, fanned out on the GPU, D8 Separate budgets for barcodes and text, R10 Two cameras at once (+9 more)

### Community 18 - "Pill"
Cohesion: 0.19
Nodes (17): Pill(), Fine(), LongPanel(), ModePanel(), Note(), Options(), PanoramaProgress(), StylePanel() (+9 more)

### Community 19 - "Panorama.kt"
Cohesion: 0.12
Nodes (7): GuideStep, Orientation, PanoramaCanvas, PanoramaGuide, Quat, Target, View

### Community 21 - "Dim"
Cohesion: 0.11
Nodes (15): DeviceReport, Dim, EncoderCaps, GpuCaps, HardwareLevel, EXTERNAL, FULL, LEGACY (+7 more)

### Community 22 - "CameraScreen.kt"
Cohesion: 0.09
Nodes (13): Aids(), BottomBar(), CameraScreen(), drawCrop(), drawFace(), drawGuides(), FocusLock(), open() (+5 more)

### Community 23 - "CameraModel.kt"
Cohesion: 0.07
Nodes (17): Tab, AUDIO, DUAL, LAPSE, LONG, PANO, PHOTO, SCAN (+9 more)

### Community 24 - "Controls.kt"
Cohesion: 0.06
Nodes (24): Angle, ExposureLimit, FRAME_DURATION, SENSOR_MAX_EXPOSURE, SENSOR_MAX_ISO, SENSOR_MIN_EXPOSURE, SENSOR_MIN_ISO, ExposureMath (+16 more)

### Community 25 - "Feature"
Cohesion: 0.09
Nodes (21): Feature, DUAL_CAMERA, FACE_FOCUS, FLASH, FLAT_PROFILE, HEVC_10BIT, LEVEL, LIVE_SCOPES (+13 more)

### Community 26 - "framestats.cpp"
Cohesion: 0.40
Nodes (4): Java_io_github_yada912_decam_engine_vision_NativeFrameStats_compact(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_sharpness(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_yuvToNv21(), sharpness()

### Community 27 - "DeCamSystem"
Cohesion: 0.17
Nodes (3): DeCamSystem, RecordingState, SavedPhoto

### Community 28 - "ProControls.kt"
Cohesion: 0.30
Nodes (9): angle(), ControlPanel(), formatLabel(), LutPanel(), ProDeck(), ProTopBar(), roomLeft(), ScreensPanel() (+1 more)

### Community 29 - "ThermalLevel"
Cohesion: 0.12
Nodes (16): Bitrates, LoadPolicy, RecordingGuard, StopReason, BACKGROUNDED, LOW_BATTERY, LOW_STORAGE, OVERHEATING (+8 more)

### Community 30 - "SoundConfig"
Cohesion: 0.30
Nodes (3): Biquad, SoundChain, SoundConfig

### Community 31 - "LongExposure"
Cohesion: 0.20
Nodes (4): LongExposurePlan, LongExposure, LongExposureState, NativeStack

### Community 32 - "ScanAndProductTest.kt"
Cohesion: 0.05
Nodes (25): CachedProduct, Failed, Found, Hit, LookupResult, Miss, OpenFactsParser, Product (+17 more)

### Community 33 - "photo.cpp"
Cohesion: 0.13
Nodes (8): gainFor(), Stack, brightest, frames, height, maxima, sums, width

### Community 34 - "pano.cpp"
Cohesion: 0.14
Nodes (19): Fit, bias, error, gain, used, w, Grey, h (+11 more)

### Community 35 - "DeCamSystem.kt"
Cohesion: 0.08
Nodes (10): CameraControls, Continuous, Exact, ExposureControl, FocusControl, Held, Manual, Point (+2 more)

### Community 43 - ".blocking"
Cohesion: 0.19
Nodes (4): Analysis, Encoder, RenderStats, Target

### Community 44 - "FrameRect"
Cohesion: 0.08
Nodes (6): FaceFollower, FrameGeometry, FrameRect, FocusTest, MediaAndConfigTest, FocusTest

### Community 45 - "CaptureProcessingTest"
Cohesion: 0.13
Nodes (4): CaptureProcessingTest, Bench, NativePano, NativePhoto

### Community 47 - "RecorderTest.kt"
Cohesion: 0.18
Nodes (5): VideoCodec, H264, HEVC, RecorderTest, Track

### Community 48 - "JpegTags"
Cohesion: 0.24
Nodes (3): JpegTags, SphereCrop, ExifRotation

### Community 49 - "ScopeRenderer"
Cohesion: 0.15
Nodes (3): GlException, GlProgram, ScopeRenderer

### Community 50 - "FN"
Cohesion: 0.18
Nodes (4): blend(), FN(), shrink(), inBands()

### Community 52 - "README.md"
Cohesion: 0.19
Nodes (3): 0.1 (27 December 2026), Changelog, First test on a phone

### Community 55 - "Pano"
Cohesion: 0.11
Nodes (19): Frame, data, f, h, stride, w, Pano, canvas (+11 more)

### Community 56 - "PanoramaCapture"
Cohesion: 0.23
Nodes (7): PanoramaKind, SPHERE, SWEEP, FinishedPanorama, Held, PanoramaCapture, PanoramaState

### Community 57 - "SoundTest.kt"
Cohesion: 0.18
Nodes (3): ChannelLevel, LevelMeter, Limiter

### Community 59 - "SoundControls"
Cohesion: 0.35
Nodes (8): Equalizer(), hertz(), label(), SoundControls(), SoundMeters(), SoundPanel(), SoundScreen(), Steps()

### Community 60 - "MonitorKind"
Cohesion: 0.16
Nodes (11): MonitorKind, CLIPPING, FALSE_COLOR, FOCUS_MAP, HISTOGRAM, PARADE, PEAKING, VECTORSCOPE (+3 more)

### Community 62 - "LensOption"
Cohesion: 0.22
Nodes (6): Facing, BACK, EXTERNAL, FRONT, LensOption, LensPlanner

### Community 63 - "SoundRecorder"
Cohesion: 0.19
Nodes (4): Aac, SoundRecorder, Wav, Writer

### Community 66 - "StreamRole"
Cohesion: 0.26
Nodes (8): PlannedStream, SessionPlan, StreamPlanner, StreamRole, RAW, STILL_JPEG, VIEWFINDER, ZSL_RING

### Community 70 - "ZslMode"
Cohesion: 0.22
Nodes (9): Availability, AVAILABLE, DEGRADED, UNAVAILABLE, ZslMode, FAST_CAPTURE, HAL_MANAGED, PRIVATE_REPROCESS (+1 more)

### Community 71 - "Decisions"
Cohesion: 0.13
Nodes (17): D11 Pro is a denser Snap, D12 PolyForm Noncommercial 1.0.0, D13 Long exposures are added up from many frames, D15 The lens is measured, not believed, D18 Time left starts from the set bitrate, D1 Camera2 directly, not CameraX, D20 A focus area is taken back with a full-size one of no weight, D3 Photo buffer in four levels (+9 more)

### Community 74 - "LongExposureLook"
Cohesion: 0.29
Nodes (4): LongExposureLook, NIGHT, SMOOTH, TRAILS

### Community 75 - "User guide"
Cohesion: 0.25
Nodes (7): Focus, Make it yours, Modes, Pro monitoring, Sound, The basics, User guide

### Community 76 - "de-cam"
Cohesion: 0.25
Nodes (8): Build, de-cam, Improve it, Install, Licence, Privacy, What it does, Where things are

### Community 78 - "PanoramaHint"
Cohesion: 0.29
Nodes (7): PanoramaHint, DONE, HOLD_LEVEL, HOLD_STILL, READY, SLOWER, TURN

### Community 79 - "Contributing"
Cohesion: 0.50
Nodes (4): Changing the code, Contributing, Licence of your work, The most useful help: a real phone

### Community 80 - "AudioMode"
Cohesion: 0.50
Nodes (4): AudioMode, AAC, NONE, PCM

### Community 82 - "Status"
Cohesion: 0.40
Nodes (5): Known limits, Not built, Not proven, Proven on the emulator, Status

### Community 85 - "PictureView"
Cohesion: 0.40
Nodes (5): PictureView, CLIPPING, FALSE_COLOR, FOCUS_MAP, NORMAL

## Knowledge Gaps
- **185 isolated node(s):** `Closed`, `Opening`, `Angle`, `Kelvin`, `Preset` (+180 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 431 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **28 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `DeCamSystem` connect `DeCamSystem` to `CameraEngine.kt`, `CameraCaps`, `CubeLut`, `CaptureTest.kt`, `VisionPipeline.kt`, `RenderEngine`, `AudioCapture.kt`, `ModesTest.kt`, `VideoRecorder`, `CameraModel`, `MediaStoreOutput.kt`, `Dim`, `CameraModel.kt`, `Feature`, `LongExposure`, `ScanAndProductTest.kt`, `DeCamSystem.kt`, `FrameRect`, `Lens`, `PhotoEdit`, `PanoramaCapture`, `SoundTest.kt`, `ModesTest`, `CaptureBudget`, `LensOption`, `VideoSpec`, `MotionTracker.kt`?**
  _High betweenness centrality (0.128) - this node is a cross-community bridge._
- **Why does `RenderEngine` connect `RenderEngine` to `CameraEngine.kt`, `VideoRecorder.kt`, `DeCamSystem.kt`, `CubeLut`, `MotionTracker.kt`, `AudioCapture.kt`, `GpuPipelineTest.kt`, `.blocking`, `CaptureProcessingTest`, `ScopeRenderer`, `EglCore`, `TestSupport.kt`, `Dim`, `PanoramaCapture`, `DeCamSystem`, `LongExposure`?**
  _High betweenness centrality (0.097) - this node is a cross-community bridge._
- **Why does `CameraEngine` connect `CameraEngine.kt` to `CameraCaps`, `StreamRole`, `CubeLut`, `DeCamSystem.kt`, `Decisions`, `AudioCapture.kt`, `RenderEngine`, `ModesTest.kt`, `FrameRect`, `ZslRing`, `PartnerCamera`, `Controls.kt`, `DeCamSystem`, `LensOption`?**
  _High betweenness centrality (0.079) - this node is a cross-community bridge._
- **Are the 3 inferred relationships involving `DeCamSystem` (e.g. with `Know the project` and `Architecture`) actually correct?**
  _`DeCamSystem` has 3 INFERRED edges - model-reasoned connections that need verification._
- **Are the 3 inferred relationships involving `CameraEngine` (e.g. with `Threads` and `D1 Camera2 directly, not CameraX`) actually correct?**
  _`CameraEngine` has 3 INFERRED edges - model-reasoned connections that need verification._
- **What connects `Closed`, `Opening`, `Angle` to the rest of the system?**
  _185 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `CameraEngine.kt` be split into smaller, more focused modules?**
  _Cohesion score 0.05842259006815969 - nodes in this community are weakly interconnected._