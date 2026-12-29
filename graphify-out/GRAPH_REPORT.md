# Graph Report - de-cam  (2026-12-29)

## Corpus Check
- cluster-only mode — file stats not available

## Summary
- 2543 nodes · 7134 edges · 134 communities (77 shown, 57 thin omitted)
- Extraction: 96% EXTRACTED · 4% INFERRED · 0% AMBIGUOUS · INFERRED: 287 edges (avg confidence: 0.86)
- Token cost: 0 input · 0 output

## Graph Freshness
- Built from commit: `8fabee80`
- Run `git rev-parse HEAD` and compare to check if the graph is stale.
- Run `graphify update .` after code changes (no API cost).

## Community Hubs (Navigation)
- Pcm
- CameraEngine
- AutoTest
- CubeLut
- HudConfigCodec
- Pill
- RenderSettings
- .drawCamera
- SoundRecorder
- PhotoEditor
- ModesTest
- VisionPipeline.kt
- Components.kt
- ZslRing
- PartnerCamera
- CameraModel
- MediaStoreOutput
- Research
- Matrix3
- MotionTracker.kt
- EglCore
- Dim
- CameraScreen.kt
- Tab
- Controls.kt
- Feature
- framestats.cpp
- DeCamSystem
- .assertEquals
- AudioCapture.kt
- SoundConfig
- CaptureTest.kt
- Product.kt
- photo.cpp
- pano.cpp
- Tool
- AutoModeTest
- FrameRect
- Sources.kt
- CaptureTest
- EditorTest.kt
- JpegTags
- RenderEngine
- FN
- AutoLook
- README.md
- VideoSpec
- MainActivity.kt
- Pano
- PanoramaCapture
- ScanAndProductTest.kt
- FocusTest
- MonitorKind
- CaptureBudget
- SourceAnswer
- VideoRecorder
- LevelMeter
- RenderEngine.kt
- Fit
- PixelRect
- Detection
- LookupResult
- .classify
- Decisions
- RELEASE_NOTES.md
- SoundPanel.kt
- RecorderTest
- User guide
- de-cam
- Kept
- Panorama.kt
- PhotoEditor.kt
- EditorTest
- Link
- Status
- Developer.kt
- CameraEngine.kt
- D1 Camera2 directly, not CameraX
- Spectrum
- Side
- ScopeRenderer
- EditorModel
- CameraCaps
- EditTest.kt
- DualConfig
- .convert
- EditorPicture.kt
- VideoEditor
- graph.py
- .draw
- ZslMode
- EditStore
- ThermalLevel
- VideoEdit
- .startPanorama
- EditorModel.kt
- Develop
- RawPicture
- .fromRing
- CapabilityTest
- .open
- Guide for AI agents
- ModePanel
- ColorTest
- NativeFrameStats
- LensOption
- LongExposureLook
- EditStage
- Slide
- FlatCurve
- WhiteBalance
- Editor
- Upright
- RecordingClock
- Callback
- PhotoStyle
- PictureView
- far

## God Nodes (most connected - your core abstractions)
1. `DeCamSystem` - 91 edges
2. `Recipe` - 85 edges
3. `CameraModel` - 80 edges
4. `EditorModel` - 76 edges
5. `CameraEngine` - 67 edges
6. `RenderEngine` - 50 edges
7. `CubeLut` - 43 edges
8. `Dim` - 42 edges
9. `PhotoEditor` - 42 edges
10. `CameraCaps` - 41 edges

## Surprising Connections (you probably didn't know these)
- `D23 The automatic mode corrects the phone, it does not replace it` --references--> `AutoPilot`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/auto/AutoPilot.kt
- `D5 Shutter angles that respect mains light` --references--> `ExposureMath`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/exposure/Exposure.kt
- `Threads` --references--> `CameraEngine`  [INFERRED]
  docs/ARCHITECTURE.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/CameraEngine.kt
- `D1 Camera2 directly, not CameraX` --references--> `CameraEngine`  [INFERRED]
  docs/DECISIONS.md → engine/src/main/kotlin/io/github/yada912/decam/engine/camera/CameraEngine.kt
- `D3 Photo buffer in four levels` --references--> `ZslMode`  [INFERRED]
  docs/DECISIONS.md → core/src/main/kotlin/io/github/yada912/decam/core/capability/FeatureResolver.kt

## Import Cycles
- None detected.

