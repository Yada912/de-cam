# Graph Report - de-cam  (2026-12-27)

## Corpus Check
- cluster-only mode — file stats not available

## Summary
- 1722 nodes · 4407 edges · 78 communities (48 shown, 30 thin omitted)
- Extraction: 98% EXTRACTED · 2% INFERRED · 0% AMBIGUOUS · INFERRED: 103 edges (avg confidence: 0.87)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `4bcf8654`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- SoundConfig
- CameraEngine
- Controls.kt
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
- Decisions
- Pill
- PanoramaCapture
- EglCore
- CameraCaps
- CameraScreen.kt
- CameraModel.kt
- IntBounds
- Feature
- framestats.cpp
- DeCamSystem
- StorageEstimator
- ThermalLevel
- MainActivity.kt
- LongExposureLook
- ScanAndProductTest.kt
- photo.cpp
- pano.cpp
- Callback
- Test
- FrameGeometry
- .stitch
- PhotoEdit
- ScopeRenderer
- JpegTags
- Quat
- Mat
- CaptureProcessingTest.kt
- Threads
- TestSupport.kt
- CameraEngine.kt
- Pano
- MonitorKind
- SoundTest.kt
- SoundTest
- SoundControls
- Spectrum
- CaptureBudget
- Biquad
- PanoramaGuide
- NativeFrameStats
- RenderEngine.kt
- Exposure.kt
- Fit
- Detection
- .fromRing
- SensorExposure
- Panorama.kt
- MotionTracker.kt
- CameraCaptureSession
- CameraState
- VisionThrottle
- FlashControl

## God Nodes (most connected - your core abstractions)
1. `CameraModel` - 79 edges
2. `DeCamSystem` - 77 edges
3. `CameraEngine` - 54 edges
4. `RenderEngine` - 47 edges
5. `CameraCaps` - 40 edges
6. `Dim` - 40 edges
7. `Feature` - 33 edges
8. `VideoRecorder` - 31 edges
9. `HudConfig` - 30 edges
10. `PhotoStyle` - 28 edges

## Surprising Connections (you probably didn't know these)
- `D5 Shutter angles that respect mains light` --references--> `ExposureMath`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/exposure/Exposure.kt
- `Threads` --references--> `CameraEngine`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/CameraEngine.kt
- `D1 Camera2 directly, not CameraX` --references--> `CameraEngine`  [INFERRED]
  docs/DECISIONS.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/CameraEngine.kt
- `Threads` --references--> `VideoRecorder`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/record/VideoRecorder.kt
- `D6 Media3 muxer` --references--> `VideoRecorder`  [INFERRED]
  docs/DECISIONS.md → engine/src/main/kotlin/io/github/yada912/decam/engine/record/VideoRecorder.kt

## Import Cycles
- None detected.

## Communities (78 total, 30 thin omitted)

### Community 0 - "SoundConfig"
Cohesion: 0.31
Nodes (3): Limiter, SoundChain, SoundConfig

### Community 1 - "CameraEngine"
Cohesion: 0.18
Nodes (3): CameraEngine, StateCallback, Failed

### Community 3 - "CubeLut"
Cohesion: 0.06
Nodes (9): CubeLut, CubeParseException, FlatCurve, Matrix3, RgbGains, SensorColorCalibration, WhiteBalance, WhiteBalanceAnchor (+1 more)

### Community 4 - "CaptureTest.kt"
Cohesion: 0.05
Nodes (23): Before you call something done, Rules, Windows, Working in de-cam, HudConfigRepository, DeCamTheme(), Hud, LongExposures (+15 more)

### Community 7 - "RenderEngine"
Cohesion: 0.13
Nodes (7): Analysis, Encoder, Input, RenderEngine, Target, ShaderKey, Shaders

### Community 8 - "AudioCapture.kt"
Cohesion: 0.10
Nodes (3): AudioCapture, AudioInput, bluetooth()

### Community 10 - "ModesTest.kt"
Cohesion: 0.07
Nodes (9): CameraTest, ModesTest, RecorderTest, Track, AudioMode, AAC, NONE, PCM (+1 more)

### Community 11 - "VideoRecorder"
Cohesion: 0.05
Nodes (10): RecordingClock, Aac, SoundRecorder, Take, Wav, Writer, RecordingProgress, Sample (+2 more)

### Community 12 - "Components.kt"
Cohesion: 0.08
Nodes (4): Cell(), HudIcon(), panel(), Ruler()

### Community 13 - "ZslRing"
Cohesion: 0.17
Nodes (6): FrameQuality, FrameSelector, Slot, ZslRing, Frame, ZslRingTest

### Community 14 - "PartnerCamera"
Cohesion: 0.18
Nodes (3): PartnerCamera, StateCallback, StateCallback

