# Graph Report - de-cam  (2026-12-27)

## Corpus Check
- cluster-only mode — file stats not available

## Summary
- 1783 nodes · 4607 edges · 84 communities (49 shown, 35 thin omitted)
- Extraction: 98% EXTRACTED · 2% INFERRED · 0% AMBIGUOUS · INFERRED: 109 edges (avg confidence: 0.87)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `435af8de`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- Spectrum
- CameraState
- Controls.kt
- CubeLut
- HudConfigRepository
- VisionPipeline.kt
- RenderEngine
- AudioCapture.kt
- GpuPipelineTest
- ModesTest.kt
- VideoRecorder
- Components.kt
- ZslRing
- PartnerCamera
- CameraModel
- MediaStoreOutput.kt
- Research
- SettingsScreen.kt
- Panorama.kt
- EglCore
- Dim
- CameraScreen.kt
- CameraModel.kt
- IntBounds
- Feature
- framestats.cpp
- DeCamSystem
- ProTopBar
- ThermalLevel
- SoundConfig
- LongExposureLook
- ScanAndProductTest.kt
- photo.cpp
- pano.cpp
- Callback
- Test
- FrameRect
- CaptureProcessingTest
- PhotoEdit
- Theme.kt
- JpegTags
- CameraEngine
- Mat
- .edit
- README.md
- Bench
- CameraEngine.kt
- Pano
- ModePanel
- CaptureTest.kt
- D16 Sound is processed in one chain, before the split
- SoundControls
- HudConfig
- CaptureBudget
- .stackAveragesLightAndKeepsTheBrightest
- Aac
- NativeFrameStats
- VideoRecorder.kt
- ExposureLimit
- Fit
- .fromRing
- Decisions
- SoundRecorder
- CameraCaptureSession
- graph.py
- FlashControl
- PhotoStyle
- Working in de-cam
- RecordingClock
- Status
- D1 Camera2 directly, not CameraX
- CaptureProcessingTest.kt
- D2 One camera stream, fanned out on the GPU
- D6 Media3 muxer

## God Nodes (most connected - your core abstractions)
1. `CameraModel` - 81 edges
2. `DeCamSystem` - 80 edges
3. `CameraEngine` - 63 edges
4. `RenderEngine` - 47 edges
5. `Dim` - 42 edges
6. `CameraCaps` - 41 edges
7. `FrameRect` - 40 edges
8. `Feature` - 35 edges
9. `VideoRecorder` - 31 edges
10. `HudConfig` - 31 edges

## Surprising Connections (you probably didn't know these)
- `D5 Shutter angles that respect mains light` --references--> `ExposureMath`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/exposure/Exposure.kt
- `Rules that must hold` --references--> `FeatureResolver`  [INFERRED]
  docs/ARCHITECTURE.md → core/src/main/kotlin/io/github/yada912/decam/core/capability/FeatureResolver.kt
- `Threads` --references--> `VideoRecorder`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/record/VideoRecorder.kt
- `D6 Media3 muxer` --references--> `VideoRecorder`  [INFERRED]
  docs/DECISIONS.md → engine/src/main/kotlin/io/github/yada912/decam/engine/record/VideoRecorder.kt
- `D3 Photo buffer in four levels` --references--> `FrameSelector`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/zsl/ZslRing.kt

## Import Cycles
- None detected.

## Communities (84 total, 35 thin omitted)

### Community 0 - "Spectrum"
Cohesion: 0.15
Nodes (4): Pcm, Spectrum, SpectrumFrame, SoundTest

### Community 1 - "CameraState"
Cohesion: 0.13
Nodes (7): StateCallback, StateCallback, CameraState, Closed, Failed, Opening, Running

### Community 2 - "Controls.kt"
Cohesion: 0.10
Nodes (13): Auto, CameraControls, Continuous, ControlApplier, Exact, ExposureControl, FocusControl, Held (+5 more)