## Communities (134 total, 57 thin omitted)

### Community 1 - "CameraEngine"
Cohesion: 0.12
Nodes (5): CameraEngine, StateCallback, Faces, Failed, Measuring

### Community 2 - "AutoTest"
Cohesion: 0.10
Nodes (16): AutoPilot, AutoState, Scene, BACKLIGHT, CLOSE_UP, MOTION, NIGHT, PORTRAIT (+8 more)

### Community 4 - "HudConfigCodec"
Cohesion: 0.19
Nodes (3): HudConfigRepository, ConfigValidation, HudConfigCodec

### Community 5 - "Pill"
Cohesion: 0.16
Nodes (18): Pill(), angle(), formatLabel(), LutPanel(), ProDeck(), ProTopBar(), roomLeft(), ScreensPanel() (+10 more)

### Community 7 - ".drawCamera"
Cohesion: 0.33
Nodes (3): Input, ShaderKey, Shaders

### Community 8 - "SoundRecorder"
Cohesion: 0.15
Nodes (7): Architecture, Rules that must hold, Threads, Aac, SoundRecorder, Wav, Writer

### Community 11 - "VisionPipeline.kt"
Cohesion: 0.10
Nodes (3): VisionThrottle, VisionPipeline, VisionStats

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
Cohesion: 0.10
Nodes (21): D10 Open Food Facts through one request, D16 Sound is processed in one chain, before the split, D17 Two cameras are drawn into one video, D19 The phone finds the faces, the app only follows, D2 One camera stream, fanned out on the GPU, D30 One program for the preview and the saved file, D33 Our own reader for raw files, D6 Media3 muxer (+13 more)

### Community 18 - "Matrix3"
Cohesion: 0.19
Nodes (4): Matrix3, RgbGains, SensorColorCalibration, WhiteBalanceAnchor

### Community 21 - "Dim"
Cohesion: 0.10
Nodes (19): DeviceReport, Dim, EncoderCaps, Facing, BACK, EXTERNAL, FRONT, GpuCaps (+11 more)

### Community 22 - "CameraScreen.kt"
Cohesion: 0.08
Nodes (6): CameraScreen(), drawFace(), FocusLock(), SmallScreens(), Viewfinder(), StorageEstimator

### Community 23 - "Tab"
Cohesion: 0.12
Nodes (16): Tab, AUDIO, DUAL, LAPSE, LONG, PANO, PHOTO, SCAN (+8 more)

### Community 24 - "Controls.kt"
Cohesion: 0.05
Nodes (31): ControlPanel(), Angle, ExposureLimit, FRAME_DURATION, SENSOR_MAX_EXPOSURE, SENSOR_MAX_ISO, SENSOR_MIN_EXPOSURE, SENSOR_MIN_ISO (+23 more)

### Community 25 - "Feature"
Cohesion: 0.09
Nodes (21): Feature, DUAL_CAMERA, FACE_FOCUS, FLASH, FLAT_PROFILE, HEVC_10BIT, LEVEL, LIVE_SCOPES (+13 more)