### Community 17 - "Decisions"
Cohesion: 0.09
Nodes (29): D10 Open Food Facts through one request, D11 Pro is a denser Snap, D12 PolyForm Noncommercial 1.0.0, D13 Long exposures are added up from many frames, D14 One stitcher for sweeps and spheres, D15 The lens is measured, not believed, D16 Sound is processed in one chain, before the split, D17 Two cameras are drawn into one video (+21 more)

### Community 18 - "Pill"
Cohesion: 0.21
Nodes (16): Pill(), Fine(), LongPanel(), ModePanel(), Note(), Options(), PanoramaProgress(), StylePanel() (+8 more)

### Community 19 - "PanoramaCapture"
Cohesion: 0.21
Nodes (8): PanoramaCanvas, PanoramaKind, SPHERE, SWEEP, FinishedPanorama, Held, PanoramaCapture, PanoramaState

### Community 21 - "CameraCaps"
Cohesion: 0.05
Nodes (41): CameraCaps, DeviceReport, Dim, EncoderCaps, Facing, BACK, EXTERNAL, FRONT (+33 more)

### Community 22 - "CameraScreen.kt"
Cohesion: 0.09
Nodes (11): Aids(), BottomBar(), CameraScreen(), drawCrop(), drawGuides(), open(), Shutter(), SmallScreens() (+3 more)

### Community 23 - "CameraModel.kt"
Cohesion: 0.06
Nodes (19): Tab, AUDIO, DUAL, LAPSE, LONG, PANO, PHOTO, SCAN (+11 more)

### Community 24 - "IntBounds"
Cohesion: 0.17
Nodes (8): ControlPanel(), Angle, ExposureMath, IntBounds, LongBounds, Shutter, Speed, ExposureTest

### Community 25 - "Feature"
Cohesion: 0.10
Nodes (20): Feature, DUAL_CAMERA, FLASH, FLAT_PROFILE, HEVC_10BIT, LEVEL, LIVE_SCOPES, LONG_EXPOSURE (+12 more)