### Community 3 - "CubeLut"
Cohesion: 0.07
Nodes (9): CubeLut, CubeParseException, FlatCurve, Matrix3, RgbGains, SensorColorCalibration, WhiteBalance, WhiteBalanceAnchor (+1 more)

### Community 4 - "HudConfigRepository"
Cohesion: 0.17
Nodes (3): HudConfigRepository, ConfigValidation, HudConfigCodec

### Community 6 - "VisionPipeline.kt"
Cohesion: 0.08
Nodes (15): Detection, DetectionKind, OTHER_CODE, PRODUCT_BARCODE, QR, TEXT, NormRect, ScanStabilizer (+7 more)

### Community 7 - "RenderEngine"
Cohesion: 0.06
Nodes (21): MonitorKind, CLIPPING, FALSE_COLOR, FOCUS_MAP, HISTOGRAM, PARADE, PEAKING, VECTORSCOPE (+13 more)

### Community 8 - "AudioCapture.kt"
Cohesion: 0.06
Nodes (5): MainActivity, OrientationEventListener, AudioCapture, AudioInput, bluetooth()

### Community 10 - "ModesTest.kt"
Cohesion: 0.05
Nodes (14): DualConfig, VideoCodec, H264, HEVC, CameraTest, FocusTest, ModesTest, RecorderTest (+6 more)

### Community 11 - "VideoRecorder"
Cohesion: 0.16
Nodes (3): Sample, VideoRecorder, Callback

### Community 12 - "Components.kt"
Cohesion: 0.08
Nodes (4): Cell(), HudIcon(), panel(), Ruler()

### Community 13 - "ZslRing"
Cohesion: 0.17
Nodes (6): FrameQuality, FrameSelector, Slot, ZslRing, Frame, ZslRingTest

### Community 14 - "PartnerCamera"
Cohesion: 0.20
Nodes (3): PartnerCamera, StateCallback, StateCallback

### Community 17 - "Research"
Cohesion: 0.18
Nodes (11): D14 One stitcher for sweeps and spheres, D17 Two cameras are drawn into one video, D19 The phone finds the faces, the app only follows, D8 Separate budgets for barcodes and text, R10 Two cameras at once, R12 Faces from the camera, R5 UPCitemdb, R6 ML Kit (+3 more)

### Community 18 - "SettingsScreen.kt"
Cohesion: 0.31
Nodes (10): Pill(), Audit(), Choice(), JsonEditor(), Many(), name(), Range(), Section() (+2 more)

### Community 19 - "Panorama.kt"
Cohesion: 0.06
Nodes (26): Aids(), GuideStep, Lens, Orientation, PanoramaCanvas, PanoramaGuide, PanoramaHint, DONE (+18 more)

### Community 21 - "Dim"
Cohesion: 0.05
Nodes (42): CameraCaps, DeviceReport, Dim, EncoderCaps, Facing, BACK, EXTERNAL, FRONT (+34 more)

### Community 22 - "CameraScreen.kt"
Cohesion: 0.07
Nodes (12): BottomBar(), CameraScreen(), drawCrop(), drawFace(), drawGuides(), FocusLock(), open(), Shutter() (+4 more)

### Community 24 - "IntBounds"
Cohesion: 0.14
Nodes (9): ControlPanel(), Angle, ExposureMath, IntBounds, LongBounds, SensorExposure, Shutter, Speed (+1 more)

### Community 25 - "Feature"
Cohesion: 0.05
Nodes (37): Tab, AUDIO, DUAL, LAPSE, LONG, PANO, PHOTO, SCAN (+29 more)