### Community 26 - "framestats.cpp"
Cohesion: 0.35
Nodes (4): Java_io_github_yada912_decam_engine_vision_NativeFrameStats_compact(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_sharpness(), Java_io_github_yada912_decam_engine_vision_NativeFrameStats_yuvToNv21(), sharpness()

### Community 27 - "DeCamSystem"
Cohesion: 0.19
Nodes (3): DeCamSystem, ProductCard, RecordingState

### Community 28 - ".assertEquals"
Cohesion: 0.15
Nodes (4): EditGeometry, Crop, Recipe, EditTest

### Community 29 - "AudioCapture.kt"
Cohesion: 0.10
Nodes (3): AudioCapture, AudioInput, bluetooth()

### Community 30 - "SoundConfig"
Cohesion: 0.25
Nodes (4): Biquad, Limiter, SoundChain, SoundConfig

### Community 31 - "CaptureTest.kt"
Cohesion: 0.35
Nodes (12): AutoConfig, BehaviorConfig, CaptureConfig, FocusConfig, GeometryConfig, HudConfig, LayoutConfig, MonitoringConfig (+4 more)

### Community 32 - "Product.kt"
Cohesion: 0.13
Nodes (4): CachedProduct, Product, ProductCache, SqliteProductCache

### Community 33 - "photo.cpp"
Cohesion: 0.09
Nodes (14): boxMean(), clearBlock(), FN(), gainFor(), lookUp(), lumaOf(), smooth(), Stack (+6 more)

### Community 34 - "pano.cpp"
Cohesion: 0.18
Nodes (13): Grey, h, v, w, halved(), measureLinks(), operator*(), refine() (+5 more)

### Community 36 - "Tool"
Cohesion: 0.05
Nodes (36): Band, AQUA, BLUE, GREEN, MAGENTA, ORANGE, PURPLE, RED (+28 more)

### Community 43 - "AutoModeTest"
Cohesion: 0.13
Nodes (3): AutoModeTest, Bench, Ean13

### Community 44 - "FrameRect"
Cohesion: 0.18
Nodes (4): FaceFollower, FrameGeometry, FrameRect, FocusTest

### Community 47 - "EditorTest.kt"
Cohesion: 0.12
Nodes (6): VideoCodec, H264, HEVC, CameraState, Closed, Opening

### Community 48 - "JpegTags"
Cohesion: 0.19
Nodes (3): JpegTags, SphereCrop, ExifRotation

### Community 49 - "RenderEngine"
Cohesion: 0.18
Nodes (4): Analysis, Encoder, RenderEngine, Target

### Community 50 - "FN"
Cohesion: 0.13
Nodes (14): blend(), FN(), Frame, data, f, h, stride, w (+6 more)

### Community 51 - "AutoLook"
Cohesion: 0.26
Nodes (3): AutoLook, PhotoProcessor, TextBlock

### Community 52 - "README.md"
Cohesion: 0.15
Nodes (5): Changing the code, Contributing, Licence of your work, The most useful help: a real phone, First test on a phone

### Community 53 - "VideoSpec"
Cohesion: 0.19
Nodes (6): CameraTest, AudioMode, AAC, NONE, PCM, VideoSpec

### Community 54 - "MainActivity.kt"
Cohesion: 0.07
Nodes (5): Know the project, MainActivity, OrientationEventListener, DeCamTheme(), Hud

### Community 55 - "Pano"
Cohesion: 0.11
Nodes (16): Pano, bitmap, canvas, cosines, drift, felt, focalScale, frames (+8 more)

### Community 56 - "PanoramaCapture"
Cohesion: 0.06
Nodes (13): LongExposurePlan, D21 Downloads are signed with a public test key, CaptureProcessingTest, FrameTap, LongExposure, LongExposureState, NativePano, NativePhoto (+5 more)

### Community 57 - "ScanAndProductTest.kt"
Cohesion: 0.26
Nodes (5): ProductRepository, ProductSource, RateLimiter, MemoryCache, ScanAndProductTest

### Community 60 - "MonitorKind"
Cohesion: 0.16
Nodes (12): MonitorKind, CLIPPING, FALSE_COLOR, FOCUS_MAP, HISTOGRAM, PARADE, PEAKING, VECTORSCOPE (+4 more)

### Community 62 - "SourceAnswer"
Cohesion: 0.20
Nodes (6): Failed, Hit, Miss, OpenFactsParser, SourceAnswer, OpenFactsSource

### Community 63 - "VideoRecorder"
Cohesion: 0.15
Nodes (5): Take, RecordingProgress, Sample, VideoRecorder, Callback

### Community 64 - "LevelMeter"
Cohesion: 0.16
Nodes (3): ChannelLevel, LevelMeter, MediaAndConfigTest

### Community 66 - "Fit"
Cohesion: 0.33
Nodes (6): Fit, bias, error, gain, used, w

### Community 67 - "PixelRect"
Cohesion: 0.19
Nodes (3): PixelRect, JpegSource, Pixels

### Community 68 - "Detection"
Cohesion: 0.23
Nodes (9): Detection, DetectionKind, OTHER_CODE, PRODUCT_BARCODE, QR, TEXT, NormRect, ScanStabilizer (+1 more)

### Community 69 - "LookupResult"
Cohesion: 0.38
Nodes (4): Found, LookupResult, Unavailable, Unknown

### Community 70 - ".classify"
Cohesion: 0.35
Nodes (6): Gtin, GtinResult, Invalid, Product, Publication, StoreInternal

### Community 71 - "Decisions"
Cohesion: 0.09
Nodes (23): D11 Pro is a denser Snap, D12 PolyForm Noncommercial 1.0.0, D13 Long exposures are added up from many frames, D14 One stitcher for sweeps and spheres, D15 The lens is measured, not believed, D18 Time left starts from the set bitrate, D20 A focus area is taken back with a full-size one of no weight, D22 Photos may use slow frame rates (+15 more)

### Community 72 - "RELEASE_NOTES.md"
Cohesion: 0.50
Nodes (3): Help by testing, Install, New in 0.2

### Community 73 - "SoundPanel.kt"
Cohesion: 0.40
Nodes (8): Equalizer(), hertz(), label(), SoundControls(), SoundMeters(), SoundPanel(), SoundScreen(), Steps()

### Community 75 - "User guide"
Cohesion: 0.20
Nodes (10): Automatic mode, Editing, Focus, Install, Make it yours, Modes, Pro monitoring, Sound (+2 more)

### Community 76 - "de-cam"
Cohesion: 0.25
Nodes (8): Build, de-cam, Improve it, Install, Licence, Privacy, What it does, Where things are

### Community 77 - "Kept"
Cohesion: 0.22
Nodes (9): Kept, focal, gain, h, quality, r, sensor, small (+1 more)

### Community 78 - "Panorama.kt"
Cohesion: 0.09
Nodes (19): GuideStep, Lens, Orientation, PanoramaGuide, PanoramaHint, DONE, HOLD_LEVEL, READY (+11 more)

### Community 81 - "Link"
Cohesion: 0.25
Nodes (8): Link, a, b, felt, light, shown, turn, weight

### Community 82 - "Status"
Cohesion: 0.20
Nodes (8): 0.1 (27 December 2026), 0.2 (29 December 2026), Changelog, Known limits, Not built, Not proven, Proven on the emulator, Status

### Community 84 - "Developer.kt"
Cohesion: 0.15
Nodes (4): Canvas, View, GlException, GlProgram

### Community 86 - "CameraEngine.kt"
Cohesion: 0.08
Nodes (5): CaptureCallback, StateCallback, CaptureCallback, Running, Telemetry

### Community 87 - "D1 Camera2 directly, not CameraX"
Cohesion: 0.40
Nodes (5): D1 Camera2 directly, not CameraX, D3 Photo buffer in four levels, D4 Flat profile in the camera's own tone curve, R1 The likely test phone, R3 CameraX

### Community 90 - "Side"
Cohesion: 0.31
Nodes (4): Loaded, Closeup, Side, PhotoSource

### Community 93 - "CameraCaps"
Cohesion: 0.26
Nodes (7): CameraCaps, Availability, AVAILABLE, DEGRADED, UNAVAILABLE, FeatureResolver, FeatureState

### Community 94 - "EditTest.kt"
Cohesion: 0.13
Nodes (15): MaskPainter, Channel, ALL, BLUE, GREEN, RED, Mask, MaskKind (+7 more)

### Community 97 - "EditorPicture.kt"
Cohesion: 0.22
Nodes (6): cropGrab(), drawHandles(), editorGestures(), grab(), Places, tap()

### Community 98 - "VideoEditor"
Cohesion: 0.14
Nodes (4): Film, Scene, VideoEditor, VideoInfo

### Community 101 - "ZslMode"
Cohesion: 0.17
Nodes (13): ZslMode, FAST_CAPTURE, HAL_MANAGED, PRIVATE_REPROCESS, YUV_RING, PlannedStream, SessionPlan, StreamPlanner (+5 more)

### Community 103 - "ThermalLevel"
Cohesion: 0.12
Nodes (16): Bitrates, LoadPolicy, RecordingGuard, StopReason, BACKGROUNDED, LOW_BATTERY, LOW_STORAGE, OVERHEATING (+8 more)

### Community 105 - ".startPanorama"
Cohesion: 0.25
Nodes (5): Exact, ExposureControl, PhotoEdit, SavedPhoto, Session

### Community 107 - "Develop"
Cohesion: 0.15
Nodes (6): Develop, Grading, LightMap, Mixer, Shot, SmoothCurve

### Community 112 - ".open"
Cohesion: 0.29
Nodes (3): Directory, Entry, RawException

### Community 113 - "Guide for AI agents"
Cohesion: 0.25
Nodes (8): A change is done when, Commands, Good next tasks, Guide for AI agents, Releasing, when the owner asks for it, Rules, Things that cost time before, Work in this loop

### Community 114 - "ModePanel"
Cohesion: 0.26
Nodes (8): place(), Fine(), LongPanel(), ModePanel(), Note(), Options(), PanoramaProgress(), StylePanel()

### Community 118 - "LongExposureLook"
Cohesion: 0.33
Nodes (4): LongExposureLook, NIGHT, SMOOTH, TRAILS

### Community 120 - "Slide"
Cohesion: 0.29
Nodes (8): CameraPanel(), Choices(), DialRow(), DialRows(), Slide(), ToolPanel(), Typed(), EditorScreen()

### Community 123 - "Editor"
Cohesion: 0.50
Nodes (3): Editor, DevelopKey, DevelopShader

### Community 131 - "PictureView"
Cohesion: 0.40
Nodes (5): PictureView, CLIPPING, FALSE_COLOR, FOCUS_MAP, NORMAL

## Knowledge Gaps
- **267 isolated node(s):** `Exact`, `Entry`, `Angle`, `Continuous`, `Held` (+262 more)
  These have ≤1 connection - possible missing edges or undocumented components. (Counts symbols only; 567 node(s) total have ≤1 connection when file, concept and rationale nodes are included.)
- **57 thin communities (<3 nodes) omitted from report** — run `graphify query` to explore isolated nodes.

## Suggested Questions
_Questions this graph is uniquely positioned to answer:_

- **Why does `DeCamSystem` connect `DeCamSystem` to `CameraEngine`, `AutoTest`, `CubeLut`, `.steer`, `SoundRecorder`, `ModesTest`, `VisionPipeline.kt`, `CameraModel`, `MediaStoreOutput`, `MotionTracker.kt`, `Dim`, `CameraScreen.kt`, `Feature`, `AudioCapture.kt`, `Product.kt`, `DeCamSystem.kt`, `AutoModeTest`, `FrameRect`, `EditorTest.kt`, `RenderEngine`, `VideoSpec`, `MainActivity.kt`, `PanoramaCapture`, `ScanAndProductTest.kt`, `FocusTest`, `CaptureBudget`, `SourceAnswer`, `VideoRecorder`, `LevelMeter`, `Detection`, `LookupResult`, `Panorama.kt`, `CameraCaps`, `.startPanorama`, `LensOption`?**
  _High betweenness centrality (0.089) - this node is a cross-community bridge._
- **Why does `CubeLut` connect `CubeLut` to `PhotoEditor`, `CameraModel`, `Matrix3`, `CameraScreen.kt`, `DeCamSystem.kt`, `EditorTest.kt`, `RenderEngine`, `AutoLook`, `RenderEngine.kt`, `PhotoEditor.kt`, `VideoEditor.kt`, `Developer.kt`, `Develop.kt`, `EditTest.kt`, `.convert`, `VideoEditor`, `.draw`, `EditorModel.kt`, `Develop`, `ColorTest`?**
  _High betweenness centrality (0.061) - this node is a cross-community bridge._
- **Why does `RenderEngine` connect `RenderEngine` to `CameraEngine`, `CubeLut`, `RenderSettings`, `.drawCamera`, `SoundRecorder`, `EglCore`, `Dim`, `DeCamSystem`, `DeCamSystem.kt`, `AutoModeTest`, `AutoLook`, `PanoramaCapture`, `MonitorKind`, `RenderEngine.kt`, `Panorama.kt`, `VideoEditor.kt`, `Developer.kt`, `CameraEngine.kt`, `ScopeRenderer`?**
  _High betweenness centrality (0.053) - this node is a cross-community bridge._
- **Are the 5 inferred relationships involving `DeCamSystem` (e.g. with `Know the project` and `Architecture`) actually correct?**
  _`DeCamSystem` has 5 INFERRED edges - model-reasoned connections that need verification._
- **Are the 3 inferred relationships involving `CameraEngine` (e.g. with `Threads` and `D1 Camera2 directly, not CameraX`) actually correct?**
  _`CameraEngine` has 3 INFERRED edges - model-reasoned connections that need verification._
- **What connects `Exact`, `Entry`, `Angle` to the rest of the system?**
  _267 weakly-connected nodes found - possible documentation gaps or missing edges._
- **Should `CameraEngine` be split into smaller, more focused modules?**
  _Cohesion score 0.11948790896159317 - nodes in this community are weakly interconnected._