### Community 26 - "framestats.cpp"
Cohesion: 0.21
Nodes (4): Java_io_github_yada912_decam_engine_vision_NativeFrameStats_compact(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_sharpness(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_yuvToNv21(), sharpness()

### Community 27 - "DeCamSystem"
Cohesion: 0.17
Nodes (4): LensOption, DeCamSystem, ProductCard, RecordingState

### Community 28 - "StorageEstimator"
Cohesion: 0.15
Nodes (9): angle(), formatLabel(), LutPanel(), ProDeck(), ProTopBar(), roomLeft(), ScreensPanel(), timerLabel() (+1 more)

### Community 29 - "ThermalLevel"
Cohesion: 0.11
Nodes (16): Bitrates, LoadPolicy, RecordingGuard, StopReason, BACKGROUNDED, LOW_BATTERY, LOW_STORAGE, OVERHEATING (+8 more)

### Community 31 - "LongExposureLook"
Cohesion: 0.16
Nodes (8): LongExposureLook, NIGHT, SMOOTH, TRAILS, LongExposurePlan, LongExposure, LongExposureState, NativeStack

### Community 32 - "ScanAndProductTest.kt"
Cohesion: 0.05
Nodes (25): CachedProduct, Failed, Found, Hit, LookupResult, Miss, OpenFactsParser, Product (+17 more)

### Community 33 - "photo.cpp"
Cohesion: 0.10
Nodes (10): FN(), gainFor(), lookUp(), Stack, brightest, frames, height, maxima (+2 more)

### Community 34 - "pano.cpp"
Cohesion: 0.15
Nodes (12): FN(), Grey, h, v, w, halved(), likeness(), refine() (+4 more)

### Community 46 - "PhotoEdit"
Cohesion: 0.16
Nodes (11): CameraControls, Continuous, Exact, ExposureControl, FocusControl, Held, Manual, Point (+3 more)

### Community 47 - "ScopeRenderer"
Cohesion: 0.14
Nodes (3): GlException, GlProgram, ScopeRenderer

### Community 48 - "JpegTags"
Cohesion: 0.24
Nodes (3): JpegTags, SphereCrop, ExifRotation

### Community 49 - "Quat"
Cohesion: 0.20
Nodes (3): GuideStep, Orientation, Quat

### Community 50 - "Mat"
Cohesion: 0.18
Nodes (12): blend(), Frame, data, f, h, stride, w, Mat (+4 more)

### Community 51 - "CaptureProcessingTest.kt"
Cohesion: 0.14
Nodes (3): PhotoStyle, CaptureProcessingTest, PhotoProcessor

### Community 52 - "Threads"
Cohesion: 0.11
Nodes (13): Architecture, Rules that must hold, Threads, First test on a phone, Known limits, Not built, Not proven, Proven on the emulator (+5 more)

### Community 55 - "Pano"
Cohesion: 0.14
Nodes (12): Pano, canvas, drift, felt, focalScale, frames, fullWidth, height (+4 more)

### Community 56 - "MonitorKind"
Cohesion: 0.18
Nodes (11): MonitorKind, CLIPPING, FALSE_COLOR, FOCUS_MAP, HISTOGRAM, PARADE, PEAKING, VECTORSCOPE (+3 more)

### Community 59 - "SoundControls"
Cohesion: 0.35
Nodes (8): Equalizer(), hertz(), label(), SoundControls(), SoundMeters(), SoundPanel(), SoundScreen(), Steps()

### Community 63 - "PanoramaGuide"
Cohesion: 0.26
Nodes (4): Lens, PanoramaGuide, Target, CaptureTest

### Community 65 - "RenderEngine.kt"
Cohesion: 0.15
Nodes (9): DualConfig, DualLayout, FrameRect, PictureView, CLIPPING, FALSE_COLOR, FOCUS_MAP, NORMAL (+1 more)

### Community 66 - "Exposure.kt"
Cohesion: 0.25
Nodes (6): ExposureLimit, FRAME_DURATION, SENSOR_MAX_EXPOSURE, SENSOR_MAX_ISO, SENSOR_MIN_EXPOSURE, SENSOR_MIN_ISO

### Community 67 - "Fit"
Cohesion: 0.33
Nodes (6): Fit, bias, error, gain, used, w

### Community 69 - "Detection"
Cohesion: 0.23
Nodes (9): Detection, DetectionKind, OTHER_CODE, PRODUCT_BARCODE, QR, TEXT, NormRect, ScanStabilizer (+1 more)

### Community 71 - "SensorExposure"
Cohesion: 0.24
Nodes (5): SensorExposure, Auto, Kelvin, Preset, WhiteBalanceControl

### Community 72 - "Panorama.kt"
Cohesion: 0.15
Nodes (7): PanoramaHint, DONE, HOLD_LEVEL, HOLD_STILL, READY, SLOWER, TURN

### Community 73 - "MotionTracker.kt"
Cohesion: 0.21
Nodes (3): View, FrameTap, MotionTracker

### Community 75 - "CameraState"
Cohesion: 0.25
Nodes (5): StateCallback, CameraState, Closed, Opening, Running

### Community 76 - "VisionThrottle"
Cohesion: 0.33
Nodes (3): VisionThrottle, D8 Separate budgets for barcodes and text, R6 ML Kit

### Community 77 - "FlashControl"
Cohesion: 0.40
Nodes (5): FlashControl, AUTO, OFF, ON, TORCH

## Knowledge Gaps
- **167 isolated node(s):** `Closed`, `Opening`, `Kelvin`, `Preset`, `Angle` (+162 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 409 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **30 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `DeCamSystem` connect `DeCamSystem` to `CameraEngine`, `CubeLut`, `CaptureTest.kt`, `VisionPipeline.kt`, `RenderEngine`, `AudioCapture.kt`, `ModesTest.kt`, `VideoRecorder`, `CameraModel`, `MediaStoreOutput.kt`, `PanoramaCapture`, `CameraCaps`, `CameraModel.kt`, `Feature`, `LongExposureLook`, `ScanAndProductTest.kt`, `DeCamSystem.kt`, `FrameGeometry`, `PhotoEdit`, `Threads`, `SoundTest.kt`, `CaptureBudget`, `Detection`, `MotionTracker.kt`, `CameraState`?**
  _High betweenness centrality (0.104) - this node is a cross-community bridge._
- **Why does `RenderEngine` connect `RenderEngine` to `CameraEngine`, `RenderEngine.kt`, `DeCamSystem.kt`, `CubeLut`, `MotionTracker.kt`, `GpuPipelineTest.kt`, `ScopeRenderer`, `PanoramaCapture`, `Threads`, `TestSupport.kt`, `CameraEngine.kt`, `CameraCaps`, `EglCore`, `DeCamSystem`, `LongExposureLook`?**
  _High betweenness centrality (0.070) - this node is a cross-community bridge._
- **Why does `CameraEngine` connect `CameraEngine` to `Controls.kt`, `CubeLut`, `DeCamSystem.kt`, `.fromRing`, `SensorExposure`, `RenderEngine`, `CameraCaptureSession`, `CameraState`, `ZslRing`, `PhotoEdit`, `PartnerCamera`, `Decisions`, `Threads`, `CameraCaps`, `CameraEngine.kt`, `DeCamSystem`?**
  _High betweenness centrality (0.070) - this node is a cross-community bridge._
- **Are the 2 inferred relationships involving `DeCamSystem` (e.g. with `Working in de-cam` and `Architecture`) actually correct?**
  _`DeCamSystem` has 2 INFERRED edges - model-reasoned connections that need verification._
- **Are the 3 inferred relationships involving `CameraEngine` (e.g. with `Threads` and `D1 Camera2 directly, not CameraX`) actually correct?**
  _`CameraEngine` has 3 INFERRED edges - model-reasoned connections that need verification._
- **What connects `Closed`, `Opening`, `Kelvin` to the rest of the system?**
  _167 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `Controls.kt` be split into smaller, more focused modules?**
  _Cohesion score 0.14619883040935672 - nodes in this community are weakly interconnected._