### Community 26 - "framestats.cpp"
Cohesion: 0.21
Nodes (4): Java_io_github_yada912_decam_engine_vision_NativeFrameStats_compact(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_sharpness(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_yuvToNv21(), sharpness()

### Community 27 - "DeCamSystem"
Cohesion: 0.19
Nodes (3): DeCamSystem, ProductCard, RecordingState

### Community 28 - "ProTopBar"
Cohesion: 0.22
Nodes (8): angle(), formatLabel(), LutPanel(), ProDeck(), ProTopBar(), roomLeft(), ScreensPanel(), timerLabel()

### Community 29 - "ThermalLevel"
Cohesion: 0.11
Nodes (16): Bitrates, LoadPolicy, RecordingGuard, StopReason, BACKGROUNDED, LOW_BATTERY, LOW_STORAGE, OVERHEATING (+8 more)

### Community 30 - "SoundConfig"
Cohesion: 0.27
Nodes (3): Biquad, SoundChain, SoundConfig

### Community 31 - "LongExposureLook"
Cohesion: 0.18
Nodes (8): LongExposureLook, NIGHT, SMOOTH, TRAILS, LongExposurePlan, LongExposures, LongExposure, LongExposureState

### Community 32 - "ScanAndProductTest.kt"
Cohesion: 0.05
Nodes (25): CachedProduct, Failed, Found, Hit, LookupResult, Miss, OpenFactsParser, Product (+17 more)

### Community 33 - "photo.cpp"
Cohesion: 0.10
Nodes (10): FN(), gainFor(), lookUp(), Stack, brightest, frames, height, maxima (+2 more)

### Community 34 - "pano.cpp"
Cohesion: 0.15
Nodes (12): FN(), Grey, h, v, w, halved(), likeness(), refine() (+4 more)

### Community 44 - "FrameRect"
Cohesion: 0.13
Nodes (5): FaceFollower, DualLayout, FrameGeometry, FrameRect, FocusTest

### Community 46 - "PhotoEdit"
Cohesion: 0.28
Nodes (3): PhotoEdit, SavedPhoto, Session

### Community 50 - "Mat"
Cohesion: 0.18
Nodes (12): blend(), Frame, data, f, h, stride, w, Mat (+4 more)

### Community 52 - "README.md"
Cohesion: 0.20
Nodes (5): First test on a phone, Build, de-cam, Licence, Where things are

### Community 53 - "Bench"
Cohesion: 0.15
Nodes (3): Bench, Ean13, FrameTap

### Community 55 - "Pano"
Cohesion: 0.14
Nodes (12): Pano, canvas, drift, felt, focalScale, frames, fullWidth, height (+4 more)

### Community 56 - "ModePanel"
Cohesion: 0.33
Nodes (7): Fine(), LongPanel(), ModePanel(), Note(), Options(), PanoramaProgress(), StylePanel()

### Community 57 - "CaptureTest.kt"
Cohesion: 0.18
Nodes (3): ChannelLevel, LevelMeter, Limiter

### Community 59 - "SoundControls"
Cohesion: 0.35
Nodes (8): Equalizer(), hertz(), label(), SoundControls(), SoundMeters(), SoundPanel(), SoundScreen(), Steps()

### Community 60 - "HudConfig"
Cohesion: 0.42
Nodes (11): BehaviorConfig, CaptureConfig, FocusConfig, GeometryConfig, HudConfig, LayoutConfig, MonitoringConfig, StorageConfig (+3 more)

### Community 63 - "Aac"
Cohesion: 0.27
Nodes (3): Aac, Wav, Writer

### Community 66 - "ExposureLimit"
Cohesion: 0.33
Nodes (6): ExposureLimit, FRAME_DURATION, SENSOR_MAX_EXPOSURE, SENSOR_MAX_ISO, SENSOR_MIN_EXPOSURE, SENSOR_MIN_ISO

### Community 67 - "Fit"
Cohesion: 0.33
Nodes (6): Fit, bias, error, gain, used, w

### Community 71 - "Decisions"
Cohesion: 0.17
Nodes (12): D10 Open Food Facts through one request, D11 Pro is a denser Snap, D12 PolyForm Noncommercial 1.0.0, D13 Long exposures are added up from many frames, D15 The lens is measured, not believed, D18 Time left starts from the set bitrate, D20 A focus area is taken back with a full-size one of no weight, D5 Shutter angles that respect mains light (+4 more)

### Community 72 - "SoundRecorder"
Cohesion: 0.20
Nodes (3): SoundRecorder, Take, RecordingProgress

### Community 77 - "FlashControl"
Cohesion: 0.40
Nodes (5): FlashControl, AUTO, OFF, ON, TORCH

### Community 79 - "Working in de-cam"
Cohesion: 0.29
Nodes (4): Before you call something done, Rules, Windows, Working in de-cam

### Community 82 - "Status"
Cohesion: 0.33
Nodes (5): Known limits, Not built, Not proven, Proven on the emulator, Status

### Community 83 - "D1 Camera2 directly, not CameraX"
Cohesion: 0.40
Nodes (5): D1 Camera2 directly, not CameraX, D3 Photo buffer in four levels, D4 Flat profile in the camera's own tone curve, R1 The likely test phone, R3 CameraX

### Community 85 - "CaptureProcessingTest.kt"
Cohesion: 0.11
Nodes (7): MonitorScreen, PictureView, CLIPPING, FALSE_COLOR, FOCUS_MAP, NORMAL, RenderSettings

## Knowledge Gaps
- **169 isolated node(s):** `Closed`, `Opening`, `Exact`, `Kelvin`, `Preset` (+164 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 415 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **35 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `DeCamSystem` connect `DeCamSystem` to `CameraState`, `CubeLut`, `VisionPipeline.kt`, `RenderEngine`, `AudioCapture.kt`, `ModesTest.kt`, `CameraModel`, `MediaStoreOutput.kt`, `Panorama.kt`, `Dim`, `CameraModel.kt`, `Feature`, `LongExposureLook`, `ScanAndProductTest.kt`, `DeCamSystem.kt`, `FrameRect`, `PhotoEdit`, `CameraEngine`, `CaptureTest.kt`, `CaptureBudget`, `SoundRecorder`, `Working in de-cam`?**
  _High betweenness centrality (0.130) - this node is a cross-community bridge._
- **Why does `RenderEngine` connect `RenderEngine` to `VideoRecorder.kt`, `DeCamSystem.kt`, `CubeLut`, `VisionPipeline.kt`, `CameraEngine`, `Panorama.kt`, `EglCore`, `Bench`, `CameraEngine.kt`, `Dim`, `CaptureProcessingTest.kt`, `DeCamSystem`, `LongExposureLook`?**
  _High betweenness centrality (0.079) - this node is a cross-community bridge._
- **Why does `CameraEngine` connect `CameraEngine` to `CameraState`, `Controls.kt`, `CubeLut`, `DeCamSystem.kt`, `VisionPipeline.kt`, `.fromRing`, `RenderEngine`, `CameraCaptureSession`, `FrameRect`, `ZslRing`, `PartnerCamera`, `D1 Camera2 directly, not CameraX`, `Dim`, `CameraEngine.kt`, `IntBounds`, `DeCamSystem`?**
  _High betweenness centrality (0.073) - this node is a cross-community bridge._
- **Are the 3 inferred relationships involving `DeCamSystem` (e.g. with `Working in de-cam` and `Architecture`) actually correct?**
  _`DeCamSystem` has 3 INFERRED edges - model-reasoned connections that need verification._
- **Are the 3 inferred relationships involving `CameraEngine` (e.g. with `Threads` and `D1 Camera2 directly, not CameraX`) actually correct?**
  _`CameraEngine` has 3 INFERRED edges - model-reasoned connections that need verification._
- **What connects `Closed`, `Opening`, `Exact` to the rest of the system?**
  _169 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `Spectrum` be split into smaller, more focused modules?**
  _Cohesion score 0.14855072463768115 - nodes in this community are weakly interconnected._